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

/** Muove il video del Cinema secondo la testa, a ogni fotogramma. La copia la tiene il servizio shell (SpatialLayer). */
object CinemaSpatial {
    /** Qui lo strato arriva allo schermo prima del 3DoF disegnato con OpenGL: serve meno anticipo. Da misurare. */
    private const val LESS_AHEAD_NS = 12_000_000L

    private val thread = HandlerThread("cinema-3dof").apply { start() }
    private val handler = Handler(thread.looper)
    // tutto da qui in giù solo sul thread
    private var displayId = -1
    private var width = 0
    private var height = 0
    private val head = FloatArray(9)
    private val eye = FloatArray(3)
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
        displayId = display; width = w; height = h
        fresh = true; frames = 0; moves = 0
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
        if (now != null && (Prefs.ambient == 0 || now.real != (Prefs.ambient == Prefs.ROOM_3D))) closeRoom()
        if (room == null) openRoom()
    }

    private fun openRoom() {
        if (Prefs.ambient == 0) return
        val r = try { AmbientRoom(width, height) } catch (t: Throwable) { Log.w("RayNeoDesk", "stanza", t); return }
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

    private val tick: Choreographer.FrameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(t: Long) {
            if (displayId < 0) return
            Choreographer.getInstance().postFrameCallback(this)
            frames++
            val fixed = testHead
            if (fixed != null) System.arraycopy(fixed, 0, head, 0, 9)
            else if (!PoseHub.computeHead(System.nanoTime() - LESS_AHEAD_NS, head)) {
                for (i in 0..8) head[i] = if (i % 4 == 0) 1f else 0f
            }
            EyePosition.compute(head, t, eye)
            for (i in 0..2) eye[i] /= SpatialRenderer.DISTANCE
            val show = FlatPose.compute(head, width, height, Prefs.hfovDeg, Prefs.cinemaDeg, now, Prefs.lockRoll || testStraight, eye)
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
    }

    /** Differenza sotto un decimo di pixel: inutile disturbare il compositore. */
    private fun still(): Boolean {
        for (i in 0..3) if (abs(now[i] - sent[i]) * width > 0.1f) return false
        return abs(now[4] - sent[4]) < 0.1f && abs(now[5] - sent[5]) < 0.1f
    }
}
