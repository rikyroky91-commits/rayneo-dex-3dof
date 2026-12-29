package com.rayneodex.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RateWatchTest {
    private val step = RateWatch.EVERY

    @Test
    fun segueGliOcchialiTraSdrEHdr() {
        var screen = 120f
        val w = RateWatch { screen }
        assertEquals(8_333_333L, w.periodNs)
        assertFalse(w.changed(step))
        screen = 60f
        assertFalse(w.changed(2 * step)) // la prima lettura diversa non basta
        assertTrue(w.changed(3 * step))
        assertEquals(16_666_666L, w.periodNs)
        assertFalse(w.changed(4 * step))
        screen = 120f
        assertFalse(w.changed(5 * step))
        assertTrue(w.changed(6 * step))
    }

    @Test
    fun ignoraIValoriDiPassaggioEQuelliAssurdi() {
        var screen = 60f
        val w = RateWatch { screen }
        var t = step
        for (r in listOf(120f, 60f, 90f, 120f, 60f, 0f, 0f, Float.NaN, Float.NaN, 59.94f, 59.94f)) {
            screen = r
            assertFalse("$r", w.changed(t))
            t += step
        }
        assertEquals(60f, w.hz, 0f)
        assertEquals(60f, RateWatch { 0f }.hz, 0f)
    }

    @Test
    fun nonRileggeAOgniFotogramma() {
        var reads = 0
        val w = RateWatch { reads++; 60f }
        for (i in 1..120) w.changed(i * 16_666_667L)
        assertTrue("$reads letture in 2 secondi", reads in 5..10)
    }
}
