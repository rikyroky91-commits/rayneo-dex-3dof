package com.rayneodex.pose

import kotlin.math.abs

/**
 * Testa ferma, immagine ferma (chiesto dall'utente il 2026-12-22). L'imbardata non ha un riferimento, e quel che resta
 * dell'errore del giroscopio la fa scivolare. Quando la testa è quieta l'imbardata torna piano dov'era ([TAU_S]): il
 * respiro e i piccoli dondolii, che vanno e vengono, restano giusti; lo scivolamento, che va da una parte sola, si ferma entro
 * mezzo grado. Se ci si gira davvero, anche piano, si lascia subito. Sulle registrazioni vere con 0,5 °/s di errore: da
 * 17 a 4 °/min, assestamento compreso; senza errore sposta al massimo 2 °/min. Solo conti, niente Android; angoli in gradi.
 */
class StillHold {
    private var speed = MAG * 2
    private var mean = 0f
    private var calm = 0f
    private var off = 0f
    /** Testa ferma: l'immagine è trattenuta. */
    @Volatile var on = false
        private set

    fun reset() {
        speed = MAG * 2; mean = 0f; calm = 0f; off = 0f; on = false
    }

    /** [yaw] = °/s attorno alla verticale, [mag] = velocità totale, °/s. Ritorna quanti gradi aggiungere all'imbardata. */
    fun add(yaw: Float, mag: Float, dt: Float): Float {
        speed += (mag - speed) * (dt / 0.4f).coerceAtMost(1f)
        mean += (yaw - mean) * (dt / 2f).coerceAtMost(1f) // con 1 s bastava il respiro a sbloccare tutto
        val quiet = speed < MAG && abs(mean) < MEAN && mag < 5f
        calm = if (quiet) calm + dt else 0f
        if (!on) {
            if (calm > 0.7f) { on = true; off = 0f }
            return 0f
        }
        if (!quiet) { on = false; return 0f }
        off += yaw * dt
        val back = -off * dt / TAU_S
        off += back
        if (abs(off) > LIMIT) { on = false; calm = 0f }
        return back
    }

    private companion object {
        const val TAU_S = 1.5f
        const val MAG = 2.2f
        const val MEAN = 0.7f
        const val LIMIT = 1.1f
    }
}
