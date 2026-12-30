package com.rayneodex.pose

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Campo, ferro, rumore ed errore del giroscopio come nella registrazione del 2026-12-30. */
class NorthTest {
    private class Out(val yaw: List<Double>, val truth: List<Double>, val pose: HeadPose, val trace: String) {
        fun off(from: Int, to: Int = 9999) = yaw.indices.filter { it in from * 10 until to * 10 }.map { d(it) - d(from * 10) }
        private fun d(i: Int) = yaw[i] - truth[i]
        val step get() = yaw.indices.drop(20).maxOf { abs(d(it) - d(it - 1)) }
    }

    private fun run(secs: Int, seed: Long, error: (Double) -> FloatArray, mirror: Boolean = false, iron: DoubleArray = doubleArrayOf(22.7, 66.1, -32.5), magnet: (Double) -> Double = { 0.0 }, yaw: (Double) -> Double): Out {
        val rnd = Random(seed)
        val h = HeadPose()
        val m = FloatArray(9)
        val out = ArrayList<Double>(); val real = ArrayList<Double>()
        val trace = StringBuilder()
        fun pitch(x: Double) = 5 * sin(2 * PI * 0.13 * x) + 0.8 * sin(2 * PI * 0.31 * x)
        for (i in 0 until secs * 500) {
            val s = i / 500.0
            val p = Math.toRadians(pitch(s)); val y = Math.toRadians(yaw(s))
            val dy = (yaw(s + 1e-3) - yaw(s - 1e-3)) / 2e-3
            val dp = (pitch(s + 1e-3) - pitch(s - 1e-3)) / 2e-3
            fun n(k: Double) = k * rnd.nextGaussian()
            if (i % 5 == 0) {
                val x1 = 25 * cos(y); val z1 = 25 * sin(y); val y1 = 43.0
                val bx = iron[0] + x1 + magnet(s) + n(.4); val by = iron[1] + cos(p) * y1 + sin(p) * z1 + n(.4); val bz = iron[2] - sin(p) * y1 + cos(p) * z1 + n(.4)
                // la bussola è girata di un quarto di giro
                h.onField((-by).toFloat(), (if (mirror) -bx else bx).toFloat(), bz.toFloat())
            }
            val e = error(s)
            h.onSample(n(.05).toFloat(), (9.81 * cos(p) + n(.05)).toFloat(), (-9.81 * sin(p) + n(.05)).toFloat(),
                (dp + e[0] + n(.07)).toFloat(), (dy * cos(p) + e[1] + n(.07)).toFloat(), (-dy * sin(p) + e[2] + n(.07)).toFloat(), 1_000_000_000L + i * 2_000_000L)
            if (i % 50 == 0) {
                if (!h.computeHead(h.snapshot?.t ?: 0L, m)) { out += 0.0; real += yaw(s); continue }
                out += Math.toDegrees(atan2(m[2].toDouble(), m[8].toDouble())); real += yaw(s)
                if (i % 1000 == 0) trace.append("\n%.0f s: scarto %.1f, attiva %s, da togliere %.1f, errore %s, salti %d, derive %d".format(s, out.last() - real.last(), h.north.on, h.north.offDeg, h.biasDeg().joinToString(" ") { "%.2f".format(it) }, h.jumps, h.drifts))
            }
        }
        return Out(out, real, h, trace.toString())
    }

    /** Ci si guarda attorno, si sta quasi fermi, e così via. */
    private fun life(s: Double) = 0.6 * sin(2 * PI * 0.17 * s) + if (s % 20 < 8) 12 * sin(2 * PI * (s % 20) / 4) else 0.0
    private val none = FloatArray(3)

    /** Il guasto vero: il giroscopio parte con 0,9 gradi al secondo attorno alla verticale e nessuno se ne accorge. Senza bussola sono 100 gradi. */
    @Test
    fun erroreDallInizio() {
        for (seed in 1L..4L) {
            val r = run(120, seed, { floatArrayOf(0f, 0.9f, 0f) }, yaw = ::life)
            println("seme $seed: primi 15 s %.1f, poi al massimo %.1f".format(r.off(1, 15).maxOf { abs(it) }, r.off(15).maxOf { abs(it) }))
            assertTrue(r.pose.north.on)
            assertTrue("seme $seed ${r.off(15).maxOf { abs(it) }}${r.trace}", r.off(15).maxOf { abs(it) } < 4)
        }
    }

    /** L'errore compare, dura dieci secondi e sparisce: prima 16 gradi. */
    @Test
    fun ilSaltoSiCorreggeSenzaScatti() {
        for (seed in 1L..4L) {
            val r = run(60, seed, { if (it in 20.0..30.0) floatArrayOf(0.8f, -1.6f, 0f) else none }, yaw = ::life)
            println("seme $seed: al massimo %.1f, alla fine %.1f, passo %.2f".format(r.off(18).maxOf { abs(it) }, r.off(18).last(), r.step))
            assertTrue("seme $seed ${r.off(18).maxOf { abs(it) }}${r.trace}", r.off(18).maxOf { abs(it) } < 5)
            assertTrue("fine ${r.off(18).last()}", abs(r.off(18).last()) < 2.5)
            assertTrue("scatto ${r.step}", r.step < 1.2)
        }
    }

    /** Girarsi piano e regolare è un movimento vero. */
    @Test
    fun girarsiPianoRestaUnMovimento() {
        fun slow(s: Double) = if (s < 20) life(s) else life(20.0) + 1.3 * (s - 20).coerceAtMost(20.0)
        for (seed in 1L..4L) {
            val r = run(45, seed, { none }, yaw = ::slow)
            assertTrue("seme $seed ${r.off(18).maxOf { abs(it) }}${r.trace}", r.off(18).maxOf { abs(it) } < 2.5)
        }
    }

    /** Una calamita vicino alla testa non deve girare l'immagine. */
    @Test
    fun unaCalamitaNonGiraNiente() {
        val r = run(60, 3, { none }, magnet = { if (it in 25.0..35.0) 40.0 else 0.0 }, yaw = ::life)
        assertTrue("${r.off(18).maxOf { abs(it) }}${r.trace}", r.off(18).maxOf { abs(it) } < 3)
    }

    /** Accesi accanto a una calamita, che poi si allontana: la bussola aspetta il campo giusto, e da lì l'immagine non si muove più (guasto vero del 2026-12-30). */
    @Test
    fun calamitaAllAvvio() {
        for (seed in 1L..3L) {
            val r = run(150, seed, { floatArrayOf(0f, 0.3f, 0f) }, magnet = { if (it < 15) 200.0 else if (it < 22) 200.0 * (22 - it) / 7 else 0.0 }, yaw = ::life)
            assertTrue("seme $seed spenta${r.trace}", r.pose.north.on)
            assertTrue("seme $seed ${r.off(30).maxOf { abs(it) }}${r.trace}", r.off(30).maxOf { abs(it) } < 4)
        }
    }

    /** Altri occhiali: il ferro è diverso e si impara; con gli assi diversi la bussola resta spenta. */
    @Test
    fun altriOcchiali() {
        val r = run(150, 5, { floatArrayOf(0f, 0.9f, 0f) }, iron = doubleArrayOf(-40.0, 10.0, 25.0), yaw = ::life)
        assertTrue(r.pose.north.on)
        val h = r.pose.north.learned ?: throw AssertionError("mai imparato ${r.trace}")
        println("ferro ${h.toList()}, scarto %.1f".format(r.off(90).maxOf { abs(it) }))
        assertTrue("${h.toList()}", abs(h[0] + 40) < 5 && abs(h[2] - 25) < 5)
        assertTrue("${r.off(90).maxOf { abs(it) }}${r.trace}", r.off(90).maxOf { abs(it) } < 5)
        assertFalse(run(60, 5, { none }, mirror = true, yaw = ::life).pose.north.on)
    }

    /** Assi a specchio e girate ampie: la bussola non deve portare via l'immagine. */
    @Test
    fun assiASpecchioNonGiranoNiente() {
        val r = run(90, 5, { none }, mirror = true) { if (it % 20 < 8) 40 * sin(2 * PI * (it % 20) / 8) else 0.0 }
        assertTrue("${r.off(15).maxOf { abs(it) }}${r.trace}", r.off(15).maxOf { abs(it) } < 3)
    }
}
