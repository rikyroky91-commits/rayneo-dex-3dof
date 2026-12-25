package com.rayneodex.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class TurnAheadTest {
    private val dt = 1.0 / 495
    private fun rad(d: Double) = Math.toRadians(d)

    /** Errore efficace in gradi dopo [ms] di anticipo: con la sola velocità e con [TurnAhead]. */
    private fun errors(ms: Double, sec: Double, angle: (Double) -> Double, speed: (Double) -> Double): Pair<Double, Double> {
        val rnd = Random(3)
        val p = TurnAhead()
        val out = FloatArray(3)
        var old = 0.0; var new = 0.0; var n = 0
        var t = 0.0
        while (t < sec) {
            val w = (speed(t) + rad(0.07) * rnd.nextGaussian()).toFloat()
            p.add(0f, w, 0f, 1_000_000_000L + (t * 1e9).toLong())
            if (t > 0.1) {
                val real = angle(t + ms / 1000) - angle(t)
                TurnAhead.turn(0f, w, 0f, p.a, (ms / 1000).toFloat(), out)
                old += (w * ms / 1000 - real).let { it * it }
                new += (out[1] - real).let { it * it }
                n++
            }
            t += dt
        }
        return Math.toDegrees(sqrt(old / n)) to Math.toDegrees(sqrt(new / n))
    }

    /** Testa che gira di 40° in mezzo secondo e torna, come guardando da uno schermo all'altro. */
    @Test fun turnsAreFollowedMoreClosely() {
        val d = 0.5; val size = rad(40.0)
        fun s(x: Double) = x * x * x * (10 - 15 * x + 6 * x * x)
        fun v(x: Double) = 30 * x * x * (1 - 2 * x + x * x)
        val angle = { t: Double -> val u = t % 2.0; if (u < d) size * s(u / d) else if (u < 1.0) size else if (u < 1.0 + d) size * (1 - s((u - 1) / d)) else 0.0 }
        val speed = { t: Double -> val u = t % 2.0; if (u < d) size / d * v(u / d) else if (u < 1.0) 0.0 else if (u < 1.0 + d) -size / d * v((u - 1) / d) else 0.0 }
        for (ms in listOf(35.0, 50.0)) {
            val (old, new) = errors(ms, 8.0, angle, speed)
            assertTrue("a $ms ms: da $old a $new", new < old * 0.62)
        }
    }

    @Test fun shakingTheHeadToo() {
        val f = 2 * PI * 1.6
        val (old, new) = errors(40.0, 6.0, { rad(12.0) * sin(f * it) }, { rad(12.0) * f * cos(f * it) })
        assertTrue("da $old a $new", new < old * 0.62)
    }

    /** Da fermi non deve aggiungere tremolio: un punto degli occhiali è 0,021°. */
    @Test fun stillHeadStaysStill() {
        val (old, new) = errors(50.0, 6.0, { 0.0 }, { 0.0 })
        assertTrue("da $old a $new", new < old + 0.004)
    }

    @Test fun aHoleInTheDataStartsAgain() {
        val p = TurnAhead()
        var t = 1_000_000_000L
        repeat(30) { p.add(0f, it * 0.1f, 0f, t); t += 2_000_000L }
        assertTrue(p.a[1] > 10f)
        p.add(0f, 0f, 0f, t + 200_000_000L)
        assertEquals(0f, p.a[1], 0f)
    }

    @Test fun neverThrowsThePictureAway() {
        val out = FloatArray(3)
        TurnAhead.turn(30f, 0f, 0f, floatArrayOf(500f, 0f, 0f), 0.07f, out)
        assertTrue(abs(out[0]) <= 0.71f)
    }
}
