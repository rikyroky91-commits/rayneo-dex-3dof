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

    @Test
    fun cambioDiScena() {
        val a = ByteArray(4000) { 20 }
        assertTrue(DepthMap.difference(a, ByteArray(4000) { 25 }) < DepthMap.CUT)
        assertTrue(DepthMap.difference(a, ByteArray(4000) { 120 }) > DepthMap.CUT)
    }
}
