package com.rayneodex.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import java.util.Random

/** L'errore del giroscopio che salta e poi torna com'era, con la testa che si muove davvero: la deriva del 2026-12-29. */
class BiasCheckTest {
    /** L'errore letto quel giorno, °/s. */
    private val seen = floatArrayOf(-1.178f, -2.165f, -.572f)

    private class Run(val slipAt: (Int) -> Double, val jumps: Int, val bias: List<Float>, val worst: Double)

    /** Testa che gira di continuo di lato e in su, con le scosse che ne vengono; [error] = errore vero al secondo dato. */
    private fun run(secs: Int, seed: Long, sway: Double = 1.0, scale: Float = 1f, error: (Double) -> Float): Run {
        val rnd = Random(seed)
        val h = HeadPose()
        val hz = 500
        val wave = Array(3) { a -> Array(4) { doubleArrayOf((if (a == 0) 9.0 else if (a == 1) 5.0 else 2.0) * rnd.nextDouble(), 0.07 + 0.5 * rnd.nextDouble() * (it + 1) / 2, 2 * PI * rnd.nextDouble()) } }
        fun at(a: Int, s: Double) = sway * wave[a].sumOf { it[0] * sin(2 * PI * it[1] * s + it[2]) }
        fun rate(a: Int, s: Double) = (at(a, s + 1e-3) - at(a, s - 1e-3)) / 2e-3
        val slip = DoubleArray(secs + 1)
        val m = FloatArray(9)
        var off = Double.NaN
        var worst = 0.0
        for (i in 0 until secs * hz) {
            val s = i.toDouble() / hz
            val yaw = Math.toRadians(at(0, s)); val pitch = Math.toRadians(at(1, s)); val roll = Math.toRadians(at(2, s))
            val dy = rate(0, s); val dp = rate(1, s); val dr = rate(2, s)
            // testa: X destra, Y alto, Z dietro. R = Ry(yaw) Rx(pitch) Rz(roll)
            val wx = dp * cos(roll) + dy * cos(pitch) * sin(roll)
            val wy = -dp * sin(roll) + dy * cos(pitch) * cos(roll)
            val wz = dr - dy * sin(pitch)
            // scosse: gli occhi stanno 10 cm davanti al collo
            val ayaw = Math.toRadians((rate(0, s + 1e-3) - rate(0, s - 1e-3)) / 2e-3)
            val apitch = Math.toRadians((rate(1, s + 1e-3) - rate(1, s - 1e-3)) / 2e-3)
            val e = error(s)
            fun n(k: Double) = k * rnd.nextGaussian()
            h.onSample(
                (9.81 * cos(pitch) * sin(roll) - 0.1 * ayaw + n(.08)).toFloat(), (9.81 * cos(pitch) * cos(roll) + 0.1 * apitch + n(.08)).toFloat(), (9.81 * sin(pitch) * -1 + n(.08)).toFloat(),
                ((wx + n(.07)) * scale + e * seen[0]).toFloat(), ((wy + n(.07)) * scale + e * seen[1]).toFloat(), ((wz + n(.07)) * scale + e * seen[2]).toFloat(), 1_000_000_000L + i * 2_000_000L,
            )
            if (i % 50 == 0 && h.computeHead(h.snapshot?.t ?: 0L, m)) {
                val seenYaw = Math.toDegrees(atan2(-m[2].toDouble(), m[8].toDouble()))
                // computeHead guarda 35 ms avanti
                var d = seenYaw + at(0, s + .035)
                while (d > 180) d -= 360.0
                while (d < -180) d += 360.0
                if (off.isNaN() && s > 1) off = d
                if (!off.isNaN()) { slip[s.toInt()] = d - off; worst = maxOf(worst, abs(d - off)) }
            }
        }
        return Run({ slip[it] }, h.jumps, h.biasDeg(), worst)
    }

    @Test
    fun quandoLErroreSparisceLaCorrezioneSiToglie() {
        val left = ArrayList<Double>()
        for (seed in 1L..12L) {
            // testa quieta finché l'errore non è stato corretto, come quel giorno; poi si muove, e l'errore sparisce al secondo 25
            val r = run(85, seed, 0.02) { s -> if (s < 25) 1f else 0f }
            left += abs(r.slipAt(84) - r.slipAt(24))
            assertTrue("bias rimasto ${r.bias}", r.bias.all { abs(it) < 0.3f })
        }
        println("testa quieta: scivolato di ${left.map { "%.1f".format(it) }}")
        assertTrue("$left", left.max() < 6)
    }

    /** La prova vera: la testa si muove di continuo, [WornBias] da solo non se ne accorge. */
    @Test
    fun ancheConLaTestaCheSiMuove() {
        val left = ArrayList<Double>(); val late = ArrayList<Double>()
        var wrong = 0
        (1L..200L).forEach seeds@{ seed ->
            val rnd = Random(seed)
            val f = OrientationFilter(); val c = BiasCheck()
            f.reset(floatArrayOf(0f, 9.4f, 2.8f)); f.settle() // come dopo ogni correzione
            val bias = FloatArray(3) { Math.toRadians(seen[it].toDouble()).toFloat() }
            c.jumped(FloatArray(3))
            val fake = HeadSim(rnd)
            var found = -1.0
            for (i in 0 until 60 * 500) {
                val s = i / 500.0
                fake.at(s)
                val e = if (s < 20) 1f else 0f
                val g = FloatArray(3) { fake.gyro[it] + e * Math.toRadians(seen[it].toDouble()).toFloat() }
                f.update(g[0] - bias[0], g[1] - bias[1], g[2] - bias[2], fake.acc[0], fake.acc[1], fake.acc[2], .002f)
                val w = c.add(g[0], g[1], g[2], fake.acc[0], fake.acc[1], fake.acc[2], .002f, i * 2_000_000L, f, bias)
                if (w > 0f) {
                    if (s < 20 || found > 0) { wrong++; println("falsa: seme $seed, secondo $s"); if (s < 20) return@seeds }
                    found = s
                    left += abs((s - 20) - w) * 2.24
                    late += s - 20
                }
            }
            assertTrue("mai vista (seme $seed)", found > 0)
        }
        println("in movimento: vista dopo ${late.sorted().let { "%.1f, al massimo %.1f".format(it[100], it.last()) }} s, resta ${left.sorted().let { "%.1f, al massimo %.1f".format(it[100], it.last()) }} gradi")
        assertEquals(0, wrong)
        assertTrue("$late", late.max() < 8)
        assertTrue("$left", left.sorted()[180] < 6)
    }

    @Test
    fun seIlSaltoSiRipeteSiTornaDiLa() {
        val rnd = Random(3); val f = OrientationFilter(); val c = BiasCheck(); val fake = HeadSim(rnd)
        f.reset(floatArrayOf(0f, 9.4f, 2.8f)); f.settle() // come dopo ogni correzione
        val bias = FloatArray(3) { Math.toRadians(seen[it].toDouble()).toFloat() }
        c.jumped(FloatArray(3))
        var n = 0
        for (i in 0 until 80 * 500) {
            val s = i / 500.0
            fake.at(s)
            val e = if (s < 15 || s in 35.0..55.0) 1f else 0f
            val g = FloatArray(3) { fake.gyro[it] + e * Math.toRadians(seen[it].toDouble()).toFloat() }
            f.update(g[0] - bias[0], g[1] - bias[1], g[2] - bias[2], fake.acc[0], fake.acc[1], fake.acc[2], .002f)
            if (c.add(g[0], g[1], g[2], fake.acc[0], fake.acc[1], fake.acc[2], .002f, i * 2_000_000L, f, bias) > 0f) n++
        }
        assertEquals(3, n)
        assertEquals(0f, bias[1], 1e-4f)
    }

    /** Testa che si gira di continuo, con gli occhiali 10 cm davanti al collo e inclinati come da indossati. */
    private class HeadSim(rnd: Random) {
        val gyro = FloatArray(3); val acc = FloatArray(3)
        private val r = rnd
        private val amp = doubleArrayOf(12.0, 7.0, 3.0)
        private val wave = Array(3) { a -> Array(4) { k -> doubleArrayOf(amp[a] * (0.3 + rnd.nextDouble()) / (k + 1), 0.05 + 0.18 * (k + 1) * (0.5 + rnd.nextDouble()), 2 * PI * rnd.nextDouble()) } }
        private fun a(i: Int, s: Double) = Math.toRadians(wave[i].sumOf { it[0] * sin(2 * PI * it[1] * s + it[2]) })
        private fun v(i: Int, s: Double) = (a(i, s + 1e-3) - a(i, s - 1e-3)) / 2e-3
        private fun j(i: Int, s: Double) = (v(i, s + 1e-3) - v(i, s - 1e-3)) / 2e-3
        fun at(s: Double) {
            val p = a(1, s); val q = a(2, s)
            val dy = v(0, s); val dp = v(1, s); val dq = v(2, s)
            val w = doubleArrayOf(dp * cos(q) + dy * cos(p) * sin(q), -dp * sin(q) + dy * cos(p) * cos(q), dq - dy * sin(p))
            val up = doubleArrayOf(9.81 * cos(p) * sin(q) - .1 * j(0, s), 9.81 * cos(p) * cos(q) + .1 * j(1, s), -9.81 * sin(p) + .1 * dy * dy)
            // sensore inclinato di 17 gradi, e un giroscopio che sbaglia dell'1%
            val c = cos(.3); val k = sin(.3)
            gyro[0] = (w[0] * 1.01).toFloat(); gyro[1] = ((w[1] * c - w[2] * k) * 1.01).toFloat(); gyro[2] = ((w[1] * k + w[2] * c) * 1.01).toFloat()
            acc[0] = up[0].toFloat(); acc[1] = (up[1] * c - up[2] * k).toFloat(); acc[2] = (up[1] * k + up[2] * c).toFloat()
            for (i in 0..2) { gyro[i] += (.0012 * r.nextGaussian()).toFloat(); acc[i] += (.08 * r.nextGaussian()).toFloat() }
        }
    }
}
