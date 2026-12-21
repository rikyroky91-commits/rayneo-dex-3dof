package com.rayneodex.pose

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Bias del giroscopio, solo da davvero fermi (occhiali appoggiati): finestre di 1 s in cui il giroscopio è piatto
 * quanto il suo rumore (0,07 °/s misurati sugli Air 4 Pro). Con gli occhiali addosso la testa oscilla sempre di più:
 * scambiare quelle oscillazioni per bias creava la deriva. Di fabbrica il bias è già quasi zero (0,01 °/s).
 */
class StillCalibration {
    private val sum = DoubleArray(3)
    private val sum2 = DoubleArray(3)
    private var n = 0
    private var startT = 0L

    fun reset() {
        sum.fill(0.0); sum2.fill(0.0); n = 0
    }

    /** Giroscopio in rad/s, t in nanosecondi. Restituisce il bias (rad/s) alla fine di una finestra ferma. */
    fun add(gx: Float, gy: Float, gz: Float, t: Long): FloatArray? {
        if (n == 0) startT = t
        acc(0, gx); acc(1, gy); acc(2, gz)
        n++
        if (t - startT < 1_000_000_000L) return null
        var still = n >= 100
        val mean = FloatArray(3)
        for (i in 0..2) {
            val m = sum[i] / n
            val sd = Math.toDegrees(sqrt((sum2[i] / n - m * m).coerceAtLeast(0.0)))
            if (sd > MAX_SD_DEG || abs(Math.toDegrees(m)) > MAX_BIAS_DEG) still = false
            mean[i] = m.toFloat()
        }
        reset()
        return if (still) mean else null
    }

    private fun acc(i: Int, v: Float) {
        sum[i] += v.toDouble(); sum2[i] += v.toDouble() * v
    }

    private companion object {
        const val MAX_SD_DEG = 0.13
        const val MAX_BIAS_DEG = 12.0
    }
}
