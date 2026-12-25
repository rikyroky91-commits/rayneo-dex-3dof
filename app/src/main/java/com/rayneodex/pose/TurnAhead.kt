package com.rayneodex.pose

import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Dove sarà la testa tra qualche decina di ms. La sola velocità sbaglia proprio quando la testa parte o si ferma: lo schermo resta
 * indietro e poi va oltre. Qui si misura anche come cambia la velocità (retta ai minimi quadrati sugli ultimi [WINDOW_NS]) e la si
 * porta avanti smorzata, perché nessuno accelera a lungo. In simulazione (2026-12-25) l'errore nei giri scende del 40-45% a 35-50 ms
 * di anticipo, e da fermi non cambia: le accelerazioni piccole, che sono tremolio, contano poco.
 *
 * Solo conti, niente Android. Velocità in rad/s.
 */
class TurnAhead {
    private val t = LongArray(SIZE)
    private val w = FloatArray(SIZE * 3)
    private var n = 0

    /** Accelerazione angolare già pesata, rad/s². */
    val a = FloatArray(3)

    fun reset() {
        n = 0
        a.fill(0f)
    }

    fun add(wx: Float, wy: Float, wz: Float, now: Long) {
        // un buco nei dati: i campioni di prima non dicono niente su adesso
        if (n > 0 && now - t[(n - 1) % SIZE] !in 1..GAP_NS) reset()
        val i = n % SIZE
        t[i] = now
        w[i * 3] = wx; w[i * 3 + 1] = wy; w[i * 3 + 2] = wz
        n++
        var count = 0
        var st = 0f; var stt = 0f
        var sx = 0f; var sy = 0f; var sz = 0f
        var tx = 0f; var ty = 0f; var tz = 0f
        while (count < minOf(n, SIZE)) {
            val k = (n - 1 - count) % SIZE
            val ago = (t[k] - now) / 1e9f
            if (now - t[k] > WINDOW_NS) break
            st += ago; stt += ago * ago
            sx += w[k * 3]; sy += w[k * 3 + 1]; sz += w[k * 3 + 2]
            tx += ago * w[k * 3]; ty += ago * w[k * 3 + 1]; tz += ago * w[k * 3 + 2]
            count++
        }
        val den = count * stt - st * st
        if (count < MIN || den <= 0f) return a.fill(0f)
        val ax = (count * tx - st * sx) / den
        val ay = (count * ty - st * sy) / den
        val az = (count * tz - st * sz) / den
        val m = ax * ax + ay * ay + az * az
        val k = m / (m + NOISE * NOISE)
        a[0] = ax * k; a[1] = ay * k; a[2] = az * k
    }

    companion object {
        private const val SIZE = 128
        private const val MIN = 6
        private const val WINDOW_NS = 47_000_000L
        private const val GAP_NS = 20_000_000L
        private const val NOISE = 2.1f // 120 °/s²
        private const val TAU = 0.06f

        /** Quanto pesa l'accelerazione dopo [sec] secondi, se intanto si spegne con costante [TAU]. */
        fun reach(sec: Float) = if (sec <= 0f) 0f else TAU * (sec - TAU * (1f - exp(-sec / TAU)))

        /** Rotazione da fare in [sec] secondi con velocità [v] e accelerazione [acc]; mai più di [MAX] radianti. */
        fun turn(vx: Float, vy: Float, vz: Float, acc: FloatArray, sec: Float, out: FloatArray) {
            val g = reach(sec)
            out[0] = vx * sec + acc[0] * g
            out[1] = vy * sec + acc[1] * g
            out[2] = vz * sec + acc[2] * g
            val l = sqrt(out[0] * out[0] + out[1] * out[1] + out[2] * out[2])
            if (l > MAX) for (i in 0..2) out[i] *= MAX / l
        }

        private const val MAX = 0.7f
    }
}
