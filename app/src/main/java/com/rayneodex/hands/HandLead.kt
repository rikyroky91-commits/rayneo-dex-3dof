package com.rayneodex.hands

import kotlin.math.PI
import kotlin.math.hypot

/**
 * Liscia un movimento a due assi. Da fermo filtra molto, in fretta quasi niente, e mentre ci si muove aggiunge un anticipo: tra lo
 * scatto della camera e il disegno passano 60-70 ms, e il puntatore restava indietro (Quest fa lo stesso con le sue mani).
 * La velocità si misura sui due assi insieme e sotto [calm] gradi al secondo conta come mano ferma: è tremito.
 *
 * In simulazione, con la mano letta con 0,4-1,3 mm di errore, contro il filtro di prima (un OneEuro per asse): da fermo trema almeno un
 * terzo in meno, in movimento sbaglia un quarto in meno, e arrivando passa oltre meno di prima.
 */
class HandLead(private val slow: Float = 0.5f, private val quick: Float = 0.35f, private val lead: Float = 0.03f, private val calm: Float = 11f) {
    private var lastX = 0f
    private var lastY = 0f
    private var sx = 0f
    private var sy = 0f
    private var vx = 0f
    private var vy = 0f
    private var ready = false
    var x = 0f
        private set
    var y = 0f
        private set

    /** Quanto va veloce, in unità al secondo. */
    val speed get() = if (ready) hypot(vx, vy) else 0f

    fun reset() { ready = false }

    /** Misura nuova, in gradi, [dt] secondi dopo l'altra: il risultato sta in [x] e [y]. */
    fun add(nx: Float, ny: Float, dt: Float) {
        if (!ready || dt <= 0f) {
            if (!ready) { sx = nx; sy = ny; vx = 0f; vy = 0f; lastX = nx; lastY = ny; x = nx; y = ny }
            ready = true
            return
        }
        val a = alpha(SPEED_HZ, dt)
        vx += a * ((nx - lastX) / dt - vx)
        vy += a * ((ny - lastY) / dt - vy)
        lastX = nx; lastY = ny
        val over = (hypot(vx, vy) - calm).coerceAtLeast(0f)
        val k = alpha(slow + quick * over, dt)
        sx += k * (nx - sx)
        sy += k * (ny - sy)
        val ahead = lead * (over / 25f).coerceAtMost(1f)
        x = sx + vx * ahead
        y = sy + vy * ahead
    }

    private fun alpha(hz: Float, dt: Float) = 1f / (1f + 1f / (2f * PI.toFloat() * hz * dt))

    private companion object {
        const val SPEED_HZ = 4.5f
    }
}
