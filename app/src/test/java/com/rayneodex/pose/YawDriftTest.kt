package com.rayneodex.pose

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** La deriva attorno alla verticale vista nel Cinema il 2026-12-29: circa 1 °/s, che la gravità non può smentire. */
class YawDriftTest {
    private class Out(val yaw: List<Double>, val truth: List<Double>, val drifts: Int)

    /** Testa in [yaw],[pitch] (gradi, al secondo dato) e un errore attorno alla verticale; una lettura della visuale ogni decimo di secondo. */
    private fun run(secs: Double, seed: Long, error: (Double) -> Double, yaw: (Double) -> Double, pitch: (Double) -> Double): Out {
        val rnd = Random(seed)
        val h = HeadPose()
        val m = FloatArray(9)
        val out = ArrayList<Double>(); val real = ArrayList<Double>()
        for (i in 0 until (secs * 500).toInt()) {
            val s = i / 500.0
            val p = Math.toRadians(pitch(s))
            val dy = (yaw(s + 1e-3) - yaw(s - 1e-3)) / 2e-3 + error(s)
            val dp = (pitch(s + 1e-3) - pitch(s - 1e-3)) / 2e-3
            fun n(k: Double) = k * rnd.nextGaussian()
            h.onSample(n(.05).toFloat(), (9.81 * cos(p) + n(.05)).toFloat(), (-9.81 * sin(p) + n(.05)).toFloat(),
                (dp + n(.07)).toFloat(), (dy * cos(p) + n(.07)).toFloat(), (-dy * sin(p) + n(.07)).toFloat(), 1_000_000_000L + i * 2_000_000L)
            if (i % 50 == 0 && h.computeHead(h.snapshot?.t ?: 0L, m)) {
                var d = Math.toDegrees(atan2(m[2].toDouble(), m[8].toDouble()))
                out.lastOrNull()?.let { l -> while (d - l > 180) d -= 360.0; while (d - l < -180) d += 360.0 }
                out += d; real += yaw(s)
            }
        }
        return Out(out, real, h.drifts)
    }

    /** Dondolio di chi sta seduto e guarda: respiro e piccoli movimenti. */
    private fun sway(seed: Long, size: Double): (Double) -> Double {
        val r = Random(seed)
        val w = Array(4) { doubleArrayOf(size * r.nextDouble(), 0.1 + 0.35 * r.nextDouble(), 2 * PI * r.nextDouble()) }
        return { s -> w.sumOf { it[0] * sin(2 * PI * it[1] * s + it[2]) } }
    }

    @Test
    fun laDerivaSiFerma() {
        val left = (1L..12L).map { seed ->
            // salta a 1 °/s al secondo 10, torna com'era al 40
            val r = run(60.0, seed, { if (it in 10.0..40.0) 1.0 else 0.0 }, sway(seed, 0.12), sway(seed + 99, 0.12))
            abs((r.yaw.last() - r.truth.last()) - (r.yaw[60] - r.truth[60]))
        }
        println("deriva di 30 gradi: restano ${left.map { "%.1f".format(it) }}")
        assertTrue("$left", left.max() < 4)
    }

    /** Chi si muove davvero non deve trovarsi la visuale spostata. */
    @Test
    fun iMovimentiVeriRestano() {
        val worst = (1L..24L).map { seed ->
            val a = sway(seed, 6.0); val b = sway(seed + 50, 3.0)
            val r = run(60.0, seed, { 0.0 }, a, b)
            r.drifts to r.yaw.indices.maxOf { abs((r.yaw[it] - r.truth[it]) - (r.yaw[20] - r.truth[20])) }
        }
        println("testa che si muove: $worst")
        assertTrue("$worst", worst.sumOf { it.first } <= 2 && worst.maxOf { it.second } < 4)
    }

    /** Una lenta girata regolare è il caso ambiguo: si sbaglia, ma si rimedia appena la testa si ferma. */
    @Test
    fun unaGirataRegolareSiRimedia() {
        val r = run(40.0, 3, { 0.0 }, { s -> 1.2 * (s - 10).coerceIn(0.0, 8.0) }, { 0.0 })
        val end = r.yaw.last(); val quarter = r.yaw[r.yaw.size - 100]
        println("girata lenta di 9,6 gradi: vista %.1f".format(end - r.yaw[60]))
        assertTrue("continua a scivolare: $quarter $end", abs(end - quarter) < 0.5)
    }

    /** `-Pdiario=mani-diario.csv`: la testa registrata, rifatta passare dal codice di adesso. */
    @Test
    fun ripassaUnDiarioVero() {
        val f = System.getProperty("diario")?.takeIf { it.isNotEmpty() } ?: return
        val all = File(f).readLines().map { it.split(',') }.filter { it.size == 20 && it[0] == "m" }
            .mapNotNull { l -> l[1].toLongOrNull()?.let { doubleArrayOf(it / 1000.0, l[18].toDouble(), l[19].toDouble()) } }.sortedBy { it[0] }.distinctBy { it[0] }
        // pezzi senza buchi e senza ricentri
        var from = 0
        for (i in 1..all.size) if (i == all.size || all[i][0] - all[i - 1][0] > 0.4 || abs(all[i][1] - all[i - 1][1]) > 12) {
            val part = all.subList(from, i); from = i
            if (part.last()[0] - part[0][0] < 6) continue
            fun at(k: Int): (Double) -> Double = { s ->
                val x = part[0][0] + (s - 1.0).coerceAtLeast(0.0)
                val j = part.binarySearch { it[0].compareTo(x) }.let { if (it < 0) -it - 1 else it }.coerceIn(1, part.size - 1)
                val a = part[j - 1]; val b = part[j]
                a[k] + (b[k] - a[k]) * ((x - a[0]) / (b[0] - a[0])).coerceIn(0.0, 1.0)
            }
            val secs = part.last()[0] - part[0][0] + 1
            val r = run(secs, 1, { 0.0 }, at(1), at(2))
            println("%.0f-%.0f: registrato da %.1f a %.1f, adesso da %.1f a %.1f, correzioni %d".format(part[0][0], part.last()[0], part[0][1], part.last()[1], r.yaw[5] + part[0][1], r.yaw.last() + part[0][1], r.drifts))
        }
    }
}
