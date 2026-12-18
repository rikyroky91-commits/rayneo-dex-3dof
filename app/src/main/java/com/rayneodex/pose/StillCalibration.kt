package com.rayneodex.pose

import kotlin.math.sqrt

/**
 * Calibrazione a occhiali fermi: almeno 1,5 s di campioni stabili per stimare
 * il bias del giroscopio e la direzione della gravità.
 */
class StillCalibration {
    class Result(val bias: FloatArray, val gravity: FloatArray)

    private val sumG = DoubleArray(3)
    private val sumA = DoubleArray(3)
    private var n = 0
    private var startT = 0L
    private var lastT = 0L

    fun reset() {
        sumG.fill(0.0); sumA.fill(0.0); n = 0; startT = 0L
    }

    val progress: Float
        get() = if (n == 0) 0f else ((lastT - startT) / 1.5e9f).coerceIn(0f, 1f)

    /** Giroscopio in rad/s, accelerometro in m/s², t in nanosecondi. */
    fun add(ax: Float, ay: Float, az: Float, gx: Float, gy: Float, gz: Float, t: Long): Result? {
        val gap = lastT != 0L && t - lastT > 100_000_000L
        lastT = t
        val aMag = sqrt(ax * ax + ay * ay + az * az)
        val gMag = Math.toDegrees(sqrt(gx * gx + gy * gy + gz * gz).toDouble())
        var moving = gap || aMag !in 8.8f..10.8f || gMag > 10.0
        if (!moving && n > 5) {
            // Movimento = scostamento dalla media corrente (il bias può essere di qualche grado/s).
            val dx = gx - sumG[0] / n
            val dy = gy - sumG[1] / n
            val dz = gz - sumG[2] / n
            if (Math.toDegrees(sqrt(dx * dx + dy * dy + dz * dz)) > 2.0) moving = true
        }
        if (moving) {
            reset()
            return null
        }
        if (n == 0) startT = t
        sumG[0] += gx.toDouble(); sumG[1] += gy.toDouble(); sumG[2] += gz.toDouble()
        sumA[0] += ax.toDouble(); sumA[1] += ay.toDouble(); sumA[2] += az.toDouble()
        n++
        if (n >= 30 && t - startT >= 1_500_000_000L) {
            val r = Result(
                floatArrayOf((sumG[0] / n).toFloat(), (sumG[1] / n).toFloat(), (sumG[2] / n).toFloat()),
                floatArrayOf((sumA[0] / n).toFloat(), (sumA[1] / n).toFloat(), (sumA[2] / n).toFloat()),
            )
            reset()
            return r
        }
        return null
    }
}
