package com.rayneodex.hands

/**
 * Due mani che pizzicano nel Cinema tengono lo schermo per i lati: allontanandole cresce, avvicinandole si stringe.
 * [far0] = distanza fra le mani all'inizio, nella stessa unità di [at]; [deg0] = larghezza dello schermo in gradi.
 */
class Stretch(far0: Float, private val deg0: Float, private val min: Float, private val max: Float, private val dead: Float = DEAD) {
    private val from = far0.coerceAtLeast(NEAR)
    private var smooth = from
    /** Le mani si sono mosse davvero. */
    var live = false
        private set

    /** Larghezza nuova. Finché le mani non si muovono davvero resta quella di prima. */
    fun at(far: Float): Float {
        // la mano misurata balla di qualche millimetro: lo schermo grande lo farebbe vedere
        smooth += (far.coerceAtLeast(NEAR) - smooth) * 0.35f
        val r = smooth / from
        if (!live && r in 1 / dead..dead) return deg0
        if (!live) live = true
        return (deg0 * if (r > 1) r / dead else r * dead).coerceIn(min, max)
    }

    companion object {
        /** Coi pugni: tenerli fermi è un altro gesto, quindi ci vuole un movimento più deciso. */
        const val FISTS = 1.12f
        private const val NEAR = 0.12f
        private const val DEAD = 1.04f
    }
}
