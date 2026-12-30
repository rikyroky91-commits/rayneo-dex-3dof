package com.rayneodex.hands

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FistScrollTest {
    private val f = FistScroll()
    private var ms = 1000L
    private var x = 0.0
    private var y = 0.0

    /** Per [secs] secondi, 30 immagini al secondo, fino a [toX],[toY] centimetri. Ritorna gli scatti fatti. */
    private fun go(secs: Double, toX: Double, toY: Double, curl: Float = 0.9f, free: Boolean = true): Float {
        val n = (secs * 30).toInt()
        val x0 = x; val y0 = y
        var sum = 0f
        for (i in 1..n) {
            val nx = x0 + (toX - x0) * i / n; val ny = y0 + (toY - y0) * i / n
            sum += f.step(curl, ((nx - x) / 100).toFloat(), ((ny - y) / 100).toFloat(), ms * 1_000_000, free) * 0.033f
            x = nx; y = ny; ms += 33
        }
        return sum
    }

    /** Altezze vere, in centimetri ogni decimo di secondo, dei pugni che il 2026-12-30 hanno aperto il menu. */
    @Test
    fun ilPugnoDelMenuNonScorre() {
        val real = listOf(
            listOf(0.0, 0.1, 0.0, 0.1, 0.1, 0.1, 0.1, 0.2, 0.6, 1.0, 1.1),
            listOf(0.0, 0.2, 0.1, 0.1, 0.1, 0.2, 0.2, 0.2, 0.2, 0.2, 0.2, 0.2, 0.2, 0.2),
            listOf(0.0, 0.3, 0.4, 0.2, 0.0, 0.0, 0.0, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8),
        )
        for (r in real) {
            f.reset(); y = 0.0
            for (v in r) assertEquals(0f, go(0.1, 0.0, v), 0f)
            assertFalse(f.on)
        }
    }

    @Test
    fun suEGiu() {
        go(0.4, 0.0, 0.0)
        val up = go(0.3, 0.0, 4.0)
        assertTrue("$up", up in 4f..12f)
        assertTrue(f.on)
        // tenuto lontano continua
        val held = go(1.0, 0.0, 4.0)
        assertTrue("$held", held in 2f..10f)
        // tornando non scorre al contrario
        assertTrue(go(0.3, 0.0, 0.0) >= 0f)
        val down = go(0.3, 0.0, -4.0)
        assertTrue("$down", down in -14f..-5f)
    }

    /** Ripetendo il gesto senza riaprire la mano si va avanti ogni volta. */
    @Test
    fun ripetereAvanza() {
        go(0.4, 0.0, 0.0)
        repeat(3) {
            assertTrue(go(0.25, 0.0, 2.8) > 2f)
            go(0.25, 0.0, 0.0)
        }
    }

    @Test
    fun diLatoNonScorre() {
        go(0.4, 0.0, 0.0)
        assertEquals(0f, go(0.6, 9.0, 2.5), 0f)
        assertFalse(f.on)
    }

    @Test
    fun chiudendolaNonParteERiaprendolaSiFerma() {
        assertEquals(0f, go(0.2, 0.0, 2.0), 0f)
        assertEquals(0f, go(0.4, 0.0, 2.0), 0f)
        go(0.3, 0.0, 5.0)
        assertTrue(f.on)
        // le nocche si spostano mentre si apre
        assertEquals(0f, go(0.3, 0.0, 9.0, curl = 1.6f), 0f)
        assertFalse(f.on)
        // una mano aperta che si muove non scorre
        assertEquals(0f, go(0.5, 0.0, 0.0, curl = 1.6f), 0f)
    }

    @Test
    fun impegnataAltroveNonScorre() {
        go(0.4, 0.0, 0.0)
        assertEquals(0f, go(0.4, 0.0, 5.0, free = false), 0f)
        assertFalse(f.on)
    }

    @Test
    fun suESempreSu() {
        val out = FloatArray(2)
        // telefono dritto davanti: il suo lato lungo è la verticale
        val upright = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f)
        FistScroll.shift(upright, floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 0.1f, 1f), 0.4f, out)
        assertArrayEquals(floatArrayOf(0f, 0.04f), out, 1e-6f)
        // coricato di lato
        val side = floatArrayOf(0f, -1f, 0f, 0f, 0f, -1f, 1f, 0f, 0f)
        FistScroll.shift(side, floatArrayOf(0f, 0f, 1f), floatArrayOf(0.1f, 0f, 1f), 0.4f, out)
        assertArrayEquals(floatArrayOf(0f, 0.04f), out, 1e-6f)
    }
}
