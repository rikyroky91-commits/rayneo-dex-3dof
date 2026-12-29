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

class GlideTest {
    private val ms = 1_000_000L
    private fun wave(t: Double) = (300 * sin(2 * PI * .45 * t) + 120 * sin(2 * PI * .9 * t + 1)).toFloat()

    /** Quanto cambia la velocità da un fotogramma all'altro, in pixel: mano letta 30 volte al secondo con ritardi irregolari, schermo a 60. */
    private fun rough(glide: Boolean): Float {
        val r = Random(3)
        val reads = (0 until 240).filter { r.nextFloat() > .06f }.map { val t = it * 33 * ms; t to t + (45 + r.nextInt(30)) * ms }
        val g = Glide(1)
        val out = FloatArray(1)
        var x = wave(0.0)
        var next = 0
        val seen = ArrayList<Float>()
        for (f in 0 until 460) {
            val now = f * 16_667_000L
            while (next < reads.size && reads[next].second <= now) { g.push(reads[next].first, reads[next].second, floatArrayOf(wave(reads[next].first / 1e9))); next++ }
            val last = if (next > 0) wave(reads[next - 1].first / 1e9) else x
            x = if (glide) { if (g.at(now, out)) out[0] else last } else x + (1 - exp(-.01667f / .036f)) * (last - x)
            if (f > 40) seen += x
        }
        return seen.windowed(3) { abs(it[2] - 2 * it[1] + it[0]) }.average().toFloat()
    }

    @Test
    fun piuFluidoDiPrima() {
        val old = rough(false)
        val new = rough(true)
        assertTrue("prima $old, ora $new", new < old * .7f)
    }

    @Test
    fun siFermaSullUltimaLetturaVera() {
        val g = Glide(1)
        val out = FloatArray(1)
        assertFalse(g.at(0, out))
        for (i in 0..10) g.push(i * 33 * ms, i * 33 * ms + 50 * ms, floatArrayOf(i * 10f))
        var most = 0f
        for (k in 0..14) { assertTrue(g.at(380 * ms + k * 10 * ms, out)); most = maxOf(most, out[0]) }
        assertTrue("oltre di poco: $most", most <= 105.1f)
        assertEquals("mancano letture: torna sull'ultima", 100f, out[0], .1f)
        assertFalse("mano sparita", g.at(900 * ms, out))
    }

    @Test
    fun letturaVecchiaScartataEBucoSenzaStrascico() {
        val g = Glide(1)
        val out = FloatArray(1)
        g.push(100 * ms, 150 * ms, floatArrayOf(1f)); g.push(133 * ms, 183 * ms, floatArrayOf(2f))
        g.push(110 * ms, 190 * ms, floatArrayOf(50f))
        g.at(200 * ms, out); assertTrue(out[0] in 1f..2.5f)
        g.push(900 * ms, 950 * ms, floatArrayOf(9f))
        assertTrue(g.at(951 * ms, out)); assertEquals(9f, out[0], 0f)
    }
}
