package com.rayneodex.hands

import org.junit.Assert.assertEquals
import org.junit.Test

class GhostHandsTest {
    private val ms = 1_000_000L

    /** Mano stilizzata: polso in [x],[y], [s] pixel dal polso alla nocca del medio, dita verso destra e in su. */
    private fun hand(x: Float, y: Float, s: Float) = FloatArray(42) {
        val k = it / 2
        val along = if (k == 0) 0f else 0.5f + 0.5f * ((k - 1) % 4)
        val side = if (k == 0) 0f else ((k - 1) / 4 - 2) * 0.25f
        if (it % 2 == 0) x + s * (along + side * 0.5f) else y - s * (along * 0.8f - side)
    }

    @Test
    fun leDitaScambiatePerUnAltraManoSiScartano() {
        val g = GhostHands()
        val big = hand(-280f, 50f, 100f)
        val small = hand(-230f, -40f, 40f)
        assertEquals(listOf(true, false), g.real(listOf(big, small), 1000 * ms))
        assertEquals("anche se arriva prima", listOf(false, true), g.real(listOf(small, big), 1020 * ms))
        assertEquals("e anche da sola, subito dopo quella vera", listOf(false), g.real(listOf(small), 1060 * ms))
        assertEquals("ma se quella vera non torna, vale", listOf(true), g.real(listOf(small), 1500 * ms))
    }

    @Test
    fun laSecondaManoVeraResta() {
        val g = GhostHands()
        val left = hand(-200f, 50f, 100f)
        assertEquals("vicina e grande quasi uguale", listOf(true, true), g.real(listOf(left, hand(-150f, 60f, 75f)), 1000 * ms))
        assertEquals("piccola ma altrove", listOf(true, true), g.real(listOf(left, hand(120f, 60f, 45f)), 1040 * ms))
        assertEquals(emptyList<Boolean>(), g.real(emptyList(), 1080 * ms))
    }
}
