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

    /** Come sul telefono: pacchetti ripetuti all'avvio e ogni tanto una pausa di lettura da 90 ms. Non deve rinunciare. */
    @Test
    fun pacchettiRipetutiEPause() {
        val c = DeviceClock()
        val base = 50_000_000_000L
        for (i in 0 until 40) c.stamp(5000, base + i * 100_000L)
        var worst = 0.0
        var free = 0L
        for (i in 0 until 20000) {
            val real = base + 10_000_000L + i * 2_000_000L
            if (i % 2000 == 1999) free = real + 90_000_000L
            val t = c.stamp(6000L + i * 20, maxOf(real + 300_000, free))
            if (i > 2000) worst = maxOf(worst, abs(t - real - 300_000) / 1e6)
        }
        assertEquals(1e5, c.tickNs, 1e-6)
        assertTrue("errore $worst ms", worst < 1.0)
    }

    /** Il contatore riparte da zero (occhiali riavviati): si rimisura e si torna a usarlo. */
    @Test
    fun ricominciaDopoUnAzzeramento() {
        val c = DeviceClock()
        for (i in 0 until 3000) c.stamp(900_000L + i * 20, 1_000_000_000L + i * 2_000_000L)
        for (i in 0 until 3000) c.stamp(10L + i * 20, 7_000_000_000L + i * 2_000_000L)
        assertEquals(1e5, c.tickNs, 1e-6)
    }

    @Test
    fun contatoreFermoUsaLArrivo() {
        val c = DeviceClock()
        for (i in 1..50) assertEquals(i * 2_000_000L, c.stamp(7, i * 2_000_000L))
    }

    /** Quarzo con deriva di 200 ppm per 2 minuti: prima accumulava 64 ms e andava in fail, ora resta agganciato. */
    @Test
    fun reggeDerivaQuarzoSenzaRitardoFisso() {
        val c = DeviceClock()
        val r = Random(7)
        val base = 50_000_000_000L
        var worstLagMs = 0.0
        for (i in 0 until 60_000) {
            // Il telefono avanza di 200 ppm più velocemente rispetto ai 100 µs nominali degli occhiali
            val real = base + (i * 2_000_400L)
            val tick = 10_000L + i * 20L
            val host = real + 300_000L + (r.nextDouble() * 3.0 * 1e6).toLong()
            val t = c.stamp(tick, host)
            if (i > 2000) {
                val lagMs = abs(host - t) / 1e6
                if (lagMs > worstLagMs) worstLagMs = lagMs
            }
        }
        assertEquals("", c.reason)
        assertEquals(1e5, c.tickNs, 1e-6)
        assertTrue("ritardo accumulato $worstLagMs ms", worstLagMs < 6.0)
    }
}
