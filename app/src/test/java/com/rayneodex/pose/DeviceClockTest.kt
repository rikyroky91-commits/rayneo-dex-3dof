package com.rayneodex.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs

class DeviceClockTest {
    /** Errore massimo (ms) sulla distanza tra campioni vicini, dopo i primi 4 s, con arrivi in ritardo fino a [jitterMs]. */
    private fun worst(clock: DeviceClock?, unitNs: Double, jitterMs: Double, start: Long = 4_294_000_000L): Double {
        val r = Random(3)
        var last = 0L
        var lastTrue = 0L
        var worst = 0.0
        for (i in 0 until 5000) {
            val real = 50_000_000_000L + i * 2_020_202L
            val tick = (start + ((i * 2_020_202L) / unitNs).toLong()) and 0xFFFFFFFFL
            val host = real + 300_000 + (r.nextDouble() * jitterMs * 1e6).toLong()
            val t = clock?.stamp(tick, host) ?: host
            if (i > 2000) worst = maxOf(worst, abs((t - last) - (real - lastTrue)) / 1e6)
            last = t; lastTrue = real
        }
        return worst
    }

    @Test
    fun toglieIlBalloDegliArrivi() {
        assertTrue(worst(null, 1e3, 3.0) > 2)
        for (unit in listOf(1e3, 1e5, 1e6)) {
            val c = DeviceClock()
            val e = worst(c, unit, 3.0)
            assertEquals(unit, c.tickNs, 1e-6)
            assertTrue("unità $unit: $e", e < 0.2 + unit / 1e6)
        }
    }

    @Test
    fun contatoreDiCampioni() {
        val c = DeviceClock()
        val e = worst(c, 2_020_202.0, 3.0)
        assertTrue("errore $e", e < 0.3)
    }

    @Test
    fun contatoreFermoUsaLArrivo() {
        val c = DeviceClock()
        for (i in 1..50) assertEquals(i * 2_000_000L, c.stamp(7, i * 2_000_000L))
    }
}
