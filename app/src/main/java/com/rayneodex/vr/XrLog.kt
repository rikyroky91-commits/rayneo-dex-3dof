package com.rayneodex.vr

import kotlin.math.abs

/**
 * Con quale posizione della testa è stata disegnata l'immagine che arriva dalla pagina. Fra il disegno e gli occhiali passano due o tre fotogrammi: la pagina
 * scrive in un angolo il numero di quello che ha disegnato (sei bit), da lì si misura il ritardo, e l'immagine si raddrizza sulla testa di adesso.
 * Solo conti; tempi in ns.
 */
class XrLog {
    private val id = IntArray(SIZE)
    private val at = LongArray(SIZE)
    private val rot = Array(SIZE) { FloatArray(9) }
    private var n = 0
    private val lags = ArrayDeque<Long>()
    /** Dal momento in cui la pagina chiede la testa a quello in cui la sua immagine arriva. */
    @Volatile var lag = 40_000_000L
        private set
    /** Misurato abbastanza volte: si può guardare più di rado. */
    val settled get() = lags.size >= KEEP

    @Synchronized
    fun reset() { n = 0; lags.clear(); lag = 40_000_000L }

    @Synchronized
    fun add(frame: Int, t: Long, m: FloatArray) {
        val i = n++ % SIZE
        id[i] = frame and 63; at[i] = t
        m.copyInto(rot[i])
    }

    /** L'immagine arrivata a [t] porta il numero [bits]. */
    @Synchronized
    fun seen(bits: Int, t: Long) {
        var best = -1L
        for (i in 0 until minOf(n, SIZE)) if (id[i] == bits && t - at[i] in 0L..250_000_000L) best = maxOf(best, at[i])
        if (best < 0) return
        lags.addLast(t - best)
        if (lags.size > KEEP) lags.removeFirst()
        lag = lags.sorted()[lags.size / 2]
    }

    /** La testa di allora in [out]; falso se non c'è ancora niente. */
    @Synchronized
    fun pick(t: Long, out: FloatArray): Boolean {
        var best = -1
        for (i in 0 until minOf(n, SIZE)) if (best < 0 || abs(at[i] - (t - lag)) < abs(at[best] - (t - lag))) best = i
        if (best < 0) return false
        rot[best].copyInto(out)
        return true
    }

    companion object {
        private const val SIZE = 48
        private const val KEEP = 15

        /** Dai colori letti (0-255) al numero; -1 se non è uno dei nostri quattro livelli. */
        fun bits(r: Int, g: Int, b: Int): Int {
            fun two(v: Int): Int { val k = (v + 42) / 85; return if (abs(v - k * 85) <= 24) k else -1 }
            val x = two(r); val y = two(g); val z = two(b)
            return if (x < 0 || y < 0 || z < 0) -1 else x or (y shl 2) or (z shl 4)
        }
    }
}
