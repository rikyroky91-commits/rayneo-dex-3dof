package com.rayneodex.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StereoTest {
    /** x sullo schermo (-1..1) di un punto a [z] metri davanti, per l'occhio [eye]. */
    private fun x(z: Float, eye: Int): Float {
        val proj = FloatArray(16).also { it[0] = 2.7f; it[5] = 4.8f; it[10] = -1f; it[11] = -1f }
        val view = FloatArray(16).also { for (i in 0..3) it[i * 5] = 1f }
        Stereo.shift(proj, view, eye)
        val vx = view[12]
        return (proj[0] * vx + proj[8] * -z) / z
    }

    @Test
    fun coincideAllaDistanzaDelleLenti() {
        assertEquals(0f, x(Stereo.OPTICS, 0), 1e-5f)
        assertEquals(0f, x(Stereo.OPTICS, 1), 1e-5f)
    }

    @Test
    fun piuVicinoGliOcchiConvergono() {
        // un punto vicino: l'occhio sinistro lo vede più a destra, il destro più a sinistra
        assertTrue(x(2f, 0) > 0.01f)
        assertTrue(x(2f, 1) < -0.01f)
        assertTrue(x(20f, 0) < 0f)
    }

    @Test
    fun metaGiuste() {
        val c = FloatArray(4)
        Stereo.crop(Stereo.HALF_SBS, 1, c); assertEquals(listOf(0.5f, 0f, 0.5f, 1f), c.toList())
        Stereo.crop(Stereo.TOP_BOTTOM, 0, c); assertEquals(listOf(0f, 0.5f, 1f, 0.5f), c.toList()) // sinistro = sopra
        assertTrue(Stereo.isSideBySide(3840, 1080))
        assertFalse(Stereo.isSideBySide(1920, 1080))
    }
}
