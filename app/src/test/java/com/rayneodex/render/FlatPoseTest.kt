package com.rayneodex.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.tan

class FlatPoseTest {
    private val w = 1920
    private val h = 1080
    private val hfov = 40.7f
    private val deg = 33f

    private fun mul(a: DoubleArray, b: DoubleArray) = DoubleArray(9) { i -> (0..2).sumOf { a[i / 3 * 3 + it] * b[it * 3 + i % 3] } }

    /** Imbardata, beccheggio e rollio in gradi. */
    private fun head(yaw: Double, pitch: Double, roll: Double): FloatArray {
        val y = Math.toRadians(yaw); val p = Math.toRadians(pitch); val r = Math.toRadians(roll)
        val m = mul(mul(doubleArrayOf(cos(y), 0.0, sin(y), 0.0, 1.0, 0.0, -sin(y), 0.0, cos(y)), doubleArrayOf(1.0, 0.0, 0.0, 0.0, cos(p), -sin(p), 0.0, sin(p), cos(p))),
            doubleArrayOf(cos(r), -sin(r), 0.0, sin(r), cos(r), 0.0, 0.0, 0.0, 1.0))
        return FloatArray(9) { m[it].toFloat() }
    }

    private val k = tan(Math.toRadians(deg / 2.0)) / (w / 2.0)
    private val focal = w / 2.0 / tan(Math.toRadians(hfov / 2.0))

    /** Dove si vede davvero, con la prospettiva, il pixel [x],[y] del video: come lo disegna il desktop. */
    private fun truth(m: FloatArray, x: Double, y: Double, eye: FloatArray): DoubleArray {
        val p = doubleArrayOf((x - w / 2) * k - eye[0], -(y - h / 2) * k - eye[1], -1.0 - eye[2])
        fun v(c: Int) = m[c] * p[0] + m[3 + c] * p[1] + m[6 + c] * p[2]
        return doubleArrayOf(w / 2 + focal * v(0) / -v(2), h / 2 - focal * v(1) / -v(2))
    }

    /** Il pixel del video sotto al centro della vista. */
    private fun gaze(m: FloatArray, eye: FloatArray): DoubleArray {
        val s = (-1.0 - eye[2]) / -m[8]
        return doubleArrayOf((eye[0] - m[2] * s) / k + w / 2, -(eye[1] - m[5] * s) / k + h / 2)
    }

    private fun slip(m: FloatArray, straight: Boolean, eye: FloatArray): Double {
        val o = FloatArray(6)
        assertTrue(FlatPose.compute(m, w, h, hfov, deg, o, straight, eye))
        val g = gaze(m, eye)
        val t = truth(m, g[0], g[1], eye)
        assertEquals(w / 2.0, t[0], 0.05); assertEquals(h / 2.0, t[1], 0.05)
        return hypot(o[0] * g[0] + o[1] * g[1] + o[4] - t[0], o[2] * g[0] + o[3] * g[1] + o[5] - t[1])
    }

    /** Il punto che si guarda non scivola, comunque si giri la testa. Prima: 4-5 pixel già a 5°. */
    @Test
    fun fermoDoveSiGuarda() {
        val none = FloatArray(3)
        val leaning = floatArrayOf(0.06f, -0.03f, 0.05f)
        for (yaw in -14..14 step 2) for (pitch in -8..8 step 2) for (roll in listOf(-6.0, 0.0, 5.0)) for (eye in listOf(none, leaning)) {
            val m = head(yaw.toDouble(), pitch.toDouble(), roll)
            val g = gaze(m, eye)
            if (g[0] !in 0.0..w.toDouble() || g[1] !in 0.0..h.toDouble()) continue
            for (straight in listOf(false, true)) assertTrue("$yaw $pitch $roll $straight", slip(m, straight, eye) < 0.1)
        }
    }

    /** Uscendo con lo sguardo dallo schermo non ci sono scatti. */
    @Test
    fun senzaScatti() {
        val o = FloatArray(6)
        var last: FloatArray? = null
        for (i in 0..600) {
            val yaw = i * 0.05
            if (!FlatPose.compute(head(yaw, 3.0, 2.0), w, h, hfov, deg, o)) break
            last?.let { assertTrue("a $yaw gradi", abs(o[4] + o[0] * w / 2 - (it[4] + it[0] * w / 2)) < 6f) }
            last = o.copyOf()
        }
    }

    @Test
    fun drittoEFuoriVista() {
        val o = FloatArray(6)
        assertTrue(FlatPose.compute(head(0.0, 0.0, 0.0), w, h, hfov, deg, o))
        assertEquals(o[0], o[3], 1e-5f)
        assertEquals(0f, o[1], 1e-5f)
        assertEquals(w * (1 - o[0]) / 2, o[4], 0.01f)
        assertFalse(FlatPose.compute(head(180.0, 0.0, 0.0), w, h, hfov, deg, o))
        assertFalse(FlatPose.compute(head(90.0, 0.0, 0.0), w, h, hfov, deg, o))
    }

    /** Testa quasi ferma senza rotazione: il video non trema e non cambia misura; seguendo la testa resta entro un pixel. */
    @Test
    fun pixelInteri() {
        val s = PixelSnap()
        var moves = 0
        var last = 0f
        for (i in 0..600) {
            val wobble = 0.15f * sin(i * 0.7f) // di più è un movimento vero, e si segue
            val m = floatArrayOf(0.8f + 0.00002f * sin(i * 1.3f), 0f, 0f, 0.8f, 192.5f + wobble, 108.5f)
            s.apply(m, w, h)
            assertEquals(0f, m[4] % 1f, 0f)
            assertEquals(0.8f * w, m[0] * w, 0.01f)
            if (i > 0 && m[4] != last) moves++
            last = m[4]
        }
        assertTrue("$moves", moves <= 1)
        for (i in 0..400) {
            val x = 192f + i * 0.31f
            val m = floatArrayOf(0.8f, 0f, 0f, 0.8f, x, 108f)
            s.apply(m, w, h)
            assertTrue(abs(m[4] - x) <= 1f)
        }
        // con una rotazione non si tocca niente
        val m = floatArrayOf(0.8f, 0.01f, -0.01f, 0.8f, 192.37f, 108.6f)
        s.apply(m, w, h)
        assertEquals(192.37f, m[4], 0f)
    }
}
