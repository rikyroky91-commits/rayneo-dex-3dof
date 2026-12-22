package com.rayneodex.hands

/**
 * Due mani che pizzicano nel Cinema tengono lo schermo per i lati: allontanandole cresce, avvicinandole si stringe.
 * [far0] = distanza fra le mani all'inizio, nella stessa unità di [at]; [deg0] = larghezza dello schermo in gradi.
 */
class Stretch(far0: Float, private val deg0: Float, private val min: Float, private val max: Float) {
    private val from = far0.coerceAtLeast(NEAR)
    private var smooth = from
    private var live = false

    /** Larghezza nuova. Finché le mani non si muovono davvero resta quella di prima. */
    fun at(far: Float): Float {
        // la mano misurata balla di qualche millimetro: lo schermo grande lo farebbe vedere
        smooth += (far.coerceAtLeast(NEAR) - smooth) * 0.35f
        val r = smooth / from
        if (!live && r in 1 / DEAD..DEAD) return deg0
        if (!live) live = true
        return (deg0 * if (r > 1) r / DEAD else r * DEAD).coerceIn(min, max)
    }

    private companion object {
        const val NEAR = 0.12f
        const val DEAD = 1.04f
    }
}
