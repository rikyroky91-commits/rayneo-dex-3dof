package com.rayneodex.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class SeatTrackerTest {
    private val zero = FloatArray(3)

    /** Telefono in mano rivolto a chi guarda (che guarda verso +Y del mondo), inclinato indietro di [tilt] e girato di [yaw]. */
    private fun phone(tilt: Double, yaw: Double = 0.0): FloatArray {
        // colonne: X del telefono a destra, Y in alto/avanti, Z verso chi guarda/in alto
        val t = tilt * PI / 180; val a = yaw * PI / 180
        val x = doubleArrayOf(1.0, 0.0, 0.0)
        val y = doubleArrayOf(0.0, sin(t), cos(t))
        val z = doubleArrayOf(0.0, -cos(t), sin(t))
        fun turn(v: DoubleArray) = doubleArrayOf(cos(a) * v[0] - sin(a) * v[1], sin(a) * v[0] + cos(a) * v[1], v[2])
        val c = listOf(turn(x), turn(y), turn(z))
        return FloatArray(9) { c[it % 3][it / 3].toFloat() }
    }

    /** Dove la camera vede una testa che nel mondo sta in [head] rispetto al polso. */
    private fun see(s: SeatTracker, r: FloatArray, head: DoubleArray, t: Long) {
        val d = DoubleArray(3) { c -> (0..2).sumOf { r[it * 3 + c] * head[it] } }
        d[1] -= 0.12
        s.sample(r, (-d[0] / d[2]).toFloat(), (-d[1] / d[2]).toFloat(), d[2].toFloat(), t, zero)
    }

    private fun play(s: SeatTracker, from: Int, n: Int, r: (Int) -> FloatArray, head: (Int) -> DoubleArray): FloatArray {
        val out = FloatArray(3)
        for (i in from until from + n) {
            val t = 1_000_000_000L + i * 33_000_000L
            see(s, r(i), head(i), t)
            s.offset(t, out); s.offset(t + 16_000_000, out)
        }
        return out
    }

    private val base = doubleArrayOf(0.0, -0.35, 0.35)

    @Test
    fun sporgersiSiVede() {
        for (tilt in listOf(20.0, 45.0, 70.0)) {
            val s = SeatTracker()
            play(s, 0, 60, { phone(tilt) }, { base })
            // 10 cm a destra, 8 in alto, 12 in avanti
            val o = play(s, 60, 90, { phone(tilt) }, { doubleArrayOf(0.10, -0.35 + 0.12, 0.43) })
            assertEquals("destra a $tilt", 0.10f, o[0], 0.01f)
            assertEquals("alto a $tilt", 0.08f, o[1], 0.012f)
            assertEquals("avanti a $tilt", -0.12f, o[2], 0.012f)
        }
    }

    @Test
    fun girareIlTelefonoNonSpostaLoSchermo() {
        val s = SeatTracker()
        play(s, 0, 60, { phone(45.0) }, { base })
        for (k in 1..60) {
            val o = play(s, 60 + k, 1, { phone(45 + 12 * sin(it / 6.0), 15 * sin(it / 9.0)) }, { base })
            assertTrue(o.toList().toString(), o.all { abs(it) < 0.01f })
        }
    }

    @Test
    fun persoIlVisoTornaPianoAZero() {
        val s = SeatTracker()
        play(s, 0, 60, { phone(45.0) }, { base })
        val o = play(s, 60, 60, { phone(45.0) }, { doubleArrayOf(0.1, -0.35, 0.35) })
        var before = o[0]
        assertTrue(before > 0.08f)
        var t = 1_000_000_000L + 120 * 33_000_000L
        repeat(200) {
            t += 16_000_000
            s.offset(t, o)
            assertTrue("scatto da $before a ${o[0]}", before - o[0] < 0.004f)
            before = o[0]
        }
        assertEquals(0f, o[0], 1e-6f)
    }

    @Test
    fun laManoDavantiAlVisoNonFaTremareLoSchermo() {
        val s = SeatTracker()
        play(s, 0, 60, { phone(45.0) }, { base })
        val o = play(s, 60, 90, { phone(45.0) }, { doubleArrayOf(0.1, -0.35, 0.35) })
        val there = o[0]
        assertTrue(there > 0.08f)
        var t = 1_000_000_000L + 149 * 33_000_000L
        // coperto per due secondi: fermo dov'era
        repeat(60) { t += 33_000_000L; s.hold(t); s.offset(t, o) }
        assertEquals(there, o[0], 0.01f)
        // riappare 5 cm più in là: ci arriva piano
        var before = o[0]
        for (i in 210 until 330) {
            val at = 1_000_000_000L + i * 33_000_000L
            see(s, phone(45.0), doubleArrayOf(0.15, -0.35, 0.35), at)
            for (k in 0..1) {
                s.offset(at + k * 16_000_000L, o)
                assertTrue("scatto da $before a ${o[0]}", abs(o[0] - before) < 0.004f)
                before = o[0]
            }
        }
        assertEquals(0.15f, o[0], 0.012f)
    }

    @Test
    fun unSaltoNonMuoveLoSchermo() {
        val s = SeatTracker()
        play(s, 0, 60, { phone(45.0) }, { base })
        val o = play(s, 60, 60, { phone(45.0) }, { doubleArrayOf(0.4, -0.35, 0.35) })
        assertTrue(o.toList().toString(), o.all { abs(it) < 0.01f })
    }
}
