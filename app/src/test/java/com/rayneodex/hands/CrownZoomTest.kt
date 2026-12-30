package com.rayneodex.hands

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CrownZoomTest {
    private fun spin(name: String, secs: Double, step: (Int) -> Float): Float {
        val c = CrownZoom()
        var k = 1f
        for (i in 0 until (secs * 50).toInt()) k *= c.turn(name, step(i), 1000L + i * 20)
        return k
    }

    /** Non si sa quanto vale uno scatto: con numeri piccoli o grandi il risultato è lo stesso. */
    @Test
    fun laScalaNonConta() {
        for (d in listOf(0.002f, 0.1f, 5f)) {
            assertEquals("scatti da $d", 2f, spin("/watch/crown/delta", 0.5) { d }, 0.15f)
            assertEquals(0.5f, spin("/watch/crown/delta", 0.5) { -d }, 0.05f)
        }
        assertEquals("posizione", 2f, spin("/watch/crown/value", 0.5) { 3f + it * 0.01f }, 0.15f)
    }

    @Test
    fun pianoCambiaPoco() {
        val k = spin("/watch/crown/delta", 1.0) { if (it == 0) 1f else 0.1f }
        assertTrue("$k", k in 1.1f..1.4f)
    }

    /** Arriva dalla rete: una raffica non deve far saltare gli schermi. */
    @Test
    fun unaRafficaNonFaSaltare() {
        val c = CrownZoom()
        var k = 1f
        for (i in 0 until 10_000) k *= c.turn("/watch/crown/delta", 1e30f, 1000L + i / 100)
        assertTrue("$k", k in 1f..1.3f)
        assertEquals(1f, c.turn("/watch/crown/delta", Float.NaN, 2000L), 0f)
    }

    @Test
    fun laStessaGirataSottoDueNomiValeUnaVolta() {
        val c = CrownZoom()
        var k = 1f
        for (i in 0 until 25) { k *= c.turn("/watch/crown/delta", 0.1f, 1000L + i * 20); k *= c.turn("/watch/crown/value", i * 0.1f, 1000L + i * 20) }
        assertEquals(2f, k, 0.15f)
    }
}
