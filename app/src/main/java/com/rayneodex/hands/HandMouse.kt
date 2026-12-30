package com.rayneodex.hands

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
    // prima filtrava a 0,5 Hz sotto gli 11 gradi al secondo e poi recuperava di colpo: la mano partiva, il puntatore no, e poi saltava
    private val smooth = HandLead(slow = 4f, quick = 0.2f, lead = 0f, calm = 2f)
    private val now = FloatArray(3)
    private val raw = FloatArray(3)
    private val rawWas = FloatArray(3)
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
    /** Gradi al secondo della mano, prima di [move] «gain»: non dipende dalla velocità scelta, e vale anche a puntatore fermo. */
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
     * [touching] = dita chiuse: si trascina piano, perché pizzicando la mano si sposta sempre un po' e un clic non deve diventare un trascinamento.
     */
    fun move(rot: FloatArray, spot: Int, x: Float, y: Float, depth: Float, turn: Int, front: Boolean, t: Long, gain: Float, frozen: Boolean, touching: Boolean = false) {
        val h = heading ?: PhoneTurn.forward(rot, spot)?.also { heading = it } ?: return
        PhoneTurn.toDevice(x, y, 1f, turn, front, raw)
        // Le immagini le leggono due reti a turno, e ognuna mette la mano 2-4 mm più in qua o più in là: il puntatore faceva avanti e indietro a ogni
        // immagine («troppi scatti», 2026-12-29). La media di due letture di fila lo toglie del tutto, e vale per l'istante in mezzo ([HandInput.One.at]).
        val fresh = !tracking || t - lastT !in 1..250_000_000L || (0..2).any { abs(raw[it] - rawWas[it]) > 0.3f }
        for (i in 0..2) now[i] = if (fresh) raw[i] else (raw[i] + rawWas[i]) / 2
        raw.copyInto(rawWas)
        if (fresh) {
            tracking = true
            lastT = t
            z = depth
            now.copyInto(was)
            rawX = 0f; rawY = 0f; outX = 0f; outY = 0f
            smooth.reset()
            smooth.add(0f, 0f, 0f)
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
        smooth.add(rawX, rawY, dt)
        val nx = smooth.x
        val ny = smooth.y
        val dx = nx - outX
        val dy = ny - outY
        outX = nx; outY = ny
        // piano = preciso, in fretta = lontano. Mirando basta poco: all'icona accanto si arriva con 1 cm, prima 1,7 («devo spostare tanto la mano», 2026-12-29)
        // la velocità è quella dell'ultimo decimo di secondo: con quella del singolo passo il guadagno cambiava a ogni immagine
        speed += (hypot(dx, dy) / dt - speed) * (dt / 0.1f).coerceAtMost(1f)
        val v = speed
        val k = gain * if (touching) 0.55f + 1.25f * ((v - 8f) / 70f).coerceIn(0f, 1f) else boost(v)
        if (frozen) return
        yaw += dx * k
        pitch += dy * k
    }

    companion object {
        private const val DEG_PER_M = 220f

        /** Mirando: piano = preciso, in fretta = lontano. */
        fun boost(speed: Float) = 0.9f + 1.3f * ((speed - 4f) / 30f).coerceIn(0f, 1f)
    }
}
