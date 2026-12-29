package com.rayneodex.render

import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Choreographer
import com.rayneodex.Prefs
import com.rayneodex.pose.EyePosition
import com.rayneodex.pose.PoseHub
import com.rayneodex.shizuku.ShizukuBridge
import kotlin.math.abs

/**
 * Muove il video del Cinema secondo la testa. La copia la tiene il servizio shell (SpatialLayer). Il ritmo lo dà [AmbientRoom], che
 * disegna sul display degli occhiali: una sola posa per fotogramma, calcolata per l'istante in cui si vedrà, va sia alla stanza sia
 * al video, che partono insieme ([frame]). Prima il video seguiva il Choreographer, cioè lo schermo del telefono (un'altra frequenza, che
 * cala quando è nero e fermo), con un anticipo stimato, e la stanza una posa sua: tremolio e scivolamento solo nel Cinema (2026-12-23).
 */
object CinemaSpatial {
    /** Solo finché non si sanno i tempi veri: qui lo strato arriva allo schermo prima del 3DoF disegnato con OpenGL. */
    private const val LESS_AHEAD_NS = 12_000_000L
    /** La stanza non dà più il ritmo da tanto così: ci pensa il telefono, come prima. */
    private const val ALONE_NS = 250_000_000L

    private val thread = HandlerThread("cinema-3dof", android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY).apply { start() }
    private val handler = Handler(thread.looper)
    @Volatile private var displayId = -1
    private var width = 0
    private var height = 0
    private var screen: android.view.Display? = null
    // da qui in giù col lucchetto [now]: scrivono il thread della stanza o, se manca, questo
    @Volatile private var drivenAt = 0L
    private val head = FloatArray(9)
    private val eye = FloatArray(3)
    private val far = FloatArray(3)
    private val snap = PixelSnap()
    private val now = FloatArray(6)
    private val sent = FloatArray(6)
    private var sentShow = false
    private var fresh = true
    private var frames = 0
    private var moves = 0

    /** Solo per le prove dal PC: orientamento fisso della testa (3x3). */
    @Volatile var testHead: FloatArray? = null
    @Volatile var testStraight = false
    @Volatile var active = false
        private set
    @Volatile var status = "spento"
        private set

    fun start(display: Int, w: Int, h: Int) = handler.post {
        stopNow()
        val svc = ShizukuBridge.service ?: run { status = "Shizuku non collegato"; return@post }
        val r = try { svc.spatialDisplay(display, w, h) } catch (t: Throwable) { "errore: $t" }
        status = r
        Log.i("RayNeoDesk", "cinema in 3DoF sul display $display: $r")
        if (r != "ok") return@post
        width = w; height = h
        screen = try { Prefs.app?.getSystemService(android.hardware.display.DisplayManager::class.java)?.getDisplay(display) } catch (_: Throwable) { null }
        synchronized(now) { fresh = true; frames = 0; moves = 0; snap.reset() }
        drivenAt = 0L
        displayId = display
        active = true
        openRoom()
        Choreographer.getInstance().postFrameCallback(tick)
    }

    fun stop() = handler.post { stopNow() }

    private var room: AmbientRoom? = null

    /** La scelta della stanza è cambiata a film aperto. */
    fun roomChanged() = handler.post {
        if (displayId < 0) return@post
        val now = room
        if (now != null && (now.plain != (Prefs.ambient == 0) || now.real != (Prefs.ambient == Prefs.ROOM_3D))) closeRoom()
        if (room == null) openRoom()
    }

    private fun openRoom() {
        // anche senza stanza: uno sfondo nero minuscolo, che dà il ritmo degli occhiali
        val d = screen
        // il ritmo vero, non quello della modalità: vedi [RateWatch]
        val r = try { AmbientRoom(width, height) { d?.refreshRate ?: 60f } } catch (t: Throwable) { Log.w("RayNeoDesk", "stanza", t); return }
        val ok = try { ShizukuBridge.service?.setRoom(r.layer, r.bw, r.bh) } catch (t: Throwable) { "$t" }
        Log.i("RayNeoDesk", "stanza attorno al video: $ok")
        if (ok == "ok") room = r else r.stop()
    }

    private fun closeRoom() {
        room?.stop()
        room = null
    }

    private fun stopNow() {
        if (displayId < 0) return
        displayId = -1
        active = false
        status = "spento"
        Choreographer.getInstance().removeFrameCallback(tick)
        try { ShizukuBridge.service?.spatialDisplay(-1, 0, 0) } catch (_: Throwable) {}
        closeRoom()
        Log.i("RayNeoDesk", "cinema in 3DoF spento ($moves spostamenti in $frames fotogrammi)")
    }

    /**
     * Un fotogramma della stanza, dal suo thread: scrive la posa in [headOut] e [eyeOut] (in unità della scena) e prepara il video, da
     * mandare con [send] quando la stanza è disegnata. [present] = quando si vedrà, 0 = non si sa.
     */
    fun frame(present: Long, headOut: FloatArray, eyeOut: FloatArray) {
        place(present, headOut, eyeOut)
        aim(headOut)
    }

    /** La mira con la testa, a ogni fotogramma come sul desktop: qui non la chiamava nessuno e il puntatore non c'era (2026-12-29). */
    private fun aim(head: FloatArray) {
        com.rayneodex.hands.HandInput.onHead()
        com.rayneodex.hands.HeadPointer.onFrame(head)
    }

    private fun place(present: Long, headOut: FloatArray, eyeOut: FloatArray) = synchronized(now) {
        drivenAt = System.nanoTime()
        pose(if (present != 0L) present - SpatialRenderer.MEASURED_AHEAD_NS else drivenAt - LESS_AHEAD_NS)
        head.copyInto(headOut)
        eye.copyInto(eyeOut)
        // senza tempi veri la stanza resta in coda più del video: le serve più anticipo
        if (present == 0L && testHead == null) PoseHub.computeHead(drivenAt, headOut, advanceFollow = false)
    }

    fun send() = synchronized(now) { if (displayId >= 0) move() }

    private val tick: Choreographer.FrameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(t: Long) {
            if (displayId < 0) return
            Choreographer.getInstance().postFrameCallback(this)
            if (System.nanoTime() - drivenAt < ALONE_NS) return
            synchronized(now) {
                // l'istante del fotogramma, non quello in cui ci si è svegliati: quello balla
                pose(t - LESS_AHEAD_NS)
                move()
            }
            aim(head)
        }
    }

    private fun pose(at: Long) {
        val fixed = testHead
        if (fixed != null) System.arraycopy(fixed, 0, head, 0, 9)
        else if (!PoseHub.computeHead(at, head)) for (i in 0..8) head[i] = if (i % 4 == 0) 1f else 0f
        EyePosition.compute(head, at, eye)
    }

    private fun move() {
        frames++
        for (i in 0..2) far[i] = eye[i] / SpatialRenderer.DISTANCE
        val show = FlatPose.compute(head, width, height, Prefs.hfovDeg, Prefs.cinemaDeg, now, Prefs.lockRoll || testStraight, far)
        if (show) snap.apply(now, width, height)
        if (!fresh && show == sentShow && (!show || still())) return
        fresh = false
        sentShow = show
        System.arraycopy(now, 0, sent, 0, 6)
        moves++
        try {
            ShizukuBridge.service?.moveSpatial(show, now)
        } catch (_: Throwable) {
        }
    }

    /** Differenza sotto un decimo di pixel: inutile disturbare il compositore. */
    private fun still(): Boolean {
        for (i in 0..3) if (abs(now[i] - sent[i]) * width > 0.1f) return false
        return abs(now[4] - sent[4]) < 0.1f && abs(now[5] - sent[5]) < 0.1f
    }
}
