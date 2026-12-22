package com.rayneodex.vr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RoomIntroTest {
    private val dt = 1 / 60f

    private fun RoomIntro.run(want: Boolean, progress: Float, target: Float, secs: Float, each: () -> Unit = {}) = repeat((secs * 60).toInt()) { step(want, progress, target, dt); each() }

    /** Senza salotto non cambia niente: lo schermo ha subito la misura scelta, anche mentre la si cambia coi gesti. */
    @Test
    fun soloSchermi() {
        val i = RoomIntro()
        i.step(false, 1f, 40f, dt)
        assertEquals(40f, i.deg, 0f)
        assertFalse(i.visible)
        i.step(false, 1f, 55f, dt)
        assertEquals(55f, i.deg, 0f)
        assertFalse(i.loading)
    }

    @Test
    fun entrata() {
        val i = RoomIntro()
        i.step(false, 1f, 40f, dt)
        // mentre si carica: nero, schermi fermi, la striscia sale
        i.run(true, 0.5f, 28f, 1f)
        assertEquals(1f, i.veil, 0f)
        assertEquals(40f, i.deg, 0.01f)
        assertEquals(0.5f, i.line, 0.01f)
        assertTrue(i.loading)
        // poi tutto si muove senza salti, e le lampade per ultime
        var deg = i.deg
        var veil = i.veil
        var early = false
        i.run(true, 1f, 28f, 3f) {
            assertTrue(abs(i.deg - deg) < 0.4f && i.deg <= deg + 0.001f)
            assertTrue(abs(i.veil - veil) < 0.05f)
            if (i.lamps > 0f && i.veil > 0.5f) early = true
            deg = i.deg; veil = i.veil
        }
        assertFalse(early)
        assertEquals(0f, i.veil, 0f)
        assertEquals(1f, i.lamps, 0f)
        assertEquals(28f, i.deg, 0f)
        assertFalse(i.loading)
        // dentro, ingrandire resta immediato
        i.step(true, 1f, 33f, dt)
        assertEquals(33f, i.deg, 0f)
    }

    @Test
    fun uscita() {
        val i = RoomIntro()
        i.run(true, 1f, 28f, 4f)
        i.step(false, 1f, 40f, dt)
        assertTrue(i.visible)
        i.run(false, 1f, 40f, 1.2f)
        assertFalse(i.visible)
        assertEquals(40f, i.deg, 0f)
    }

    /** Se la stanza non arriva mai, gli schermi prendono lo stesso la loro misura. */
    @Test
    fun maiPronta() {
        val i = RoomIntro()
        i.step(false, 1f, 40f, dt)
        i.run(true, 0.1f, 28f, 11f)
        assertEquals(28f, i.deg, 0f)
        assertEquals(1f, i.veil, 0f)
    }
}
