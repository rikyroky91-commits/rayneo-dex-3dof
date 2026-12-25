package com.rayneodex.desktop

import com.rayneodex.desktop.SnapKeys.At
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapKeysTest {
    @Test fun halvesThenQuartersThenMinimize() {
        assertEquals(SnapKeys.Snap(At.LEFT), SnapKeys.next(At.FREE, 0))
        assertEquals(SnapKeys.Snap(At.TOP_LEFT), SnapKeys.next(At.LEFT, 2))
        assertEquals(SnapKeys.Snap(At.LEFT), SnapKeys.next(At.TOP_LEFT, 3))
        assertEquals(SnapKeys.Snap(At.BOTTOM_LEFT), SnapKeys.next(At.LEFT, 3))
        assertEquals(SnapKeys.Minimize, SnapKeys.next(At.BOTTOM_LEFT, 3))
    }

    @Test fun upMaximizesAndDownRestores() {
        assertEquals(SnapKeys.Snap(At.MAX), SnapKeys.next(At.FREE, 2))
        assertEquals(SnapKeys.Stay, SnapKeys.next(At.MAX, 2))
        assertEquals(SnapKeys.Restore, SnapKeys.next(At.MAX, 3))
        assertEquals(SnapKeys.Minimize, SnapKeys.next(At.FREE, 3))
    }

    @Test fun beyondTheEdgeGoesToTheNextScreen() {
        val s = SnapKeys.next(At.LEFT, 0) as SnapKeys.Beyond
        assertEquals(-1, s.dCol)
        assertEquals(At.RIGHT, s.there)
        val r = SnapKeys.next(At.TOP_RIGHT, 1) as SnapKeys.Beyond
        assertEquals(1, r.dCol)
        assertEquals(At.TOP_LEFT, r.there)
    }

    @Test fun oppositeArrowUndoes() {
        assertEquals(SnapKeys.Restore, SnapKeys.next(At.LEFT, 1))
        assertEquals(SnapKeys.Restore, SnapKeys.next(At.RIGHT, 0))
    }

    private fun run(hz: Int, stepsPerMs: Float): Float {
        val f = MouseFeel()
        var t = 1_000_000_000L
        val dt = 1_000_000_000L / hz
        var out = 0f
        repeat(hz / 4) { t += dt; val d = stepsPerMs * dt / 1e6f; out += d * f.step(d, 0f, t) }
        return out
    }

    /** Stessa mano, stesso spostamento, che il mouse mandi 125 o 1000 messaggi al secondo. */
    @Test fun pointerDoesNotDependOnThePollingRate() {
        for (v in listOf(0.2f, 1.5f, 4f)) {
            val slow = run(125, v)
            for (hz in listOf(250, 500, 1000)) assertEquals("$v a $hz Hz", 1f, run(hz, v) / slow, 0.06f)
        }
    }

    @Test fun slowIsPreciseFastIsQuick() {
        val f = MouseFeel()
        assertTrue(f.gain(0.1f) < 1f)
        assertTrue(f.gain(8f) > 2f)
        var last = 0f
        for (i in 0..80) { val g = f.gain(i / 10f); assertTrue(g >= last); last = g }
    }
}
