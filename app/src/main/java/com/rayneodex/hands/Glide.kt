package com.rayneodex.hands

/**
 * Movimento fluido da letture rade: la mano arriva 28 volte al secondo e a intervalli irregolari, lo schermo ne disegna 60 o 120. Prima il
 * disegno inseguiva l'ultima lettura, e a ogni arrivo ripartiva di scatto («come se mancassero frame», 2026-12-29). Qui si disegna un attimo
 * indietro, fra due letture vere, usando l'ora dello scatto e non quella di arrivo. Se la prossima tarda si prosegue per mezzo intervallo al
 * massimo, poi si torna sull'ultima vera: senza questo si perdeva metà del guadagno.
 *
 * In simulazione, con i tempi di quella prova: scatti meno della metà, e ritardo uguale o minore dell'inseguimento.
 */
class Glide(private val size: Int) {
    private val at = LongArray(N)
    private val v = Array(N) { FloatArray(size) }
    private var n = 0
    private var late = 0f
    private var gap = 0f
    private var shown = 0L

    @Synchronized
    fun reset() { n = 0; shown = 0L }

    /** Lettura scattata a [t] e arrivata a [now], in nanosecondi. */
    @Synchronized
    fun push(t: Long, now: Long, values: FloatArray) {
        if (n > 0) {
            val step = t - at[(n - 1) % N]
            if (step <= 0) return
            if (step > LOST) reset() else gap += (step - gap) * (if (n == 1 && gap == 0f) 1f else 0.1f)
        }
        val l = (now - t).toFloat()
        if (n == 0) late = l else late += (l - late) * 0.1f
        at[n % N] = t
        values.copyInto(v[n % N], 0, 0, size)
        n++
    }

    /** Dove disegnare adesso. Falso = niente di recente: vale quello che si sa già. */
    @Synchronized
    fun at(now: Long, out: FloatArray): Boolean {
        if (n == 0) return false
        val newest = at[(n - 1) % N]
        if (now - newest > late + LOST) return false
        shown = maxOf(shown, now - (late + gap * BEHIND).toLong())
        var k = n - 1
        val first = maxOf(0, n - N)
        while (k > first && at[(k - 1) % N] > shown) k--
        if (k == first) { v[k % N].copyInto(out, 0, 0, size); return true }
        val a = at[(k - 1) % N]
        val step = (at[k % N] - a).toFloat()
        val over = (shown - at[k % N]) / gap.coerceAtLeast(1f)
        val u = if (over <= 0f) ((shown - a) / step).coerceAtLeast(0f)
            else 1f + gap / step * (if (over < 1f) minOf(over, AHEAD) else maxOf(0f, AHEAD - (over - 1f)))
        val from = v[(k - 1) % N]
        val to = v[k % N]
        for (i in 0 until size) out[i] = from[i] + (to[i] - from[i]) * u
        return true
    }

    private companion object {
        const val N = 8
        /** Quanti intervalli indietro: poco più di uno, per le letture che arrivano tardi. */
        const val BEHIND = 1.25f
        const val AHEAD = 0.5f
        const val LOST = 200_000_000L
    }
}
