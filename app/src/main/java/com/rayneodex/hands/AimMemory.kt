package com.rayneodex.hands

import com.rayneodex.desktop.SnapTargets.Box

/**
 * Su cosa si era fermi un attimo prima di pizzicare. Chiudendo le dita testa e mano si muovono un po', e il puntatore può scivolare sul pulsante
 * accanto o nel vuoto proprio in quel momento: se ci è passato appena, vale quello di prima, su cui si era rimasti. Solo conti.
 */
class AimMemory {
    private var now: Box? = null
    private var since = 0L
    private var last: Box? = null
    private var lastFor = 0L
    private var lastEnd = 0L

    fun reset() { now = null; last = null; since = 0L; lastFor = 0L }

    /** Agganciato a [box] (null = niente) in questo istante. */
    fun add(box: Box?, t: Long) {
        val was = now
        // gli stessi riquadri si rileggono più volte al secondo: conta la posizione
        if (if (was == null) box == null && since != 0L else box != null && was.same(box)) return
        // si ricorda solo un posto in cui ci si era fermati: due passaggi veloci non lo cancellano
        if (was != null && t - since >= STAYED_NS) { last = was; lastFor = t - since; lastEnd = t }
        now = box
        since = t
    }

    /** Il pulsante che si voleva, con le dita che hanno cominciato a chiudersi in [t]. */
    fun wanted(t: Long): Box? {
        val l = last ?: return now
        return if (t - since < PASSING_NS && t - lastEnd < PASSING_NS && lastFor >= STAYED_NS) l else now
    }

    private companion object {
        const val STAYED_NS = 250_000_000L
        const val PASSING_NS = 160_000_000L
    }
}
