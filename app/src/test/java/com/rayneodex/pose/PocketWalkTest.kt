package com.rayneodex.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Una persona finta col telefono nella tasca dei pantaloni: anche, piede in appoggio, ginocchio in volo, busto che ondeggia, sensori imperfetti. */
class PocketWalkTest {
    private val dt = 0.01
    private val base = 1_000_000_000_000L

    /** Anche (destra, avanti), inclinazione della coscia, cammina o no; un campione ogni 10 ms. */
    private class Gait(val hip: Array<DoubleArray>, val thigh: Array<DoubleArray>, val walk: BooleanArray)

    private fun ease(u: Double): Double { val x = u.coerceIn(0.0, 1.0); return x * x * (3 - 2 * x) }

    /** [moves] = destra, avanti in metri, e secondi di pausa dopo. */
    private fun gait(moves: List<DoubleArray>, rnd: Random, step: Double): Gait {
        val hip = ArrayList<DoubleArray>(); val foot = ArrayList<DoubleArray>(); val knee = ArrayList<Double>(); val walk = ArrayList<Boolean>()
        var h = doubleArrayOf(0.0, 0.0); var f = h.copyOf(); var mine = rnd.nextBoolean()
        fun rest(s: Double) = repeat((s / dt).toInt()) { hip += h; foot += f; knee += 0.0; walk += false }
        rest(2.0)
        for (m in moves) {
            val steps = max(1, ceil(hypot(m[0], m[1]) / step).toInt())
            val time = 0.58 + 0.03 * rnd.nextGaussian()
            val n = (steps * time / dt).toInt()
            val s = DoubleArray(n)
            var sum = 0.0
            for (i in 0 until n) {
                val t = (i + 1) * dt
                val ramp = min(1.0, min(t / 0.45, (n * dt - t) / 0.45 + 0.02))
                sum += ramp * (1 + 0.18 * sin(2 * PI * t / time)); s[i] = sum
            }
            val h0 = h
            var f0 = f; var aim = f; var last = -1
            for (i in 0 until n) {
                val t = (i + 1) * dt
                val j = (t / time).toInt(); val u = t / time - j
                h = doubleArrayOf(h0[0] + m[0] * s[i] / sum, h0[1] + m[1] * s[i] / sum)
                if ((j % 2 == 0) == mine) {
                    if (last != j) {
                        last = j; f0 = f
                        val k = if (j < steps - 1) s[min(n - 1, ((j + 1.5) * time / dt).toInt())] / sum else 1.0
                        aim = doubleArrayOf(h0[0] + m[0] * k, h0[1] + m[1] * k)
                    }
                    val e = ease(u)
                    f = doubleArrayOf(f0[0] + (aim[0] - f0[0]) * e, f0[1] + (aim[1] - f0[1]) * e)
                    knee += 0.75 * sin(PI * u) * min(1.0, step / 0.5)
                } else knee += 0.12 * sin(PI * u)
                hip += h; foot += f; walk += true
            }
            f = h.copyOf(); mine = !mine
            rest(m[2])
        }
        fun smooth(at: Int, v: (Int) -> Double): Double { var a = 0.0; for (k in -5..5) a += v((at + k).coerceIn(0, hip.size - 1)); return a / 11 }
        val hs = Array(hip.size) { i -> DoubleArray(2) { c -> smooth(i) { hip[it][c] } } }
        val th = Array(hip.size) { i ->
            val v = DoubleArray(2) { c -> (hs[min(i + 1, hip.size - 1)][c] - hs[max(i - 1, 0)][c]) / (2 * dt) }
            val speed = max(0.15, hypot(v[0], v[1])); val bend = sin(0.55 * smooth(i) { knee[it] })
            DoubleArray(2) { c -> ((hs[i][c] - smooth(i) { foot[it][c] }) / 0.9).coerceIn(-0.6, 0.6) - v[c] / speed * bend }
        }
        return Gait(hs, th, walk.toBooleanArray())
    }

    private class Result(val each: List<Double>, val end: Double, val most: Double)

    /** [chest] = nel taschino: il busto gira pochissimo e si sentono i sobbalzi. [tilt] = errore della verticale, radianti. */
    private fun play(seed: Long, step: Double = 0.5, tilt: Double = 0.008, chest: Boolean = false, nod: Double = 0.0): Result {
        val rnd = Random(seed)
        var px = 0.0; var py = 0.0
        val moves = List(8) {
            val nx = (px + rnd.nextDouble() * 1.6 - 0.8).coerceIn(-1.0, 1.0); val ny = (py + rnd.nextDouble() * 3.2 - 1.6).coerceIn(-1.0, 1.2)
            doubleArrayOf(nx - px, ny - py, 1.5 + rnd.nextDouble() * 3.5).also { px = nx; py = ny }
        }.filter { hypot(it[0], it[1]) > 0.25 }
        val g = gait(moves, rnd, step)
        val n = g.hip.size
        fun slow(tau: Double, sd: Double): DoubleArray { val k = Math.exp(-dt / tau); val o = DoubleArray(n); o[0] = sd * rnd.nextGaussian(); for (i in 1 until n) o[i] = k * o[i - 1] + sd * Math.sqrt(1 - k * k) * rnd.nextGaussian(); return o }
        val sway = Array(2) { slow(1.2, 0.012) }; val lean = Array(2) { slow(4.0, 9.81 * tilt) }; val rattle = Array(2) { slow(0.12, 0.03) }
        val off = DoubleArray(2) { 0.03 * rnd.nextGaussian() }
        // la testa si gira: gli occhi descrivono un arco attorno al collo
        val neck = { t: Double -> doubleArrayOf(0.10 * sin(nod * sin(t * 0.9)), 0.10 * (1 - Math.cos(nod * sin(t * 0.9)))) }
        val eye = { i: Int, c: Int -> val k = i.coerceIn(0, n - 1); g.hip[k][c] + sway[c][k] + if (c == 0) neck(k * dt)[0] else -neck(k * dt)[1] }
        val m = Motion(); m.on = true
        val w = PocketWalk(); val zone = BodyWalk.Zone(9f, 9f, 9f)
        val out = FloatArray(3); val now3 = FloatArray(3)
        val at = { t: Long, o: FloatArray -> val v = neck((t - base) / 1e9); o[0] = v[0].toFloat(); o[1] = 0f; o[2] = v[1].toFloat() }
        val path = Array(n) { DoubleArray(2) }
        for (i in 0 until n) {
            val t = base + (i * 10_000_000L)
            val a = DoubleArray(2) { c -> (eye(i + 1, c) - 2 * eye(i, c) + eye(i - 1, c)) / (dt * dt) + lean[c][i] + off[c] + 0.12 * rnd.nextGaussian() }
            val hop = if (g.walk[i]) 2.2 * sin(2 * PI * i * dt / 0.58) + sin(4 * PI * i * dt / 0.58 + 0.7) else 0.0
            m.spin = Math.toDegrees(abs(nod * 0.9 * Math.cos(i * dt * 0.9))).toFloat()
            m.add(t + 5_000_000, a[0].toFloat(), hop.toFloat(), -a[1].toFloat())
            val thigh = { k: Int, c: Int -> val q = k.coerceIn(0, n - 1); g.thigh[q][c] + if (g.walk[q]) rattle[c][q] else 0.0 }
            val spin = hypot((thigh(i + 3, 0) - thigh(i - 3, 0)) / 0.06, (thigh(i + 3, 1) - thigh(i - 3, 1)) / 0.06) * (if (chest) 0.08 else 1.0) + abs(0.01 * rnd.nextGaussian())
            w.phone(t, spin.toFloat(), (9.81 + hop + 0.08 * rnd.nextGaussian()).toFloat())
            w.run(t, m, zone, at)
            at(t, now3)
            w.offset(t, out, now3, 0f)
            path[i][0] = out[0].toDouble(); path[i][1] = -out[2].toDouble()
        }
        val each = ArrayList<Double>(); var from = 0
        for (i in 1 until n) {
            if (g.walk[i] && !g.walk[i - 1]) from = i
            if (!g.walk[i] && g.walk[i - 1]) { val e = min(n - 1, i + 60); each += hypot(path[e][0] - path[from][0] - g.hip[e][0] + g.hip[from][0], path[e][1] - path[from][1] - g.hip[e][1] + g.hip[from][1]) }
        }
        val err = path.indices.map { hypot(path[it][0] - g.hip[it][0], path[it][1] - g.hip[it][1]) }
        return Result(each, err.last(), err.max())
    }

    private fun report(name: String, all: List<Result>, mid: Double, tail: Double) {
        val e = all.flatMap { it.each }.sorted()
        fun q(l: List<Double>, f: Double) = l[(f * (l.size - 1)).toInt()]
        println("%-34s per spostamento %3.0f cm (90%%: %3.0f), alla fine %3.0f, massimo %3.0f".format(name, 100 * q(e, 0.5), 100 * q(e, 0.9), 100 * q(all.map { it.end }.sorted(), 0.5), 100 * q(all.map { it.most }.sorted(), 0.5)))
        assertTrue("$name: ${q(e, 0.5)}", q(e, 0.5) < mid)
        assertTrue("$name, i peggiori: ${q(e, 0.9)}", q(e, 0.9) < tail)
    }

    @Test
    fun camminandoColTelefonoInTasca() {
        report("tasca dei pantaloni", (1L..30).map { play(it) }, 0.14, 0.32)
        report("passi piccoli", (1L..30).map { play(it, step = 0.25) }, 0.22, 0.6)
        report("verticale sbagliata di 1,5 gradi", (1L..30).map { play(it, tilt = 0.026) }, 0.2, 0.7)
        report("taschino con la camera coperta", (1L..30).map { play(it, chest = true) }, 0.16, 0.4)
        report("girando sempre la testa", (1L..30).map { play(it, nod = 0.6) }, 0.18, 0.45)
    }

    /** Da fermi gli schermi non si muovono: né col tempo, né girando la testa, né dondolando la gamba. */
    @Test
    fun daFermiNonScivola() {
        for (leg in listOf(0.01f, 0.6f)) {
            val rnd = Random(4); val w = PocketWalk(); val m = Motion().apply { on = true }; val out = FloatArray(3)
            val at = { t: Long, o: FloatArray -> o[0] = (0.10 * sin(0.7 * sin((t - base) / 1e9))).toFloat(); o[1] = 0f; o[2] = 0f }
            val x = FloatArray(3); val y = FloatArray(3); val z = FloatArray(3)
            for (i in 0 until 6000) {
                val t = base + i * 10_000_000L
                at(t - 10_000_000, x); at(t, y); at(t + 10_000_000, z)
                m.add(t + 5_000_000, (x[0] - 2 * y[0] + z[0]) * 1e4f + 0.08f + 0.05f * rnd.nextGaussian().toFloat(), 0.05f * rnd.nextGaussian().toFloat(), -0.06f)
                w.phone(t, leg, 9.81f)
                w.run(t, m, BodyWalk.DESK, at)
                w.offset(t, out, y, 0f)
            }
            assertTrue("gamba $leg: ${out[0]} ${out[2]}", hypot(out[0], out[2]) < 0.05f)
        }
    }

    @Test
    fun ilCentroSiPrendeInTascaEDaFermi() {
        val s = PocketSettle(); s.reset(0, true)
        fun at(sec: Double) = (sec * 1e9).toLong()
        assertFalse(s.done(at(0.5), 0.01f))
        s.near = true
        for (i in 0..20) assertFalse("ancora in movimento", s.done(at(1.6 + i * 0.1), 1f))
        val hits = (0..40).count { s.done(at(4 + it * 0.1), 0.02f) }
        assertEquals(1, hits)
        val far = PocketSettle(); far.reset(0, true)
        assertEquals("senza sensore coperto ci vuole di più", 0, (0..70).count { far.done(at(it * 0.1), 0.02f) })
        assertEquals(1, (71..120).count { far.done(at(it * 0.1), 0.02f) })
    }
}
