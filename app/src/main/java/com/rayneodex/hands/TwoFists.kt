package com.rayneodex.hands

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Due mani chiuse, e si allontanano o si avvicinano: tutti gli schermi crescono o si stringono, come tirando un telo (chiesto dall'utente, 2026-12-30).
 * La prima versione si fidava del gesto del menu, che vale solo se prima si è vista la mano aperta: nella prova le mani entravano già chiuse, una secondo e mezzo dopo
 * l'altra, e per dieci secondi non è successo niente. Due pugni insieme non sono ambigui, quindi qui basta che siano chiuse. Solo conti, niente Android.
 */
class TwoFists(private val min: Float, private val max: Float) {
    private class Hand {
        /** Da quando è chiusa; 0 = aperta. */
        var from = 0L
        var shutAt = 0L
        var t = 0L
        var x = 0f
        var y = 0f
        var free = true
        /** Ha già tirato: fino a quando non si riapre non fa altro. */
        var spent = false
    }

    private val hands = HashMap<String, Hand>()
    private var a: Hand? = null
    private var b: Hand? = null
    private var size: Stretch? = null

    /** Due pugni riconosciuti insieme. */
    val paired get() = size != null
    /** Si stanno tirando davvero. */
    val live get() = size?.live == true

    /** Questa mano è impegnata: non punta, non clicca, non apre il menu. */
    fun busy(key: String) = hands[key]?.spent == true

    /**
     * Un'immagine della mano [key]. [shut] = chiusa, [x],[y] = dove sta, in frazioni della distanza, [free] = non sta facendo altro,
     * [deg] = grandezza degli schermi adesso. Ritorna quella nuova, o null se non cambia.
     */
    fun step(key: String, shut: Boolean, x: Float, y: Float, t: Long, free: Boolean, deg: Float): Float? {
        val h = hands.getOrPut(key) { Hand() }
        h.t = t; h.x = x; h.y = y; h.free = free
        if (shut) {
            if (h.from == 0L) h.from = t
            h.shutAt = t
        } else if (h.from != 0L && t - h.shutAt > OPEN_NS) {
            // qualche immagine letta male non lascia la presa
            h.from = 0L
            h.spent = false
            if (h === a || h === b) end()
        }
        val s = size
        if (s == null) {
            if (!ready(h, t)) return null
            val o = hands.values.firstOrNull { it !== h && ready(it, t) } ?: return null
            // un pugno lasciato lì mentre l'altra mano lavora non conta
            if (abs(o.from - h.from) > TOGETHER_NS) return null
            a = o; b = h
            size = Stretch(hypot(o.x - h.x, o.y - h.y), deg, min, max, Stretch.FISTS)
            return null
        }
        val p = a!!; val q = b!!
        if (!s.live && (!p.free || !q.free)) { end(); return null }
        if (h !== p && h !== q) return null
        val to = s.at(hypot(p.x - q.x, p.y - q.y))
        if (!s.live) return null
        p.spent = true; q.spent = true
        return to
    }

    private fun ready(h: Hand, t: Long) = h.free && !h.spent && h.from != 0L && t - h.from >= HOLD_NS && t - h.shutAt < OPEN_NS && t - h.t < SEEN_NS

    /** La mano non si vede più. */
    fun drop(key: String) {
        val h = hands.remove(key) ?: return
        if (h === a || h === b) end()
    }

    fun reset() { hands.clear(); end() }

    private fun end() { a = null; b = null; size = null }

    private companion object {
        const val HOLD_NS = 200_000_000L
        const val OPEN_NS = 300_000_000L
        const val SEEN_NS = 200_000_000L
        const val TOGETHER_NS = 3_000_000_000L
    }
}
