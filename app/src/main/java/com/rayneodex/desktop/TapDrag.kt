package com.rayneodex.desktop

/**
 * «Doppio tocco e tieni» senza doppio clic. Prima il primo tocco faceva un clic intero e il secondo premeva di nuovo: per i siti
 * era un doppio clic (selezionava parole invece di trascinare) e il clic apriva la scheda o il link che si voleva spostare.
 * Ora, come nei portatili, il tasto del primo tocco resta giù per [HOLD_MS]: se il dito torna, si trascina con quella stessa
 * pressione; se non torna si rilascia ed è un clic; se torna e si alza subito è un doppio clic.
 */
class TapDrag(private val press: () -> Unit, private val release: () -> Unit, private val click: () -> Unit) {
    /** Tasto tenuto giù da qui. */
    var held = false
        private set
    /** Il dito è tornato: si sta trascinando, o è il secondo tocco di un doppio clic. */
    var again = false
        private set

    fun tap() {
        finish()
        held = true
        press()
    }

    /** Passati [HOLD_MS] dal tocco. */
    fun timeout() {
        if (!again) finish()
    }

    /** Dito appoggiato; [near] = vicino al tocco di prima. Vero = continua la pressione già iniziata. */
    fun down(near: Boolean): Boolean {
        if (!held) return false
        if (!near) {
            finish()
            return false
        }
        again = true
        return true
    }

    /** Dito alzato; [quick] = subito e senza muoversi. Falso = non era cosa di questa classe. */
    fun up(quick: Boolean): Boolean {
        if (!again) return false
        finish()
        if (quick) click()
        return true
    }

    /** Un altro gesto, o la superficie si chiude: il tasto non deve restare giù. */
    fun finish() {
        again = false
        if (!held) return
        held = false
        release()
    }

    companion object {
        /** Quanto dura la pressione di un tocco: abbastanza per tornare giù col dito, troppo poco per una pressione lunga. */
        const val HOLD_MS = 200L
    }
}
