package com.rayneodex.hands

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Scorrere piegando il polso, chiesto dall'utente per non dover muovere tutta la mano. Dita chiuse a pizzico e polso piegato in
 * su o in giù: la pagina scorre finché resta piegato, più è piegato più va veloce, e si ferma tornando dritti. Se invece si
 * sposta la mano intera è un trascinamento, come prima: lo decide quanto si è mosso il polso rispetto alle nocche.
 * Solo conti, niente Android.
 */
class WristScroll {
    enum class State {
        NONE,
        /** Potrebbe essere una piega: il trascinamento aspetta un attimo. */
        WAIT,
        ON,
    }

    var state = State.NONE
        private set
    private val from = FloatArray(4)
    private var zero = 0f
    private var angle = 0f
    private var z = 0f
    private var facing = true
    private var waited = 0f

    fun reset() {
        state = State.NONE
        waited = 0f
    }

    /** Dita appena chiuse. [w] = punti in metri, [px] = punti nell'immagine, [facing] = la camera guarda chi muove la mano. */
    fun begin(w: FloatArray, px: FloatArray, focal: Float, depth: Float, facing: Boolean) {
        reset()
        this.facing = facing
        z = depth / focal
        place(px).copyInto(from)
        zero = lean(w) ?: Float.NaN
        angle = zero
    }

    /** Ritorna gli scatti di rotella di questo istante: positivi verso l'alto della pagina. */
    fun update(w: FloatArray, px: FloatArray, dt: Float, gain: Float): Float {
        val now = lean(w) ?: return 0f
        if (zero.isNaN()) { zero = now; angle = now }
        angle += (now - angle) * (dt / 0.07f).coerceIn(0f, 1f)
        val bend = angle - zero
        val far = abs(bend)
        if (state != State.ON) {
            val at = place(px)
            val wrist = hypot(at[0] - from[0], at[1] - from[1])
            val knuckles = hypot(at[2] - from[2], at[3] - from[3])
            state = when {
                far > START && wrist < 0.035f -> State.ON
                far > 4f && wrist < 0.5f * knuckles + 0.004f && waited < 0.6f -> { waited += dt; State.WAIT }
                else -> State.NONE
            }
            if (state != State.ON) return 0f
        }
        if (far < REST) return 0f
        val much = ((far - REST) / 28f).coerceAtMost(1f)
        val speed = (0.8f + 15f * much.pow(1.6f)) * gain
        return (if (bend > 0) speed else -speed) * dt
    }

    /** Polso e centro delle nocche nell'immagine, in metri alla distanza di partenza. */
    private fun place(px: FloatArray) = floatArrayOf(px[0] * z, px[1] * z, (px[10] + px[18] + px[26] + px[34]) / 4 * z, (px[11] + px[19] + px[27] + px[35]) / 4 * z)

    /** Inclinazione della mano in gradi: 0 = dita in avanti, 90 = in alto. Niente se la mano sta di traverso. */
    private fun lean(w: FloatArray): Float? {
        fun mid(k: Int) = (w[15 + k] + w[27 + k] + w[39 + k] + w[51 + k]) / 4 - w[k]
        val side = mid(0)
        val up = -mid(1)
        val ahead = if (facing) -mid(2) else mid(2)
        val flat = hypot(up, ahead)
        if (flat < 0.5f * sqrt(side * side + flat * flat) || flat < 0.02f) return null
        // il taglio dell'angolo sta all'indietro, dove una mano non arriva
        val a = Math.toDegrees(atan2(up, ahead).toDouble()).toFloat()
        return if (a < -120f) a + 360f else a
    }

    private companion object {
        const val START = 13f
        const val REST = 8f
    }
}
