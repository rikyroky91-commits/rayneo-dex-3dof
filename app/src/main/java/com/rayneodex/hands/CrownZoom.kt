package com.rayneodex.hands

import kotlin.math.abs
import kotlin.math.exp

/**
 * La corona dell'orologio ingrandisce e rimpicciolisce gli schermi (chiesto dall'utente, 2026-12-30). Quanto vale uno scatto dipende dall'app che lo manda, e nessuna
 * misura vera c'è ancora: quindi conta il verso, e la forza rispetto al giro più veloce visto finora. Il passo è limitato nel tempo, perché i messaggi arrivano dalla rete:
 * chi ne mandasse a raffica al massimo cambierebbe piano la grandezza degli schermi, niente altro. Solo conti.
 */
class CrownZoom {
    private var top = 0f
    private var at = 0L
    private var from: String? = null
    private var value = Float.NaN

    /** Di quanto moltiplicare la grandezza degli schermi (1 = niente). [name] = indirizzo del messaggio, [ms] = quando è arrivato. */
    fun turn(name: String, v: Float, ms: Long): Float {
        if (!v.isFinite()) return 1f
        // la stessa girata può arrivare sotto più nomi: ne vale uno solo, meglio quello con lo scatto già fatto
        if (from == null || (name != from && moves(name) && !moves(from!!))) { from = name; value = Float.NaN; top = 0f }
        if (name != from) return 1f
        val d = if (moves(name)) v else (v - value).also { value = v }
        if (!d.isFinite() || abs(d) < 1e-6f) return 1f
        top = maxOf(top * 0.995f, abs(d))
        val dt = if (at == 0L) FIRST else ((ms - at) / 1000f).coerceIn(0f, FIRST)
        at = ms
        return exp(SPEED * dt * (d / top).coerceIn(-1f, 1f))
    }

    /** Vero se il messaggio dice di quanto si è girata, falso se dice a che punto è. */
    private fun moves(name: String) = name.substringAfterLast('/').let { it == "delta" || it == "crown" || it == "velocity" || it == "speed" }

    private companion object {
        const val FIRST = 0.05f
        /** Girando forte la grandezza raddoppia in mezzo secondo. */
        const val SPEED = 1.4f
    }
}
