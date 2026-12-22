package com.rayneodex.hands

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HoloKeysTest {
    @Test
    fun ogniTastoSiPremeEStaDentro() {
        for (layer in 0..2) for (shift in listOf(true, false)) {
            val keys = HoloKeys.layout(layer, shift)
            for ((i, k) in keys.withIndex()) {
                assertTrue(k.l >= 0 && k.r <= HoloKeys.W && k.t >= 0 && k.b <= HoloKeys.H)
                assertTrue("${k.key.label} troppo stretto", k.r - k.l > 70) // circa 2 gradi
                assertEquals(i, HoloKeys.at(keys, (k.l + k.r) / 2, (k.t + k.b) / 2))
            }
            assertTrue(keys.any { it.key.kind == HoloKeys.Kind.HIDE })
        }
        assertEquals(-1, HoloKeys.at(HoloKeys.layout(0, false), 2f, 2f))
    }

    @Test
    fun maiuscole() {
        assertTrue(HoloKeys.layout(0, true).any { it.key.label == "Q" })
        assertTrue(HoloKeys.layout(2, true).any { it.key.label == "È" })
    }
}
