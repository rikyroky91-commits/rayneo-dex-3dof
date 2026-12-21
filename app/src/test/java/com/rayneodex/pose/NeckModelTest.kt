package com.rayneodex.pose

import com.rayneodex.Prefs
import com.rayneodex.math.Mat3
import com.rayneodex.math.Quat
import com.rayneodex.render.FlatPose
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin
import kotlin.math.tan

class NeckModelTest {
    private fun head(x: Double, y: Double, z: Double) = FloatArray(9).also {
        Quat.fromRotationVector(Math.toRadians(x).toFloat(), Math.toRadians(y).toFloat(), Math.toRadians(z).toFloat()).toMatrix(it)
    }

    private fun pos(m: FloatArray) = FloatArray(3).also { EyePosition.compute(m, 0L, it) }

    @After
    fun reset() {
        Prefs.neckLevel = 0
        Prefs.smoothFollow = false
    }

    @Test
    fun dirittoOSpentoNonSposta() {
        assertEquals(0f, pos(head(10.0, 20.0, 5.0)).maxOf { kotlin.math.abs(it) }, 0f)
        Prefs.neckLevel = 1
        assertEquals(0f, pos(head(0.0, 0.0, 0.0)).maxOf { kotlin.math.abs(it) }, 1e-6f)
        Prefs.smoothFollow = true
        assertEquals(0f, pos(head(10.0, 20.0, 5.0)).maxOf { kotlin.math.abs(it) }, 0f)
    }

    @Test
    fun gliOcchiVannoDoveGuardaLaTesta() {
        Prefs.neckLevel = 1
        // testa a destra (negativa attorno a "su"): occhi a destra e un po' indietro
        val r = pos(head(0.0, -30.0, 0.0))
        assertEquals(0.10f * sin(Math.toRadians(30.0)).toFloat(), r[0], 1e-4f)
        assertEquals(0f, r[1], 1e-5f)
        assertTrue(r[2] > 0f)
        // sguardo in basso: occhi più bassi e più avanti
        val d = pos(head(-30.0, 0.0, 0.0))
        assertTrue(d[1] < 0f && d[2] < 0f)
        // orecchio destro giù: occhi a destra
        assertTrue(pos(head(0.0, 0.0, -20.0))[0] > 0.03f)
        Prefs.neckLevel = 2
        assertEquals(2 * r[0], pos(head(0.0, -30.0, 0.0))[0], 1e-5f)
    }

    /** Vista del 3DoF: un punto fermo nel mondo visto da occhi spostati di p. */
    @Test
    fun laVistaToglieLoSpostamento() {
        val m = head(5.0, -20.0, 3.0)
        val p = floatArrayOf(0.1f, -0.05f, 0.02f)
        val v = FloatArray(16)
        Mat3.toView(m, v, p)
        // il punto dove sono gli occhi finisce nell'origine
        for (r in 0..2) assertEquals(0f, v[r] * p[0] + v[4 + r] * p[1] + v[8 + r] * p[2] + v[12 + r], 1e-6f)
        val z = FloatArray(16)
        Mat3.toView(m, z)
        for (i in 0..11) assertEquals(z[i], v[i], 0f)
        for (i in 12..14) assertEquals(0f, z[i], 0f)
    }

    /** Il Cinema (strato piatto) si sposta come il 3DoF: 10 cm a destra a 2 m di distanza. */
    @Test
    fun ancheIlCinemaSiSposta() {
        val o = FloatArray(6)
        assertTrue(FlatPose.compute(head(0.0, 0.0, 0.0), 1920, 1080, 40f, 40f, o, eye = floatArrayOf(0.05f, 0f, 0f)))
        val focal = 960 / tan(Math.toRadians(20.0))
        assertEquals((-0.05 * focal).toFloat(), o[4], 0.5f)
        assertEquals(1f, o[0], 1e-3f)
        // avvicinandosi l'immagine cresce
        assertTrue(FlatPose.compute(head(0.0, 0.0, 0.0), 1920, 1080, 40f, 40f, o, eye = floatArrayOf(0f, 0f, -0.1f)))
        assertEquals(1f / 0.9f, o[0], 1e-3f)
    }
}
