package com.rayneodex.pose

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Deriva attorno alla verticale. Con gli occhiali addosso l'errore del giroscopio a volte salta di circa 1 °/s e dopo un po' torna com'era: nel Cinema
 * la visuale è scivolata di 25 gradi in mezzo minuto (2026-12-29). La gravità quell'asse non lo vede, [StillHold] sopra 0,7 °/s lascia andare e
 * [WornBias] vuole una seconda prova dopo 6 s senza smentite.
 *
 * Il segno è la regolarità: una testa che si gira accelera, rallenta e si inclina un po'; l'errore gira sempre uguale mentre il resto è fermo. Nei
 * diari veri 2 s così regolari capitano solo durante la deriva (5 finestre su circa 800 altrove). Se ci si sbaglia, l'errore introdotto è a sua volta regolare e
 * si corregge allo stesso modo appena la testa si ferma.
 *
 * Solo conti. Velocità in °/s.
 */
class YawDrift {
    private val yaw = FloatArray(BLOCKS)
    /** Il resto della rotazione, blocco per blocco: se anche quello è costante l'errore non è solo sulla verticale, e tocca a [WornBias] e [BiasCheck]. */
    private val flats = Array(BLOCKS) { FloatArray(3) }
    private val turn = FloatArray(3)
    private var n = 0
    private var sumYaw = 0f
    private var sumFlat = 0f
    private var time = 0f
    private var agree = 0
    private var last = 0f

    fun reset() { n = 0; agree = 0; sumYaw = 0f; sumFlat = 0f; time = 0f; turn.fill(0f) }

    /** [around] = attorno alla verticale, [flatX],[flatY],[flatZ] = tutto il resto, che dev'essere quasi fermo. Ritorna l'errore trovato, 0 = niente. */
    fun add(around: Float, flatX: Float, flatY: Float, flatZ: Float, dt: Float): Float {
        sumYaw += around * dt
        sumFlat += sqrt(flatX * flatX + flatY * flatY + flatZ * flatZ) * dt
        turn[0] += flatX * dt; turn[1] += flatY * dt; turn[2] += flatZ * dt
        time += dt
        if (time < BLOCK_S) return 0f
        val v = sumYaw / time
        val flat = sumFlat / time
        val rest = FloatArray(3) { turn[it] / time }
        sumYaw = 0f; sumFlat = 0f; time = 0f; turn.fill(0f)
        if (abs(v) > MAX || flat > FLAT) { n = 0; agree = 0; return 0f }
        if (n == BLOCKS) { yaw.copyInto(yaw, 0, 1, BLOCKS); for (k in 1 until BLOCKS) flats[k - 1] = flats[k] } else n++
        yaw[n - 1] = v
        flats[n - 1] = rest
        if (n < BLOCKS) return 0f
        val mean = yaw.average().toFloat()
        val sd = sqrt(yaw.sumOf { ((it - mean) * (it - mean)).toDouble() } / BLOCKS).toFloat()
        val aside = sqrt((0..2).sumOf { a -> flats.sumOf { it[a].toDouble() }.let { it * it } }).toFloat() / BLOCKS
        if (sd > REGULAR || aside > ASIDE || abs(mean) < MIN || (agree > 0 && abs(mean - last) > 0.4f)) { agree = 0; return 0f }
        last = mean
        if (++agree < PROOFS) return 0f
        reset()
        return mean
    }

    companion object {
        private const val BLOCK_S = 0.25f
        private const val BLOCKS = 8
        private const val PROOFS = 3
        // era 0,5: a 0,64 ha corretto un errore che non c'era (2026-12-30), e sotto 0,7 a testa ferma ci pensa già [StillHold]
        private const val MIN = 0.7f
        private const val MAX = 5f
        private const val FLAT = 2.5f
        private const val ASIDE = 0.6f
        private const val REGULAR = 0.55f
        /** Da quanto si vedeva quando si corregge: quel pezzo si restituisce. */
        const val SEEN_S = BLOCK_S * (BLOCKS + PROOFS - 1)
    }
}
