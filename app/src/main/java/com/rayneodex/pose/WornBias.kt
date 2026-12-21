package com.rayneodex.pose

import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Errore costante del giroscopio con gli occhiali **addosso**. Gli occhiali si tarano da soli, ma se partono mentre
 * vengono mossi può restare un errore di 2-3 °/s (visto il 2026-12-21): lo schermo scivola e si inclina finché non
 * restano fermi sul tavolo. Qui: finestre di 1 s a testa quasi ferma (gravità costante, giroscopio regolare) in cui il
 * giroscopio segna comunque una rotazione. Serve la stessa rotazione per due finestre di fila; sotto 0,7 °/s non si
 * corregge di colpo, perché possono essere i piccoli movimenti della testa.
 *
 * Sotto quella soglia si impara piano ([LEARN] a finestra): 0,3 °/s ignorati sono 18° di deriva al minuto. Le piccole
 * oscillazioni della testa si annullano nel tempo, l'errore no. Conta solo la finestra in mezzo a tre quiete, così le
 * code dei movimenti non entrano (sulle registrazioni vere del 2026-12-21 entrando creavano deriva).
 */
class WornBias {
    private val sum = DoubleArray(3)
    private val sum2 = DoubleArray(3)
    private val a1 = DoubleArray(3)
    private val a2 = DoubleArray(3)
    private var n = 0
    private var startT = 0L
    private var prev: FloatArray? = null
    private val quiet = ArrayDeque<FloatArray>()
    /** Quanto è stato corretto in tutto con l'apprendimento lento, °/s (per la diagnostica). */
    @Volatile var learnedDeg = 0f
        private set

    fun reset() {
        clear()
        prev = null
        quiet.clear()
        learnedDeg = 0f
    }

    private fun clear() {
        sum.fill(0.0); sum2.fill(0.0); a1.fill(0.0); a2.fill(0.0); n = 0
    }

    /** Giroscopio già senza bias (rad/s), accelerometro, t in ns. Restituisce quanto aggiungere al bias, o null. */
    fun add(wx: Float, wy: Float, wz: Float, ax: Float, ay: Float, az: Float, t: Long): FloatArray? {
        if (n == 0) startT = t
        sum[0] += wx.toDouble(); sum[1] += wy.toDouble(); sum[2] += wz.toDouble()
        sum2[0] += wx.toDouble() * wx; sum2[1] += wy.toDouble() * wy; sum2[2] += wz.toDouble() * wz
        val half = if (t - startT < WINDOW_NS / 2) a1 else a2
        half[0] += ax.toDouble(); half[1] += ay.toDouble(); half[2] += az.toDouble()
        n++
        if (t - startT < WINDOW_NS) return null

        var steady = n >= 100 && angleDeg(a1, a2) < MAX_TILT_DEG
        val mean = FloatArray(3)
        for (i in 0..2) {
            val m = sum[i] / n
            if (Math.toDegrees(sqrt((sum2[i] / n - m * m).coerceAtLeast(0.0))) > MAX_SD_DEG) steady = false
            mean[i] = m.toFloat()
        }
        clear()
        val size = normDeg(mean[0], mean[1], mean[2])
        if (steady && size < MIN_ERROR_DEG) {
            prev = null
            quiet.addLast(mean)
            if (quiet.size > 3) quiet.removeFirst()
            if (quiet.size < 3) return null
            val e = FloatArray(3) { quiet[1][it] * LEARN }
            // le finestre in attesa erano misurate col bias di prima
            for (q in quiet) for (i in 0..2) q[i] -= e[i]
            learnedDeg += normDeg(e[0], e[1], e[2]).toFloat()
            return e
        }
        quiet.clear()
        if (!steady || size > MAX_ERROR_DEG) {
            prev = null
            return null
        }
        val p = prev
        if (p == null || normDeg(mean[0] - p[0], mean[1] - p[1], mean[2] - p[2]) > MAX_DIFF_DEG) {
            prev = mean
            return null
        }
        prev = null
        return FloatArray(3) { (mean[it] + p[it]) / 2 }
    }

    private fun normDeg(x: Float, y: Float, z: Float) = Math.toDegrees(sqrt((x * x + y * y + z * z).toDouble()))

    private fun angleDeg(a: DoubleArray, b: DoubleArray): Double {
        val d = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        val l = sqrt((a[0] * a[0] + a[1] * a[1] + a[2] * a[2]) * (b[0] * b[0] + b[1] * b[1] + b[2] * b[2]))
        return if (l < 1e-6) 180.0 else Math.toDegrees(acos((d / l).coerceIn(-1.0, 1.0)))
    }

    private companion object {
        const val WINDOW_NS = 1_000_000_000L
        const val MAX_SD_DEG = 1.0
        const val MAX_TILT_DEG = 0.5
        const val MIN_ERROR_DEG = 0.7
        const val MAX_ERROR_DEG = 12.0
        const val MAX_DIFF_DEG = 0.5
        const val LEARN = 0.05f
    }
}
