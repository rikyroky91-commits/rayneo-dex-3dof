package com.rayneodex.desktop

import kotlin.math.hypot

/**
 * Quanto si sposta il puntatore per ogni passo di un mouse vero. Come «Aumenta precisione puntatore» di Windows: piano è preciso
 * (un passo, meno di un pixel), svelto attraversa lo schermo. La curva dipende dalla velocità della mano, non da quanti messaggi al
 * secondo manda il mouse, che cambiano da 125 a 1000.
 */
class MouseFeel {
    private var lastAt = 0L
    private var speed = 0f

    /** Pixel per passo a questa velocità, in passi al millisecondo. */
    fun gain(v: Float) = SLOW + (FAST - SLOW) * ((v - V0) / (V1 - V0)).coerceIn(0f, 1f)

    /** Moltiplicatore per questo movimento; [nowNs] = quando è arrivato. */
    fun step(dx: Float, dy: Float, nowNs: Long): Float {
        val ms = (nowNs - lastAt) / 1e6f
        lastAt = nowNs
        val d = hypot(dx, dy)
        // dopo una pausa non si sa in quanto tempo si è mosso: si parte da un messaggio ogni 8 ms
        speed = if (ms > 60f || ms <= 0f) d / 8f else {
            val a = (ms / SMOOTH_MS).coerceIn(0f, 1f)
            speed + a * (d / ms.coerceAtLeast(0.5f) - speed)
        }
        return gain(speed)
    }

    private companion object {
        const val SLOW = 0.75f
        const val FAST = 2.3f
        const val V0 = 0.4f
        const val V1 = 6f
        const val SMOOTH_MS = 16f
    }
}
