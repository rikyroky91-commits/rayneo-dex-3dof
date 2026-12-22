package com.rayneodex.vr

import kotlin.math.exp
import kotlin.math.ln

/**
 * Entrata e uscita dal salotto, per non passare di colpo dal nero alla stanza. Mentre i file si caricano gli schermi restano dove
 * sono e sotto si riempie una striscia di luce ([loaded]); poi la stanza affiora alla luce dello schermo, che intanto prende la
 * misura giusta per il salotto, e per ultime si accendono le lampade. Uscendo, al contrario e più in fretta. Solo conti.
 */
class RoomIntro {
    /** Nero sopra alla stanza: 1 = non si vede. */
    var veil = 1f
        private set
    /** Quota delle lampade, da moltiplicare per la luce scelta. */
    var lamps = 0f
        private set
    /** Larghezza degli schermi da disegnare, in gradi. */
    var deg = 0f
        private set
    /** Quanto è pronta la stanza, 0-1. */
    var loaded = 0f
        private set
    /** La striscia, che scorre verso [loaded] invece di saltarci. */
    var line = 0f
        private set
    /** Si sta entrando: uscendo la striscia non serve. */
    val loading get() = room && veil > 0f
    private var room = false
    private var from = 0f
    private var t = 1f
    private var waited = 0f

    /** Falso appena non c'è più niente della stanza da disegnare. */
    val visible get() = room || veil < 1f

    /**
     * Un fotogramma: [want] = si vuole la stanza, [progress] = quanto è caricata, [target] = larghezza scelta per la modalità in
     * uso, [dt] in secondi. Fuori dai passaggi [deg] è sempre [target]: ingrandire coi gesti resta immediato.
     */
    fun step(want: Boolean, progress: Float, target: Float, dt: Float) {
        if (deg == 0f) { deg = target; from = target }
        if (want != room) { room = want; from = deg; t = 0f; waited = 0f; if (want) line = 0f }
        loaded = progress
        line += (progress - line) * (1 - exp(-dt / 0.15f))
        // se la stanza non arriva lo schermo prende lo stesso la sua misura
        if (want && progress < 1f) waited += dt
        val go = !want || progress >= 1f || waited > 8f
        if (go) t = (t + dt / if (want) IN else OUT).coerceAtMost(1f)
        val e = t * t * (3 - 2 * t)
        deg = if (t >= 1f) target else exp(ln(from) + (ln(target) - ln(from)) * e)
        if (want) {
            if (progress >= 1f) {
                veil = (veil - dt / 1.1f).coerceAtLeast(0f)
                // le lampade partono quando la stanza si intravede già
                if (veil < 0.45f) lamps = (lamps + dt / 1.3f).coerceAtMost(1f)
            }
        } else {
            lamps = (lamps - dt / 0.35f).coerceAtLeast(0f)
            if (lamps < 0.5f) veil = (veil + dt / 0.45f).coerceAtMost(1f)
        }
    }

    companion object {
        private const val IN = 1.6f
        private const val OUT = 0.6f
    }
}
