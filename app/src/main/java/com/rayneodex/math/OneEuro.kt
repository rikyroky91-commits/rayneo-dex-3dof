package com.rayneodex.math

import kotlin.math.PI
import kotlin.math.abs

/**
 * Filtro "One Euro" (Casiez et al.): poco ritardo quando il segnale cambia in fretta,
 * molto filtrato quando è lento. Qui filtra velocità angolari in gradi/s.
 */
class OneEuro(
    private val minCutoff: Float,
    private val beta: Float,
    private val dCutoff: Float = 1f,
) {
    private var x = 0f
    private var dx = 0f
    private var ready = false

    private fun alpha(cutoff: Float, dt: Float): Float {
        val tau = 1f / (2f * PI.toFloat() * cutoff)
        return 1f / (1f + tau / dt)
    }

    fun reset() {
        ready = false
    }

    fun filter(value: Float, dt: Float): Float {
        if (!ready || dt <= 0f) {
            x = value
            dx = 0f
            ready = true
            return value
        }
        val d = (value - x) / dt
        dx += alpha(dCutoff, dt) * (d - dx)
        val cutoff = minCutoff + beta * abs(dx)
        x += alpha(cutoff, dt) * (value - x)
        return x
    }
}
