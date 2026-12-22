package com.rayneodex.hands

import com.rayneodex.math.OneEuro
import kotlin.math.abs
import kotlin.math.hypot

/**
 * La mano come un mouse: conta di quanto si sposta, non dove punta. Niente allineamento, niente viso (la linea occhio-dito
 * tremava di gradi ogni volta che la mano passava davanti alla faccia, 2026-12-22), e bastano pochi centimetri, così la mano
 * resta dove la camera la vede. Si segue il centro delle nocche, che pizzicando non si sposta.
 *
 * Solo conti, niente Android. Angoli negli assi degli schermi: destra e su positivi.
 */
class HandMouse {
    private val fx = OneEuro(minCutoff = 1.2f, beta = 0.25f)
    private val fy = OneEuro(minCutoff = 1.2f, beta = 0.25f)
    private val now = FloatArray(3)
    private val was = FloatArray(3)
    private var heading: FloatArray? = null
    private var tracking = false
    private var lastT = 0L
    private var z = 0f
    private var rawX = 0f
    private var rawY = 0f
    private var outX = 0f
    private var outY = 0f

    var yaw = 0f
        private set
    var pitch = 0f
        private set
    /** Ha già un posto da cui partire. */
    var placed = false
        private set
    /** Dove sta la mano, in metri: serve solo a sapere quale delle due è più a destra o più in alto. */
    var right = 0f
        private set
    var up = 0f
        private set
    /** Gradi al secondo del puntatore, anche mentre è tenuto fermo. */
    var speed = 0f
        private set

    fun put(yaw: Float, pitch: Float) {
        this.yaw = yaw
        this.pitch = pitch
        placed = true
    }

    /** Mano chiusa a pugno o persa: si riparte da dove sta il puntatore, come alzando un mouse dal tavolo. */
    fun lift() {
        tracking = false
    }

    /**
     * [x],[y] = nocche nell'immagine girata di [turn], in frazioni della distanza; [depth] = distanza in metri.
     * [frozen] = le dita si stanno chiudendo: la mano si segue ma il puntatore resta sul bersaglio.
     */
    fun move(rot: FloatArray, spot: Int, x: Float, y: Float, depth: Float, turn: Int, front: Boolean, t: Long, gain: Float, frozen: Boolean) {
        val h = heading ?: PhoneTurn.forward(rot, spot)?.also { heading = it } ?: return
        PhoneTurn.toDevice(x, y, 1f, turn, front, now)
        if (!tracking || t - lastT !in 1..250_000_000L || (0..2).any { abs(now[it] - was[it]) > 0.3f }) {
            tracking = true
            lastT = t
            z = depth
            now.copyInto(was)
            rawX = 0f; rawY = 0f; outX = 0f; outY = 0f
            fx.reset(); fy.reset()
            fx.filter(0f, 0f); fy.filter(0f, 0f)
            return
        }
        val dt = (t - lastT) / 1e9f
        lastT = t
        // la distanza misurata balla: cambia piano, e da sola non muove niente
        z += (depth - z) * (dt / 0.6f).coerceAtMost(0.5f)
        val a = now[0] - was[0]; val b = now[1] - was[1]; val c = now[2] - was[2]
        val wx = (rot[0] * a + rot[1] * b + rot[2] * c) * z
        val wy = (rot[3] * a + rot[4] * b + rot[5] * c) * z
        val wz = (rot[6] * a + rot[7] * b + rot[8] * c) * z
        right = ((rot[0] * now[0] + rot[1] * now[1] + rot[2] * now[2]) * h[1] - (rot[3] * now[0] + rot[4] * now[1] + rot[5] * now[2]) * h[0]) * z
        up = (rot[6] * now[0] + rot[7] * now[1] + rot[8] * now[2]) * z
        now.copyInto(was)
        rawX += (wx * h[1] - wy * h[0]) * DEG_PER_M
        rawY += wz * DEG_PER_M
        val nx = fx.filter(rawX, dt)
        val ny = fy.filter(rawY, dt)
        val dx = nx - outX
        val dy = ny - outY
        outX = nx; outY = ny
        // piano = preciso, in fretta = lontano
        val k = gain * (0.55f + 1.25f * ((hypot(dx, dy) / dt - 8f) / 70f).coerceIn(0f, 1f))
        speed += (hypot(dx, dy) * k / dt - speed) * (dt / 0.1f).coerceAtMost(1f)
        if (frozen) return
        yaw += dx * k
        pitch += dy * k
    }

    private companion object {
        const val DEG_PER_M = 220f
    }
}
