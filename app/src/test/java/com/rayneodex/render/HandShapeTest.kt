package com.rayneodex.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HandShapeTest {
    @Test
    fun leDitaFinisconoSullePunteEConLaMedesimaFormaASpecchio() {
        val h = FloatArray(42)
        fun put(i: Int, x: Float, y: Float) { h[i * 2] = x; h[i * 2 + 1] = y }
        put(0, 0f, -.09f)
        for (f in 0 until 5) for (j in 1..4) put(f * 4 + j, .04f - f * .02f, if (f == 0) -.08f + j * .02f else (j - 1) * .025f)
        val a = HandShape().apply { set(h) }
        for (f in 0 until 5) {
            assertEquals(h[(f * 4 + 4) * 2], a.fingers[(f * 8 + 7) * 3], 1e-5f)
            assertEquals(h[(f * 4 + 4) * 2 + 1], a.fingers[(f * 8 + 7) * 3 + 1], 1e-5f)
            assertTrue("si assottiglia", a.fingers[(f * 8 + 7) * 3 + 2] < a.fingers[f * 8 * 3 + 2])
        }
        val m = HandShape().apply { set(FloatArray(42) { if (it % 2 == 0) -h[it] else h[it] }) }
        for (i in 0 until 8) {
            assertEquals(-a.palm[i * 2], m.palm[i * 2], 1e-5f)
            assertEquals(a.palm[i * 2 + 1], m.palm[i * 2 + 1], 1e-5f)
        }
        // mano di taglio, tutti i punti insieme: niente numeri impossibili
        assertTrue(HandShape().apply { set(FloatArray(42)) }.run { fingers + palm + axis }.all { it.isFinite() })
    }
}
