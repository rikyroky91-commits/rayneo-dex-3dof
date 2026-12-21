package com.rayneodex.desktop

import kotlin.math.hypot

/**
 * Il puntatore sparisce dopo [afterMs] senza usarlo. Un tremolio sotto [wake] pixel (il telefono in mano) non lo
 * fa ricomparire; un movimento lento ma continuo sì, perché si misura da dov'era l'ultima volta.
 */
class IdleHide(private val afterMs: Long = 2500, private val wake: Float = 4f) {
    @Volatile private var usedAt = 0L
    private var refX = 0f
    private var refY = 0f

    fun moved(x: Float, y: Float, now: Long) {
        if (hypot(x - refX, y - refY) < wake) return
        refX = x
        refY = y
        usedAt = now
    }

    /** Clic, rotella, trascinamento. */
    fun used(now: Long) {
        usedAt = now
    }

    fun hidden(now: Long) = now - usedAt > afterMs
}
