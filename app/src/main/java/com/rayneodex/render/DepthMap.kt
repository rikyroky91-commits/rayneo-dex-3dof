package com.rayneodex.render

import kotlin.math.abs

/**
 * Dalla profondità grezza della rete (vicino = grande, scala diversa a ogni fotogramma) a una mappa 0..255 stabile:
 * estremi lisciati nel tempo, così la scena non «respira», e un minimo di ampiezza, così le pagine piatte restano piatte.
 * Al cambio di scena si riparte da zero. Solo conti, niente Android.
 */
class DepthMap(private val size: Int) {
    private val n = size * size
    private val shown = FloatArray(n)
    private val bins = IntArray(BINS)
    private var lo = 0f
    private var hi = 0f
    private var ready = false

    /** [raw] = uscita della rete; [cut] = scena nuova. Scrive in [out]. */
    fun update(raw: FloatArray, cut: Boolean, out: ByteArray): Boolean {
        var a = Float.MAX_VALUE
        var b = -Float.MAX_VALUE
        for (v in raw) {
            if (!v.isFinite()) return false
            if (v < a) a = v
            if (v > b) b = v
        }
        if (b - a < 1e-3f) return false
        // estremi senza le code: pochi punti sbagliati non devono schiacciare il resto
        bins.fill(0)
        val k = (BINS - 1) / (b - a)
        for (v in raw) bins[((v - a) * k).toInt()]++
        val tail = n / 50
        var i = 0
        var sum = 0
        while (sum + bins[i] < tail) sum += bins[i++]
        var j = BINS - 1
        sum = 0
        while (sum + bins[j] < tail) sum += bins[j--]
        val l = a + i / k
        val h = a + (j + 1) / k
        val fresh = cut || !ready
        val slow = if (fresh) 1f else 0.08f
        lo += slow * (l - lo)
        hi += slow * (h - hi)
        val mid = (lo + hi) / 2
        val range = maxOf(hi - lo, MIN_RANGE)
        for (p in 0 until n) {
            val d = ((raw[p] - mid) / range + 0.5f).coerceIn(0f, 1f)
            val e = d - shown[p]
            // dove qualcosa si muove segue in fretta, altrove si liscia il tremolio
            shown[p] += (if (fresh) 1f else (0.35f + 3f * abs(e)).coerceAtMost(1f)) * e
            out[p] = (shown[p] * 255f + 0.5f).toInt().toByte()
        }
        ready = true
        return true
    }

    companion object {
        private const val BINS = 256
        /** Ampiezza tipica: foto e film 850-1300, una pagina di testo ~400. */
        const val MIN_RANGE = 800f

        /** Quanto due immagini piccole sono diverse, 0..1; oltre [CUT] è un'altra scena. */
        fun difference(a: ByteArray, b: ByteArray): Float {
            var s = 0L
            var c = 0
            var i = 0
            while (i < a.size) {
                s += abs((a[i].toInt() and 255) - (b[i].toInt() and 255))
                c++
                i += 37 // un punto ogni tanto basta
            }
            return s / (255f * c)
        }

        const val CUT = 0.14f

        /** Spostamento massimo tra i due occhi, in frazione della larghezza: no, morbido, naturale, forte. */
        val STRENGTH = floatArrayOf(0f, 0.014f, 0.024f, 0.036f)
        val LABELS = listOf("no", "morbido", "naturale", "forte")
        val WHERE = listOf("ovunque", "solo a schermo intero")
    }
}
