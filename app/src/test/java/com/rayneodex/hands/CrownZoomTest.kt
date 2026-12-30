package com.rayneodex.hands

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CrownZoomTest {
    private val name = "/watch/crown/delta"
    private val c = CrownZoom()
    private var ms = 1000L
    private fun go(vararg v: Float): Float { var k = 1f; for (x in v) { k *= c.turn(name, x, ms); ms += 20 }; return k }

    /** Valori veri del 2026-12-30: tutti positivi, ma la corona torna indietro. */
    @Test
    fun indietroRimpicciolisce() {
        assertTrue(go(89f, 90.2f, 92f, 92.9f, 93.6f, 94.5f, 95.2f) > 1.1f)
        assertTrue(go(94f, 93f, 91f, 89f, 88f, 87f, 86f, 85f) < 0.85f)
    }

    @Test
    fun tornataDoveEraGliSchermiAnche() {
        var k = 1f
        for (i in 0..60) k *= go(30f + i)
        assertEquals(3.7f, k, 0.3f)
        for (i in 59 downTo 0) k *= go(30f + i)
        assertEquals(1f, k, 0.01f)
    }

    @Test
    fun fermaNonCambia() {
        assertEquals(1f, go(22.2514f, 22.251f, 22.2506f, 22.2502f, 22.2491f, 22.2445f), 0.001f)
    }

    /** L'orologio ricollegato riparte da un altro punto. */
    @Test
    fun ripartitaDaCapoNonSalta() {
        go(80f, 81f)
        assertEquals(1f, go(0f), 0f)
        assertTrue(go(1f) > 1.01f)
    }

    /** Arriva dalla rete: una raffica non deve far saltare gli schermi. */
    @Test
    fun unaRafficaNonFaSaltare() {
        var k = 1f
        for (i in 0 until 10_000) k *= c.turn(name, i * 9f, 1000L + i / 100)
        assertTrue("$k", k in 1f..2f)
        assertEquals(1f, c.turn(name, Float.NaN, 2000L), 0f)
        assertEquals(1f, c.turn("/watch/crown/value", 5f, 2000L), 0f)
    }
}
