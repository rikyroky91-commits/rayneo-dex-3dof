package com.rayneodex.hands

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StretchTest {
    private fun run(s: Stretch, from: Float, to: Float): Float {
        var v = 0f
        for (i in 0..40) v = s.at(from + (to - from) * (i / 20f).coerceAtMost(1f))
        return v
    }

    @Test
    fun allargandoCresceEStringendoCala() {
        assertTrue(run(Stretch(0.4f, 33f, 12f, 100f), 0.4f, 0.8f) in 58f..66f)
        assertTrue(run(Stretch(0.8f, 60f, 12f, 100f), 0.8f, 0.4f) in 29f..33f)
    }

    @Test
    fun leManiFermeNonLoCambiano() {
        val s = Stretch(0.5f, 33f, 12f, 100f)
        for (i in 0..200) assertEquals(33f, s.at(0.5f + if (i % 2 == 0) 0.015f else -0.015f), 0f)
    }

    @Test
    fun nonSaltaQuandoComincia() {
        val s = Stretch(0.5f, 33f, 12f, 100f)
        var last = 33f
        for (i in 0..100) { val v = s.at(0.5f + i * 0.003f); assertTrue("$last -> $v", v - last in 0f..0.6f); last = v }
    }

    /** Coi pugni fermi si riallinea la mira: gli schermi non devono muoversi per il tremito. */
    @Test
    fun coiPugniCiVuoleUnMovimentoDeciso() {
        val s = Stretch(0.5f, 40f, 12f, 100f, Stretch.FISTS)
        for (i in 0..200) assertEquals(40f, s.at(0.5f + if (i % 2 == 0) 0.05f else -0.05f), 0f)
        assertTrue(!s.live)
        assertTrue(run(s, 0.5f, 0.9f) in 60f..68f)
        assertTrue(s.live)
    }

    @Test
    fun restaNeiLimiti() {
        assertEquals(100f, run(Stretch(0.2f, 60f, 12f, 100f), 0.2f, 1.2f), 0f)
        assertEquals(12f, run(Stretch(1.2f, 20f, 12f, 100f), 1.2f, 0.05f), 0f)
    }
}
