package com.rayneodex.vr

import com.rayneodex.Prefs
import com.rayneodex.desktop.DesktopSession
import com.rayneodex.desktop.HoloDesk
import com.rayneodex.desktop.PadMouse
import com.rayneodex.hands.HandInput
import com.rayneodex.math.Quat
import com.rayneodex.pose.EyePosition
import com.rayneodex.pose.PoseHub
import com.rayneodex.render.SpatialRenderer
import com.rayneodex.shizuku.PadKey
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Un sito XR aperto come in un visore. La pagina (assets/xr/webxr.js) chiede a ogni fotogramma testa e comandi ([frame]) e disegna una o due immagini nella
 * sua finestra; [SpatialRenderer] le stende davanti agli occhi invece dello schermo ([view]). Mano o testa puntano, pizzico o joypad premono.
 */
object WebXr {
    /** Dove sta la pagina nello schermo virtuale, in frazioni (v dal basso), e quante immagini ha affiancate. */
    class View(val displayId: Int, val u: Float, val v: Float, val w: Float, val h: Float, val eyes: Int)

    /** Si sta mostrando un sito XR. */
    @Volatile var view: View? = null
    /** Una pagina ha aperto una sessione, magari non ancora a tutto schermo. */
    @Volatile var session = false
        private set
    /** Mani, joypad e mouse vanno alla pagina; col menu aperto no. */
    val takes get() = view != null && !HoloDesk.open
    /** Per uscire: lo dà la finestra che ospita la pagina. */
    @Volatile var leave: (() -> Unit)? = null

    val log = XrLog()
    @Volatile var eyes = 1
        private set
    /** Tangenti di mezzo campo visivo: un po' oltre il bordo, così raddrizzando l'immagine non si vede il nero. */
    @Volatile var tx = 0.4f
        private set
    @Volatile var ty = 0.23f
        private set

    /** Occhi, larghezza, altezza, tangenti, distanza fra gli occhi. */
    fun begin(): String {
        eyes = if (SpatialRenderer.stereo) 2 else 1
        tx = tan(Math.toRadians(Prefs.hfovDeg / 2.0)).toFloat() * MARGIN
        ty = tx * 9f / 16f
        log.reset()
        calm()
        HandInput.free()
        session = true
        return "$eyes,${DesktopSession.px(DesktopSession.WIDTH)},${DesktopSession.px(DesktopSession.HEIGHT)},$tx,$ty,0.063"
    }

    fun end() {
        session = false
        view = null
        calm()
    }

    private fun calm() {
        mouse = false; pinched = false; fist = false; handAt = 0L
        held = 0
        sticks = FloatArray(4)
    }

    // ------------------------------------------------------------------ comandi

    @Volatile var mouse = false
    @Volatile private var pinched = false
    @Volatile var fist = false
    @Volatile private var yaw = 0f
    @Volatile private var pitch = 0f
    @Volatile private var handAt = 0L
    @Volatile private var held = 0
    @Volatile private var sticks = FloatArray(4)

    fun aimed(yaw: Float, pitch: Float) { this.yaw = yaw; this.pitch = pitch; handAt = System.nanoTime() }
    fun hand(yaw: Float, pitch: Float, pinched: Boolean) { aimed(yaw, pitch); this.pinched = pinched }
    fun key(k: PadKey, down: Boolean) { val b = 1 shl k.ordinal; held = if (down) held or b else held and b.inv() }
    fun sticks(lx: Float, ly: Float, rx: Float, ry: Float) { sticks = floatArrayOf(lx, ly, rx, ry) }

    // ------------------------------------------------------------------ dalla pagina

    private val head = FloatArray(9)
    private val eye = FloatArray(3)

    /** Tutto quello che serve a un fotogramma, nell'ordine che si aspetta webxr.js; vuoto = sessione finita. */
    @Synchronized
    fun frame(id: Int): String {
        if (!session) return ""
        val now = System.nanoTime()
        if (!PoseHub.computeHead(now + 10_000_000L, head, advanceFollow = false)) for (i in 0..8) head[i] = if (i % 4 == 0) 1f else 0f
        log.add(id, now, head)
        EyePosition.last(eye)
        return pack(now)
    }

    private fun pack(now: Long): String {
        val q = Quat.fromMatrix(head)
        val byHand = now - handAt < 350_000_000L
        val b = StringBuilder(220)
        fun add(v: Float) { b.append(',').append(if (v.isFinite()) v else 0f) }
        fun add(on: Boolean) { b.append(if (on) ",1" else ",0") }
        b.append(0)
        add(q.x); add(q.y); add(q.z); add(q.w)
        for (v in eye) add(v)
        if (byHand) {
            val y = Math.toRadians(yaw.toDouble()); val p = Math.toRadians(pitch.toDouble())
            add((sin(y) * cos(p)).toFloat()); add(sin(p).toFloat()); add((-cos(y) * cos(p)).toFloat())
        } else { add(-head[2]); add(-head[5]); add(-head[8]) }
        fun key(k: PadKey) = held and (1 shl k.ordinal) != 0
        add(mouse || (byHand && pinched) || key(PadKey.A) || key(PadKey.R2)); add((byHand && fist) || key(PadKey.R1))
        add(key(PadKey.L2)); add(key(PadKey.L1))
        add(key(PadKey.X)); add(key(PadKey.Y)); add(key(PadKey.LEFT)); add(key(PadKey.UP))
        for (v in sticks) add(v)
        add(PadMouse.pointing)
        return b.toString()
    }

    private const val MARGIN = 1.14f
}
