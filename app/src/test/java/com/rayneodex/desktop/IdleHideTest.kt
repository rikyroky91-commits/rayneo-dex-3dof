package com.rayneodex.desktop

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IdleHideTest {
    @Test
    fun sparisceDaFermoERitornaMuovendolo() {
        val h = IdleHide(2500, 4f)
        h.moved(100f, 100f, 10_000)
        assertFalse(h.hidden(12_000))
        assertTrue(h.hidden(12_600))
        h.moved(110f, 100f, 13_000)
        assertFalse(h.hidden(13_100))
    }

    @Test
    fun ilTremolioNonLoTieneAcceso() {
        val h = IdleHide(2500, 4f)
        h.moved(100f, 100f, 10_000)
        for (i in 1..40) h.moved(100f + i % 3, 100f, 10_000L + i * 100)
        assertTrue(h.hidden(14_000))
    }

    @Test
    fun ilMovimentoLentoEIClicContano() {
        val h = IdleHide(2500, 4f)
        for (i in 0..40) h.moved(100f + i, 100f, 10_000L + i * 100)
        assertFalse(h.hidden(14_100))
        h.used(20_000)
        assertFalse(h.hidden(22_000))
    }
}
