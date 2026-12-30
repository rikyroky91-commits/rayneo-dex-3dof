package com.rayneodex.pose

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Bias del giroscopio, solo da davvero fermi (occhiali appoggiati): finestre di 1 s in cui il giroscopio è piatto
 * quanto il suo rumore (0,07 °/s misurati sugli Air 4 Pro). Con gli occhiali addosso la testa oscilla sempre di più:
 * scambiare quelle oscillazioni per bias creava la deriva. Un cenno lento e regolarissimo ha però il giroscopio altrettanto piatto: lì la gravità gira, e lo smentisce.
 * Di fabbrica il bias è già quasi zero (0,01 °/s).
 */
class StillCalibration {
    private val sum = DoubleArray(3)
    private val sum2 = DoubleArray(3)
    private var n = 0
    private var startT = 0L
    private val first = FloatArray(3)
    private val second = FloatArray(3)

    fun reset() {
        sum.fill(0.0); sum2.fill(0.0); n = 0; first.fill(0f); second.fill(0f)
    }

    /** Giroscopio in rad/s, t in nanosecondi, accelerometro in qualsiasi unità. Restituisce il bias (rad/s) alla fine di una finestra ferma. */
    fun add(gx: Float, gy: Float, gz: Float, t: Long, ax: Float = 0f, ay: Float = 0f, az: Float = 0f): FloatArray? {
        if (n == 0) startT = t
        acc(0, gx); acc(1, gy); acc(2, gz)
        val half = if (t - startT < 500_000_000L) first else second
        half[0] += ax; half[1] += ay; half[2] += az
        n++
        if (t - startT < 1_000_000_000L) return null
        var still = n >= 100 && leaned() < MAX_LEAN_DEG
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

    /** Di quanto è girata la gravità tra la prima e la seconda metà della finestra, gradi. */
    private fun leaned(): Double {
        val a = com.rayneodex.math.Vec3.length(first) * com.rayneodex.math.Vec3.length(second)
        if (a < 1e-6f) return 0.0
        return Math.toDegrees(kotlin.math.asin((com.rayneodex.math.Vec3.length(com.rayneodex.math.Vec3.cross(first, second)) / a).coerceAtMost(1f).toDouble()))
    }

    private fun acc(i: Int, v: Float) {
        sum[i] += v.toDouble(); sum2[i] += v.toDouble() * v
    }

    private companion object {
        const val MAX_SD_DEG = 0.13
        const val MAX_LEAN_DEG = 0.2 // un cenno di 0,4 gradi al secondo
        const val MAX_BIAS_DEG = 12.0
    }
}
