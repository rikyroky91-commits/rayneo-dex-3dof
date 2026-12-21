package com.rayneodex.render

import kotlin.math.abs
import kotlin.math.floor

/**
 * Disegno ritardato: invece di preparare il fotogramma appena finito quello prima (e tenerlo in coda), si aspetta fino a
 * poco prima che il compositore lo ritiri, così la posa della testa è più fresca e l'anticipo da indovinare più corto.
 * Il ritmo vero degli occhiali si ricava dagli istanti in cui i fotogrammi passati sono stati ritirati e mostrati
 * ([shown]); quello del telefono non serve, perché i due schermi non vanno insieme.
 *
 * Solo conti, niente Android: tempi in ns su System.nanoTime.
 */
class LateDraw(private val periodNs: Long) {
    class Plan(val wakeNs: Long, val presentNs: Long)

    /** Tempo lasciato per disegnare. Cresce se i fotogrammi arrivano tardi, cala piano se va tutto bene. */
    var budgetNs = periodNs / 2
        private set
    /** Vero se si è rinunciato: troppi ritardi anche col margine massimo. */
    var givenUp = false
        private set
    /** Dal ritiro del fotogramma a quando si vede. */
    var leadNs = 0L
        private set
    var misses = 0
        private set

    private var lastPresent = 0L
    private var seen = 0
    private var planned = 0L
    private var skip = 0
    /** I ritardi dei fotogrammi decisi prima di un salto hanno la stessa causa: non contano di nuovo. */
    private var ignoreUntil = 0L
    private var judged = 0
    private var late = 0
    private var badWindows = 0

    val ready get() = !givenUp && seen >= WARM_UP

    /**
     * Un fotogramma passato: ritirato a [latch], visto a [present]; [plan] = quando doveva vedersi (0 = non programmato).
     */
    fun shown(latch: Long, present: Long, plan: Long) {
        val lead = present - latch
        if (lead <= 0 || lead > 6 * periodNs) return
        leadNs = if (seen == 0) lead else leadNs + (lead - leadNs) / 8
        if (present > lastPresent) lastPresent = present
        if (seen < WARM_UP) seen++
        if (plan == 0L || plan <= ignoreUntil) return
        judged++
        if (present - plan > periodNs / 2) {
            misses++
            late++
            budgetNs = minOf(budgetNs + STEP_UP, maxBudget())
            // il fotogramma tardo ha allungato la coda: saltandone uno si torna in pari
            skip = 1
            ignoreUntil = planned
        }
        if (judged < WINDOW) return
        if (late <= 1) budgetNs = maxOf(budgetNs - STEP_DOWN, MIN_BUDGET)
        badWindows = if (late > WINDOW / 6 && budgetNs >= maxBudget()) badWindows + 1 else 0
        if (badWindows >= 3) givenUp = true
        judged = 0
        late = 0
    }

    private fun maxBudget() = periodNs * 85 / 100

    /** Quando svegliarsi e quando si vedrà il prossimo fotogramma; null = disegnare subito, come prima. */
    fun plan(now: Long): Plan? {
        if (!ready || now - lastPresent > 30 * periodNs) return null
        // primo passaggio con ancora il tempo di disegnare
        var present = lastPresent + (floor((now + budgetNs + leadNs - lastPresent).toDouble() / periodNs).toLong() + 1) * periodNs
        // appena in ritardo di un soffio: si prende comunque quel passaggio
        if (present - periodNs - leadNs - budgetNs > now - SLACK) present -= periodNs
        while (planned != 0L && present < planned + periodNs / 2) present += periodNs
        if (skip > 0 && planned != 0L) {
            present += periodNs * skip
            skip = 0
        }
        planned = present
        return Plan(present - leadNs - budgetNs, present)
    }

    companion object {
        private const val WARM_UP = 12
        private const val WINDOW = 120
        private const val STEP_UP = 750_000L
        private const val STEP_DOWN = 250_000L
        private const val MIN_BUDGET = 3_000_000L
        private const val SLACK = 400_000L
    }
}
