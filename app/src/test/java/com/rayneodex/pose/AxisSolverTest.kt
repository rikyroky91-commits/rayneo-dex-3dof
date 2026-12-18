package com.rayneodex.pose

import com.rayneodex.math.Quat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI

/**
 * Simula occhiali con il sensore montato in modo qualsiasi (ruotato, con assi specchiati, giroscopio col segno
 * sbagliato, accelerometro col segno opposto) e controlla che AxisSolver ritrovi assi e segno giusti.
 */
class AxisSolverTest {
    private val deg = (PI / 180).toFloat()

    /** m: righe = destra, su, dietro della testa negli assi del sensore (h = m·v). */
    private fun toSensor(m: FloatArray, h: FloatArray) = floatArrayOf(
        m[0] * h[0] + m[3] * h[1] + m[6] * h[2],
        m[1] * h[0] + m[4] * h[1] + m[7] * h[2],
        m[2] * h[0] + m[5] * h[1] + m[8] * h[2],
    )

    private fun mulVec(m: FloatArray, v: FloatArray) = floatArrayOf(
        m[0] * v[0] + m[1] * v[1] + m[2] * v[2],
        m[3] * v[0] + m[4] * v[1] + m[5] * v[2],
        m[6] * v[0] + m[7] * v[1] + m[8] * v[2],
    )

    private fun det(m: FloatArray) =
        m[0] * (m[4] * m[8] - m[5] * m[7]) - m[1] * (m[3] * m[8] - m[5] * m[6]) + m[2] * (m[3] * m[7] - m[4] * m[6])

    private fun randomRotation(rnd: Random): FloatArray {
        val q = Quat(rnd.nextGaussian().toFloat(), rnd.nextGaussian().toFloat(), rnd.nextGaussian().toFloat(),
            rnd.nextGaussian().toFloat()).normalize()
        val m = FloatArray(9)
        q.toMatrix(m)
        return m
    }

    private fun scale(v: FloatArray, s: Float) = floatArrayOf(v[0] * s, v[1] * s, v[2] * s)
    private fun add(a: FloatArray, b: FloatArray) = floatArrayOf(a[0] + b[0], a[1] + b[1], a[2] + b[2])

    @Test
    fun ritrovaAssiESegnoInOgniMontaggio() {
        val rnd = Random(42)
        repeat(400) { case ->
            val m = randomRotation(rnd)
            val mirrored = case % 2 == 1
            if (mirrored) for (r in 0..2) m[r * 3] = -m[r * 3] // asse X del sensore specchiato
            val gyroSign = if ((case / 2) % 2 == 0) 1f else -1f
            val accSign = if ((case / 4) % 2 == 0) 1f else -1f
            val detM = det(m)

            // giroscopio "fisicamente giusto" negli assi del sensore, poi l'eventuale difetto di segno
            fun gyro(head: FloatArray) = scale(toSensor(m, head), gyroSign * detM)

            // movimenti imperfetti: ampiezze diverse e un po' di movimento sugli altri assi
            val n = { (rnd.nextGaussian() * 4).toFloat() * deg }
            val yaw = gyro(floatArrayOf(n(), -(35 + rnd.nextInt(30)) * deg, n()))
            val pitch = gyro(floatArrayOf((25 + rnd.nextInt(25)) * deg, n(), n()))
            val roll = gyro(floatArrayOf(n(), n(), -(20 + rnd.nextInt(20)) * deg))
            // testa un po' inclinata durante la calibrazione
            val gHead = add(floatArrayOf(0f, 9.8f, 0f), floatArrayOf(n() * 10, 0f, n() * 10))
            val gravity = scale(toSensor(m, gHead), accSign)

            val r = AxisSolver.solve(gravity, yaw, pitch, roll)
            assertTrue("caso $case: ${r.problems}", r.ok)
            assertEquals("caso $case: segno del giroscopio", gyroSign, r.gyroSign)
            assertEquals("caso $case: rotazione propria", 1f, det(r.mount), 1e-3f)

            // ogni rotazione pura della testa deve tornare uguale dopo il montaggio
            for (axis in 0..2) {
                val h = FloatArray(3).also { it[axis] = 1f }
                val back = mulVec(r.mount, scale(gyro(h), r.gyroSign))
                assertTrue("caso $case asse $axis: ${back.toList()}", back[axis] > 0.9f) // ~25°: testa un po' inclinata durante la calibrazione
            }
        }
    }

    @Test
    fun movimentoTroppoPiccoloERifiutato() {
        val r = AxisSolver.solve(
            floatArrayOf(0f, 9.8f, 0f),
            floatArrayOf(0f, -5 * deg, 0f),
            floatArrayOf(30 * deg, 0f, 0f),
            floatArrayOf(0f, 0f, -30 * deg),
        )
        assertTrue(!r.ok)
    }

    @Test
    fun integratoreTieneIlPicco() {
        val p = AxisSolver.PeakIntegrator()
        repeat(100) { p.add(0f, -0.5f, 0f, 0.01f) } // 0,5 rad ≈ 28,6°
        repeat(100) { p.add(0f, 0.5f, 0f, 0.01f) } // ritorno al centro
        assertEquals(28.6f, p.peakDeg, 0.2f)
        assertTrue(p.currentDeg < 1f)
        assertEquals(-0.5f, p.peak[1], 1e-3f)
    }
}
