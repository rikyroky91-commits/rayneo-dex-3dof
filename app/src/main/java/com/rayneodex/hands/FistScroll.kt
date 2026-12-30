package com.rayneodex.hands

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow

/**
 * Scorrere col pugno (chiesto dall'utente, 2026-12-30): mano chiusa che va su o giù, col polso o tutta intera. Conta dove stanno le nocche, che si spostano in tutti e
 * due i modi. Allontanandosi dal punto in cui si è chiusa la pagina la segue subito; tenuta lontana continua da sola; tornando indietro non scorre al contrario,
 * così si può ripetere il gesto senza riaprire la mano. Fermo resta il pugno del menu: sui diari di quel giorno i cinque pugni che l'hanno aperto si
 * spostavano in altezza di meno di un centimetro, passato il primo quarto di secondo. Solo conti, niente Android.
 */
class FistScroll {
    /** Sta scorrendo. */
    var on = false
        private set
    private var from = 0L
    private var shutAt = 0L
    private var last = 0L
    private var x = 0f
    private var y = 0f
    private var side = 0
    private var peak = 0f
    private var sure = 0

    fun reset() {
        on = false
        from = 0L
        sure = 0
    }

    /**
     * Un'immagine della mano. [curl] = quanto è chiusa ([HandPose.curl]), [dx],[dy] = metri fatti dall'immagine prima (su positivo), [free] = non sta facendo altro.
     * Ritorna scatti al secondo: positivi se il pugno è andato in su.
     */
    fun step(curl: Float, dx: Float, dy: Float, t: Long, free: Boolean): Float {
        val dt = if (last == 0L) 0f else ((t - last) / 1e9f).coerceIn(0f, 0.2f)
        last = t
        if (!free) { reset(); return 0f }
        if (curl > (if (from == 0L) SHUT else LOOSE)) {
            // riaprendola le nocche si spostano, e qualche immagine è letta male: per un attimo non conta niente
            if (from != 0L && t - shutAt > OPEN_NS) reset()
            return 0f
        }
        if (from == 0L) { from = t; x = 0f; y = 0f; sure = 0 }
        shutAt = t
        // chiudendosi la mano si sposta anche di due centimetri
        if (t - from < SETTLE_NS) { x = 0f; y = 0f; return 0f }
        x += dx; y += dy
        val far = abs(y)
        val now = if (y > 0) 1 else -1
        if (!on) {
            sure = if (far > START && far > abs(x)) sure + 1 else 0
            if (sure < 2) return 0f
            on = true
            side = now
            peak = START
        }
        if (far < REST) { peak = 0f; return 0f }
        if (now != side) { side = now; peak = 0f }
        var out = 0f
        if (far > peak && dt > 0f) {
            out = (far - maxOf(peak, REST)) * GRAB / dt
            peak = far
        }
        if (far > HOLD) out += FAST * ((far - HOLD) / 0.05f).coerceAtMost(1f).pow(1.4f)
        return side * out.coerceAtMost(60f)
    }

    companion object {
        private const val SHUT = 1.1f
        private const val LOOSE = 1.25f
        private const val SETTLE_NS = 250_000_000L
        private const val OPEN_NS = 90_000_000L
        private const val START = 0.015f
        private const val REST = 0.007f
        /** Oltre, la pagina continua da sola. */
        private const val HOLD = 0.02f
        /** Scatti di rotella al metro. */
        private const val GRAB = 200f
        private const val FAST = 14f

        /** Spostamento della mano fra due immagini in metri, di lato e in su. [a],[b] = direzioni in assi del telefono, [r] = come sta il telefono. */
        fun shift(r: FloatArray, a: FloatArray, b: FloatArray, z: Float, out: FloatArray) {
            val x = b[0] - a[0]; val y = b[1] - a[1]; val w = b[2] - a[2]
            out[0] = hypot(r[0] * x + r[1] * y + r[2] * w, r[3] * x + r[4] * y + r[5] * w) * z * if (x < 0) -1 else 1
            out[1] = (r[6] * x + r[7] * y + r[8] * w) * z
        }
    }
}
