package com.rayneodex.hands

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

/** Occhio finto: dov'è la mano sta scritto nei primi otto byte dell'immagine. */
internal class ToldEye : PointEye {
    private var x = 0f; private var y = 0f; private var wx = 0f; private var wy = 0f
    var blind = false

    override fun feed(luma: ByteArray, stride: Int) {
        wx = x; wy = y
        ByteBuffer.wrap(luma).let { x = it.getFloat(); y = it.getFloat() }
    }

    override fun track(points: FloatArray, n: Int, guessX: Float, guessY: Float, ok: ByteArray): Int {
        for (i in 0 until n) { ok[i] = if (blind) 0 else 1; points[2 * i] += x - wx; points[2 * i + 1] += y - wy }
        return if (blind) 0 else n
    }

    override fun pick(poly: FloatArray, corners: Int, have: FloatArray, n: Int, gap: Float, out: FloatArray, max: Int): Int {
        var cx = 0f; var cy = 0f
        for (i in 0 until corners) { cx += poly[2 * i] / corners; cy += poly[2 * i + 1] / corners }
        for (i in 0 until max) { out[2 * i] = cx + (i % 6 - 2.5f) * 7; out[2 * i + 1] = cy + (i / 6 - 2.5f) * 7 }
        return max
    }

    companion object {
        /** Mano con le nocche a [dx] punti a destra del centro di un'immagine 640x480. */
        fun picture(dx: Float): ByteArray = ByteArray(64).also { ByteBuffer.wrap(it).putFloat(319.5f + dx).putFloat(239.5f) }
    }
}

class FlowMouseTest {
    private val eye = ToldEye()
    private val f = FlowMouse { _, _ -> eye }
    private val upright = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f)
    private val out = FloatArray(2)
    private val step = 16_666_667L
    private var i = 0
    private var sum = 0f

    // polso, base del pollice e nocche, con la media delle nocche in (dx, 0)
    private val shape = floatArrayOf(0f, 100f, -40f, 60f, -45f, 0f, -15f, -8f, 15f, -5f, 45f, 13f)
    private val rim = intArrayOf(0, 1, 5, 9, 13, 17)

    private fun points(dx: Float) = FloatArray(42).also { for ((n, k) in rim.withIndex()) { it[2 * k] = shape[2 * n]; it[2 * k + 1] = shape[2 * n + 1] }; for (k in 0 until 21) it[2 * k] += dx }

    /** Un'immagine ogni 1/60, arrivata 55 ms dopo; una lettura ogni due, 105 ms dopo; si disegna a ogni immagine. */
    private fun go(n: Int, who: String = "a", at: (Int) -> Float) = repeat(n) {
        val now = 1_000_000_000L + i * step
        f.image(ToldEye.picture(at(i - 3)), 8, 640, 480, 0, now - 3 * step, upright)
        if (i % 2 == 0) f.hand(who, points(at(i - 6)), 600f, 0, true, 0.35f, now - 6 * step)
        if (f.step(now, 1f, out)) sum += out[0]
        i++
    }

    @Test
    fun arrivaConLaMano() {
        go(40) { 0f }
        assertTrue(f.follows("a"))
        assertEquals(0f, sum, 0.01f)
        // 3 cm in mezzo secondo, poi ferma
        go(60) { ((it - 40) / 30f).coerceIn(0f, 1f) * 51.4f }
        assertTrue("$sum", kotlin.math.abs(sum) in 6f..13f)
        val end = sum
        go(30) { 51.4f }
        assertEquals(end, sum, 0.05f)
    }

    /** A dita chiuse la strada non conta, e ripartendo non salta. */
    @Test
    fun saltataNonTornaTuttaInsieme() {
        go(40) { 0f }
        for (k in 0 until 20) { val now = 1_000_000_000L + i * step; f.image(ToldEye.picture(k * 3f), 8, 640, 480, 0, now - 3 * step, upright); f.skip(); i++ }
        sum = 0f
        go(20) { 57f }
        assertTrue("$sum", kotlin.math.abs(sum) < 2.5f)
    }

    @Test
    fun altraManoRicomincia() {
        go(40) { 0f }
        go(40, "b") { 200f }
        assertFalse(f.follows("a"))
        assertTrue(f.follows("b"))
        assertTrue("$sum", kotlin.math.abs(sum) < 0.5f)
    }

    /** Senza la mano si smette da soli. */
    @Test
    fun sparitaNonSiSegue() {
        go(40) { 0f }
        repeat(40) { val now = 1_000_000_000L + i * step; f.image(ToldEye.picture(0f), 8, 640, 480, 0, now, upright); i++ }
        assertFalse(f.follows("a"))
        assertFalse(f.step(1_000_000_000L + i * step, 1f, out))
    }

    /** Senza la parte in C il puntatore va come prima, non si ferma l'app. */
    @Test
    fun senzaFlussoNonSuccedeNiente() {
        val g = FlowMouse { _, _ -> throw UnsatisfiedLinkError("prova") }
        g.image(ToldEye.picture(0f), 8, 640, 480, 0, 1L, upright)
        g.hand("a", points(0f), 600f, 0, true, 0.35f, 1L)
        assertFalse(g.follows("a"))
    }

    @Test
    fun raddrizzataTornaIndietro() {
        val p = floatArrayOf(12f, -35f)
        for (turn in intArrayOf(0, 90, 180, 270)) {
            val r = FlowTape.raw(p, turn, 640, 480)
            FlowMouse.upright(r[0], r[1], turn, 640, 480, out)
            assertArrayEquals("giro $turn", p, out, 0.001f)
        }
    }

    @Test
    fun passiIndietro() {
        val s = Footsteps()
        for (k in 0 until 100) s.add(k * 8_000_000L, k.toFloat(), 0f)
        assertTrue(s.at(90 * 8_000_000L + 1, out)); assertEquals(90f, out[0], 0f)
        assertFalse(s.at(1L, out))
    }
}
