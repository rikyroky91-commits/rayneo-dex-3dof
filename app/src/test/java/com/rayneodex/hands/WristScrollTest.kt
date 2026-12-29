package com.rayneodex.hands

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class WristScrollTest {
    private val focal = 500f
    private val far = 0.45f

    /** Mano vista di fronte: dita inclinate di [lean] gradi (0 = verso la camera, 90 = in alto), polso spostato di [x],[y] metri. */
    private fun hand(lean: Double, x: Float = 0f, y: Float = 0f): Pair<FloatArray, FloatArray> {
        val a = Math.toRadians(lean)
        val w = FloatArray(63)
        for (k in 1 until 21) {
            val along = if (k < 5) 0.05f else 0.09f + (k - 5) % 4 * 0.025f
            w[k * 3] = ((k - 1) / 4 - 2) * 0.02f
            w[k * 3 + 1] = -(along * sin(a)).toFloat()
            w[k * 3 + 2] = -(along * cos(a)).toFloat()
        }
        val px = FloatArray(42) { i -> (w[i / 2 * 3 + i % 2] + if (i % 2 == 0) x else y) / far * focal }
        return w to px
    }

    /** Da [from] a [to] gradi in un quarto di secondo, poi fermo; ritorna gli scatti totali. */
    private fun play(s: WristScroll, from: Double, to: Double, dx: Float = 0f, dy: Float = 0f, facing: Boolean = true): Float {
        val (w, px) = hand(from)
        s.begin(w, px, focal, far, facing)
        var sum = 0f
        for (i in 1..40) {
            val f = (i / 8f).coerceAtMost(1f)
            val (b, q) = hand(from + (to - from) * f, dx * f, dy * f)
            sum += s.update(b, q, 0.033f, 1f)
        }
        return sum
    }

    @Test
    fun piegareScorreNelVersoGiusto() {
        for (start in listOf(10.0, 45.0, 80.0)) {
            val s = WristScroll()
            val down = play(s, start, start - 30)
            assertEquals(WristScroll.State.ON, s.state)
            assertTrue("in giù da $start: $down", down < -3)
            assertTrue("in su da $start", play(WristScroll(), start, start + 30) > 3)
        }
        assertTrue("più piegato, più veloce", play(WristScroll(), 45.0, 10.0) < 2 * play(WristScroll(), 45.0, 28.0))
    }

    @Test
    fun spostareLaManoTrascina() {
        val s = WristScroll()
        assertEquals(0f, play(s, 45.0, 45.0, dy = 0.12f), 0f)
        assertEquals(WristScroll.State.NONE, s.state)
        // spostandola la mano si piega sempre un po'
        assertEquals(0f, play(s, 45.0, 35.0, dx = 0.1f, dy = 0.05f), 0f)
        assertEquals(WristScroll.State.NONE, s.state)
    }

    @Test
    fun cominciaSoloSePiegatoETenuto() {
        val s = WristScroll()
        val (w, px) = hand(45.0)
        s.begin(w, px, focal, far, true)
        // un colpo di polso e via: ci pensa il trascinamento
        for (i in 1..12) { val (b, q) = hand(45.0 - if (i <= 6) i * 5 else (12 - i) * 5); assertEquals(0f, s.update(b, q, 0.033f, 1f), 0f) }
        assertEquals(WristScroll.State.NONE, s.state)
        // sta spostando una finestra
        for (i in 1..30) { val (b, q) = hand(20.0); assertEquals(0f, s.update(b, q, 0.033f, 1f, false), 0f) }
        assertEquals(WristScroll.State.NONE, s.state)
        for (i in 1..30) { val (b, q) = hand(20.0); s.update(b, q, 0.033f, 1f) }
        assertEquals(WristScroll.State.ON, s.state)
    }

    @Test
    fun tornandoDrittoSiFerma() {
        val s = WristScroll()
        play(s, 45.0, 15.0)
        var tail = 0f
        for (i in 0..30) { val (w, px) = hand(43.0); val v = s.update(w, px, 0.033f, 1f); if (i > 10) tail += v }
        assertEquals(0f, tail, 0f)
        assertEquals("resta uno scorrimento, non diventa un clic", WristScroll.State.ON, s.state)
    }
}
