package com.rayneodex.hands

import kotlin.math.abs
import kotlin.math.exp

/**
 * La corona dell'orologio ingrandisce e rimpicciolisce gli schermi (chiesto dall'utente, 2026-12-30). TDInput chiama il messaggio «delta», ma ci scrive a che punto è la
 * corona: nella prima prova vera valeva da 22 a 100, sempre positiva, e presa per uno spostamento ingrandiva soltanto. Conta quindi la differenza fra un messaggio e il
 * prossimo. Il passo è limitato nel tempo, perché i messaggi arrivano dalla rete: una raffica non deve far saltare gli schermi. Solo conti.
 */
class CrownZoom {
    private var from: String? = null
    private var at = 0L
    private var room = BURST
    /** Dove sta la corona; NaN = non si è ancora mossa. */
    var value = Float.NaN
        private set

    /** Di quanto moltiplicare la grandezza degli schermi (1 = niente). [name] = indirizzo del messaggio, [v] = dove sta la corona, [ms] = quando è arrivato. */
    fun turn(name: String, v: Float, ms: Long): Float {
        if (!v.isFinite()) return 1f
        if (from == null) from = name
        if (name != from) return 1f
        val d = v - value
        value = v
        // prima lettura, o l'app sull'orologio è ripartita da un altro punto
        if (!d.isFinite() || abs(d) > JUMP) return 1f
        room = minOf(BURST, room + (ms - at).coerceAtLeast(0) / 1000f * SPEED)
        at = ms
        val step = (UNIT * d).coerceIn(-room, room)
        room -= abs(step)
        return exp(step)
    }

    private companion object {
        /** Cento unità di corona portano dagli schermi più piccoli ai più grandi. */
        const val UNIT = 0.022f
        const val JUMP = 10f
        const val BURST = 0.35f
        const val SPEED = 2.5f
    }
}
