package com.rayneodex.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class DepthMapTest {
    private val s = 64
    private fun v(b: ByteArray, i: Int) = b[i].toInt() and 255

    @Test
    fun riempieLaScala() {
        val out = ByteArray(s * s)
        assertTrue(DepthMap(s).update(FloatArray(s * s) { (it % s) * 20f }, true, out))
        assertTrue(v(out, 0) < 15 && v(out, s - 1) > 240)
    }

    @Test
    fun unaPaginaPiattaRestaPiatta() {
        val out = ByteArray(s * s)
        DepthMap(s).update(FloatArray(s * s) { 400f + (it % s) * 3f }, true, out)
        assertTrue(v(out, s - 1) - v(out, 0) < 70)
    }

    @Test
    fun laScalaNonRespira() {
        val m = DepthMap(s)
        val out = ByteArray(s * s)
        val raw = FloatArray(s * s) { (it % s) * 20f }
        m.update(raw, true, out)
        val before = v(out, 40)
        m.update(FloatArray(s * s) { raw[it] * 1.15f }, false, out)
        assertTrue(abs(v(out, 40) - before) < 25)
        repeat(100) { m.update(raw, false, out) }
        assertEquals(before.toFloat(), v(out, 40).toFloat(), 3f)
    }

    @Test
    fun numeriSbagliatiScartati() {
        val out = ByteArray(s * s)
        assertFalse(DepthMap(s).update(FloatArray(s * s) { Float.NaN }, true, out))
        assertFalse(DepthMap(s).update(FloatArray(s * s), true, out))
    }

    /** Di quanto si stringe o si allarga l'immagine fra un punto della mappa e l'altro, con l'effetto più forte: sotto zero si piega su se stessa. */
    private fun stretch(map: ByteArray, size: Int): Pair<Float, Float> {
        var lo = 9f
        var hi = -9f
        for (y in 0 until size) for (x in 1 until size) {
            val d = (v(map, y * size + x) - v(map, y * size + x - 1)) / 255f * size * DepthMap.STRENGTH[3]
            lo = minOf(lo, 1 + d, 1 - d)
            hi = maxOf(hi, 1 + d, 1 - d)
        }
        return lo to hi
    }

    @Test
    fun sulDesktopNienteSiPiega() {
        val size = DepthEngine.SIZE
        // un nastro netto davanti a uno sfondo lontano, come lo sfondo di serie del telefono
        val sharp = ByteArray(size * size) { val x = it % size; val y = it / size; (if (x > 60 + y / 2 && x < 140 + y / 3) 255 else 0).toByte() }
        assertTrue("netta ${stretch(sharp, size)}", stretch(sharp, size).first < 0f)
        val soft = DepthMap.soften(sharp, size)
        val (lo, hi) = stretch(soft, size)
        assertTrue("dolce $lo..$hi", lo > 0.9f && hi < 1.1f)
        // qualcosa di profondità resta
        val all = soft.map { it.toInt() and 255 }
        assertTrue("ampiezza ${all.max() - all.min()}", all.max() - all.min() > 40)
    }

    @Test
    fun laProfonditaDolceTieneIlPiano() {
        val size = DepthEngine.SIZE
        val plane = (DepthMap.PLANE * 255 + 0.5f).toInt()
        val flat = DepthMap.soften(ByteArray(size * size) { plane.toByte() }, size)
        assertTrue(flat.all { abs((it.toInt() and 255) - plane) <= 1 })
    }

    @Test
    fun cambioDiScena() {
        val a = ByteArray(4000) { 20 }
        assertTrue(DepthMap.difference(a, ByteArray(4000) { 25 }) < DepthMap.CUT)
        assertTrue(DepthMap.difference(a, ByteArray(4000) { 120 }) > DepthMap.CUT)
    }
}
