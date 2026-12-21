package com.rayneodex

import com.rayneodex.math.Quat
import com.rayneodex.render.FlatPose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.tan

class FlatPoseTest {
    private val w = 1920
    private val h = 1080
    private val fov = 40f

    private fun head(x: Double, y: Double, z: Double) = FloatArray(9).also {
        Quat.fromRotationVector(Math.toRadians(x).toFloat(), Math.toRadians(y).toFloat(), Math.toRadians(z).toFloat()).toMatrix(it)
    }

    private fun map(o: FloatArray, x: Float, y: Float) = (o[0] * x + o[1] * y + o[4]) to (o[2] * x + o[3] * y + o[5])

    private fun solve(m: FloatArray, panel: Float = fov) =
        FloatArray(6).also { assertTrue(FlatPose.compute(m, w, h, fov, panel, it)) }

    @Test
    fun dritto() {
        val o = solve(head(0.0, 0.0, 0.0))
        for ((e, a) in floatArrayOf(1f, 0f, 0f, 1f, 0f, 0f).zip(o)) assertEquals(e, a, 0.01f)
    }

    @Test
    fun piuPiccoloRestaAlCentro() {
        val o = solve(head(0.0, 0.0, 0.0), 20f)
        assertEquals((tan(Math.toRadians(10.0)) / tan(Math.toRadians(20.0))).toFloat(), o[0], 0.001f)
        val (x, y) = map(o, 960f, 540f)
        assertEquals(960f, x, 0.1f); assertEquals(540f, y, 0.1f)
    }

    @Test
    fun loSchermoVaDallaParteOppostaAllaTesta() {
        // rotazione positiva attorno a "su" = testa a sinistra: lo schermo scivola a destra
        assertTrue(map(solve(head(0.0, 5.0, 0.0)), 960f, 540f).first > 1100f)
        // positiva attorno a "destra" = sguardo in alto: lo schermo scende
        assertTrue(map(solve(head(5.0, 0.0, 0.0)), 960f, 540f).second > 600f)
        // orecchio sinistro giù (positiva attorno a "dietro"): lo schermo gira in senso orario
        val o = solve(head(0.0, 0.0, 10.0))
        assertEquals(sin(Math.toRadians(10.0)).toFloat(), o[2], 0.001f)
        assertEquals(-o[1], o[2], 0.001f)
    }

    @Test
    fun vicinoAlCentroDellaVistaSbagliaPoco() {
        val focal = w / 2.0 / tan(Math.toRadians(fov / 2.0))
        for (yaw in listOf(-12.0, -6.0, 3.0, 9.0)) for (pitch in listOf(-5.0, 4.0)) {
            val m = head(pitch, yaw, 0.0)
            val o = solve(m)
            var worst = 0.0
            for (px in 0..w step 60) for (py in 0..h step 60) {
                val a = (px - w / 2.0) / focal
                val b = -(py - h / 2.0) / focal
                val depth = -(m[2] * a + m[5] * b - m[8])
                val tx = focal * (m[0] * a + m[3] * b - m[6]) / depth + w / 2.0
                val ty = -focal * (m[1] * a + m[4] * b - m[7]) / depth + h / 2.0
                if (hypot(tx - w / 2, ty - h / 2) > w / 6) continue // un terzo centrale
                val (x, y) = map(o, px.toFloat(), py.toFloat())
                worst = maxOf(worst, hypot(x - tx, y - ty))
            }
            assertTrue("$yaw/$pitch: $worst px", worst < 25)
        }
    }

    @Test
    fun senzaRollioSoloSpostamentoEScala() {
        val o = FloatArray(6); val p = solve(head(3.0, 6.0, 0.0))
        assertTrue(FlatPose.compute(head(3.0, 6.0, 0.0), w, h, fov, fov, o, straight = true))
        assertEquals(0f, o[1], 0f); assertEquals(0f, o[2], 0f)
        val (x, y) = map(o, 960f, 540f); val (px, py) = map(p, 960f, 540f)
        assertEquals(px, x, 0.5f); assertEquals(py, y, 0.5f)
    }

    @Test
    fun dietroOFuoriVistaSparisce() {
        val o = FloatArray(6)
        assertFalse(FlatPose.compute(head(0.0, 180.0, 0.0), w, h, fov, fov, o))
        assertFalse(FlatPose.compute(head(0.0, 80.0, 0.0), w, h, fov, fov, o))
        assertTrue(FlatPose.compute(head(0.0, 30.0, 0.0), w, h, fov, fov, o))
        assertTrue(abs(o[4]) < 5000)
    }
}
