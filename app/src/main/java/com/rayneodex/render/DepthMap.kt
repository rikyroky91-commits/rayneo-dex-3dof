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
        /** Il piano dello schermo: chi sta qui non si sposta. Lo stesso numero è nello shader. */
        const val PLANE = 0.55f
        /** Pendenza massima della profondità dolce, per larghezza dello schermo. */
        const val SLOPE = 1.6f
        private const val REACH = 0.11f

        /**
         * Profondità dolce per il desktop, da [sharp] (0..255). La rete prende lo sfondo per una scena vera, e con i suoi bordi netti un pezzo di sfondo passava davanti alle
         * icone e le tagliava (2026-12-29). Qui i bordi si allargano e la pendenza ha un tetto: nessun punto può scavalcare quello accanto.
         */
        fun soften(sharp: ByteArray, size: Int, aspect: Float = 16f / 9f): ByteArray {
            val a = FloatArray(size * size) { (sharp[it].toInt() and 255) / 255f }
            val b = FloatArray(size * size)
            val r = maxOf(1, (REACH * size).toInt())
            repeat(3) { // tre medie di fila sono quasi una campana
                smooth(a, b, size, r, 1, size); smooth(b, a, size, r, size, 1)
            }
            var steep = 0f
            for (y in 0 until size) for (x in 0 until size) {
                val v = a[y * size + x]
                if (x > 0) steep = maxOf(steep, abs(v - a[y * size + x - 1]) * size)
                // in verticale le righe di testo si inclinano: conta di più, perché lo schermo è più largo che alto
                if (y > 0) steep = maxOf(steep, abs(v - a[(y - 1) * size + x]) * size * aspect)
            }
            val k = if (steep > SLOPE) SLOPE / steep else 1f
            return ByteArray(size * size) { ((PLANE + (a[it] - PLANE) * k).coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte() }
        }

        /** Media mobile lungo una direzione: [step] fra un punto e il seguente, [line] fra una riga e l'altra. Oltre il bordo si ripete l'ultimo punto. */
        private fun smooth(from: FloatArray, to: FloatArray, size: Int, r: Int, step: Int, line: Int) {
            val w = 1f / (2 * r + 1)
            for (l in 0 until size) {
                val o = l * line
                fun at(i: Int) = from[o + i.coerceIn(0, size - 1) * step]
                var sum = 0f
                for (i in -r..r) sum += at(i)
                for (i in 0 until size) {
                    to[o + i * step] = sum * w
                    sum += at(i + r + 1) - at(i - r)
                }
            }
        }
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
