package com.rayneodex.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Simulazione: il campo ha un ferro fisso grande come quello letto negli occhiali; quanto cambia per grado è un'ipotesi (qui circa 4). */
class CompassTest {
    private class Out(val yaw: List<Double>, val truth: List<Double>, val pose: HeadPose) {
        /** Scarto dal secondo [from] in poi, rispetto a quel momento. */
        fun off(from: Int) = yaw.indices.filter { it >= from * 10 }.map { (yaw[it] - truth[it]) - (yaw[from * 10] - truth[from * 10]) }
        val step get() = yaw.indices.drop(20).maxOf { abs((yaw[it] - truth[it]) - (yaw[it - 1] - truth[it - 1])) }
    }

    private fun run(secs: Int, seed: Long, field: Boolean, error: (Double) -> FloatArray, yaw: (Double) -> Double): Out {
        val rnd = Random(seed)
        val h = HeadPose()
        val m = FloatArray(9)
        val out = ArrayList<Double>(); val real = ArrayList<Double>()
        for (i in 0 until secs * 500) {
            val s = i / 500.0
            fun pitch(x: Double) = 0.8 * sin(2 * PI * 0.21 * x)
            val p = Math.toRadians(pitch(s)); val y = Math.toRadians(yaw(s))
            val dy = (yaw(s + 1e-3) - yaw(s - 1e-3)) / 2e-3
            val dp = (pitch(s + 1e-3) - pitch(s - 1e-3)) / 2e-3
            fun n(k: Double) = k * rnd.nextGaussian()
            if (field && i % 5 == 0) {
                val x1 = 230 * cos(y); val z1 = 230 * sin(y); val y1 = -410.0
                h.onField((-300 + x1 + n(1.0)).toFloat(), (150 + cos(p) * y1 + sin(p) * z1 + n(1.0)).toFloat(), (-500 - sin(p) * y1 + cos(p) * z1 + n(1.0)).toFloat())
            }
            val e = error(s)
            h.onSample(n(.05).toFloat(), (9.81 * cos(p) + n(.05)).toFloat(), (-9.81 * sin(p) + n(.05)).toFloat(),
                (dp + e[0] + n(.07)).toFloat(), (dy * cos(p) + e[1] + n(.07)).toFloat(), (-dy * sin(p) + e[2] + n(.07)).toFloat(), 1_000_000_000L + i * 2_000_000L)
            if (i % 50 == 0) {
                if (!h.computeHead(h.snapshot?.t ?: 0L, m)) { out += 0.0; real += yaw(s); continue }
                out += Math.toDegrees(atan2(m[2].toDouble(), m[8].toDouble())); real += yaw(s)
            }
        }
        return Out(out, real, h)
    }

    /** Prima ci si guarda attorno, poi si sta quasi fermi. */
    private fun calm(s: Double) = if (s < 15) 25 * sin(2 * PI * s / 7.5) else 0.6 * sin(2 * PI * 0.17 * (s - 15))
    private val none = FloatArray(3)

    /** L'errore del 2026-12-30: compare, dura dieci secondi e sparisce. */
    @Test
    fun ilSaltoDelGiroscopioSiCorreggeSenzaScatti() {
        val seen = floatArrayOf(0.8f, -1.6f, 0f)
        for (seed in 1L..5L) {
            val r = run(50, seed, true, { if (it in 20.0..30.0) seen else none }, ::calm)
            val worst = r.off(18).maxOf { abs(it) }
            println("seme $seed: al massimo %.1f gradi, alla fine %.1f, passo più grande %.2f, correzioni ${r.pose.compass.fixes}, unità %.1f".format(worst, r.off(18).last(), r.step, r.pose.compass.unit))
            assertTrue("mai imparata", r.pose.compass.unit > 0f)
            // Senza correzioni sarebbero più di 16. Con la testa che dondola la bussola decide tardi (qui fino a 8,3): si potrà fare meglio solo conoscendo i suoi
            // assi, cioè con una registrazione vera a occhiali indossati
            assertTrue("seme $seed: $worst, alla fine ${r.off(18).last()}", worst < 12)
            assertTrue("scatto ${r.step}", r.step < 1.2)
        }
    }

    /** Chi si gira davvero, piano e regolare, non viene corretto: senza bussola era indistinguibile dalla deriva. */
    @Test
    fun girarsiPianoRestaUnMovimento() {
        fun slow(s: Double) = if (s < 20) calm(s) else calm(20.0) + 1.3 * (s - 20).coerceAtMost(8.0)
        for (seed in 1L..5L) {
            val r = run(32, seed, true, { none }, ::slow)
            println("seme $seed: girata lenta, scarto %.1f, correzioni ${r.pose.compass.fixes} e ${r.pose.drifts}".format(r.off(18).last()))
            assertEquals("bussola, seme $seed", 0, r.pose.compass.fixes)
            assertEquals("deriva, seme $seed", 0, r.pose.drifts)
            assertTrue("seme $seed: ${r.off(18).last()}, salti ${r.pose.jumps}, errore creduto ${r.pose.biasDeg()}", abs(r.off(18).last()) < 1.5)
        }
    }
}
