package com.rayneodex.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CrossfadeTest {
    /** Dal salotto ai soli schermi la stessa testa vale numeri diversi: si passa dagli uni agli altri senza salti. */
    @Test
    fun cambiandoModoNonSalta() {
        val c = Crossfade()
        val v = FloatArray(3)
        var last = 0.06f
        for (i in 0 until 120) {
            v[0] = if (i < 40) 0.06f else 0.24f; v[1] = 0f; v[2] = 0f
            c.step(if (i < 40) 2 else 0, 1_000_000_000L + i * 16_666_667L, v)
            assertTrue("$i: $last -> ${v[0]}", abs(v[0] - last) < 0.012f)
            last = v[0]
        }
        assertEquals(0.24f, last, 1e-6f)
    }

    @Test
    fun senzaCambiNonTocca() {
        val c = Crossfade()
        for (i in 0 until 50) {
            val v = floatArrayOf(i * 0.01f, -i * 0.02f, 0f)
            c.step(4, 1_000_000_000L + i * 16_666_667L, v)
            assertEquals(i * 0.01f, v[0], 0f)
        }
    }
}
