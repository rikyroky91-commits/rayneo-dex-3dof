package com.rayneodex.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GameStatsTest {
    @Test
    fun misuraFpsBuchiETastiPersi() {
        val stats = GameStats(windowNs = 5_000_000_000L, gapThresholdNs = 50_000_000L)
        val start = 10_000_000_000L
        // 60 fps regolari per 4 secondi (240 frame a 16.67 ms) + 2 buchi da 80 ms + chiusura a 5 s
        var t = start
        for (i in 0 until 240) {
            if (i > 0) t += 16_666_667L
            stats.onFrame(t)
        }
        assertNull(stats.poll(t, totalStrayKeys = 2))
        // Due buchi da 80 ms
        t += 80_000_000L
        stats.onFrame(t)
        t += 80_000_000L
        stats.onFrame(t)
        // Arriva a 5 s
        t = start + 5_000_000_000L
        val snap = stats.poll(t, totalStrayKeys = 3)
        assertNotNull(snap)
        assertEquals(242, snap!!.frames)
        assertEquals(2, snap.gaps)
        assertEquals(80, snap.maxGapMs)
        assertEquals(3, snap.strayKeys)
        assertEquals(242.0 / 5.0, snap.fps, 0.2)
    }
}
