package com.rayneodex.hands

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class HandFlowTest {
    private val ms = 1_000_000L
    private fun wave(t: Double) = (300 * sin(2 * PI * .45 * t) + 120 * sin(2 * PI * .9 * t + 1)).toFloat()

    /** Mano letta 30 volte al secondo con ritardi irregolari, chiesta 90: errore rispetto a dov'è davvero, e quanto cambia la velocità. */
    private fun play(flow: Boolean): Pair<Float, Float> {
        val r = Random(3)
        val reads = (0 until 240).filter { r.nextFloat() > .06f }.map { val t = it * 33 * ms; t to t + (45 + r.nextInt(30)) * ms }
        val f = HandFlow(20f)
        val out = FloatArray(2)
        var x = wave(0.0)
        var next = 0
        val seen = ArrayList<Float>()
        val off = ArrayList<Float>()
        for (k in 0 until 690) {
            val now = k * 11_111_000L
            while (next < reads.size && reads[next].second <= now) { f.push(reads[next].first, wave(reads[next].first / 1e9), 0f); next++ }
            val last = if (next > 0) wave(reads[next - 1].first / 1e9) else x
            x = if (flow) { if (f.at(now, out)) out[0] else last } else x + (1 - exp(-.01111f / .036f)) * (last - x)
            if (k > 60) { seen += x; off += abs(x - wave(now / 1e9)) }
        }
        return off.average().toFloat() to seen.windowed(3) { abs(it[2] - 2 * it[1] + it[0]) }.average().toFloat()
    }

    @Test
    fun moltoPiuFluidoDellInseguimentoSenzaRestareIndietro() {
        val (far, rough) = play(false)
        val (near, smooth) = play(true)
        assertTrue("errore: prima $far, ora $near", near < far * 1.05f)
        assertTrue("scatti: prima $rough, ora $smooth", smooth < rough * .4f)
    }

    @Test
    fun fermandosiPassaOltreDiPoco() {
        val f = HandFlow(144f)
        val out = FloatArray(2)
        var most = 0f
        // 1200 px al secondo, poi fermo di colpo a 400
        for (k in 0..150) {
            val now = k * 11 * ms
            if (k % 3 == 0) f.push(now - 50 * ms, ((now - 50 * ms) / 1e9f * 1200).coerceIn(0f, 400f), 0f)
            if (f.at(now, out)) most = maxOf(most, out[0])
        }
        assertTrue("$most", most < 440f)
        assertEquals(400f, out[0], 1f)
    }

    /** L'aggancio entra piano: prima il puntatore saltava sull'icona. */
    @Test
    fun lAggancioNonFaSaltare() {
        val f = HandFlow(144f)
        val out = FloatArray(2)
        var last = 100f
        for (k in 0..60) {
            val now = (100 + k * 16) * ms
            if (k % 2 == 0) f.push(now - 50 * ms, 100f, 0f, true, if (k < 10) 0f else 40f)
            assertTrue(f.at(now, out))
            assertTrue("salto di ${out[0] - last}", out[0] - last in -.1f..10f)
            last = out[0]
        }
        assertEquals(140f, last, 1f)
    }

    @Test
    fun sulBersaglioStaFermoESenzaLettureNonScappa() {
        val f = HandFlow(144f)
        val out = FloatArray(2)
        assertFalse(f.at(0, out))
        for (i in 0..10) f.push(i * 33 * ms, i * 40f, 0f)
        f.push(363 * ms, 400f, 0f, false)
        for (k in 0..30) f.at(400 * ms + k * 11 * ms, out)
        assertEquals(400f, out[0], 1f)
        // la mano sparisce mentre corre: si ferma vicino, e dopo un po' non si sa più dov'è
        for (i in 12..20) f.push(i * 33 * ms, i * 40f, 0f)
        for (k in 0..30) f.at(670 * ms + k * 11 * ms, out)
        assertEquals(800f, out[0], 40f)
        assertFalse(f.at(1_200 * ms, out))
    }
}
