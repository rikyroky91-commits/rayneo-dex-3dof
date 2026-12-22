package com.rayneodex.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class WornBiasTest {
    private val hz = 500

    /** Simula [secs] secondi; [rate] = velocità vera della testa in °/s attorno alla verticale (asse Y). */
    private fun run(errorDeg: Float, secs: Int, rate: (Double) -> Double): Pair<Double, Double> {
        val w = WornBias()
        var bias = 0f
        var yaw = 0.0
        for (i in 0 until secs * hz) {
            val s = i.toDouble() / hz
            val real = rate(s)
            val g = Math.toRadians(real).toFloat() + Math.toRadians(errorDeg.toDouble()).toFloat() - bias
            w.add(0f, g, 0f, 0f, 9.8f, 0f, (s * 1e9).toLong())?.let { bias += it.error[1] }
            yaw += (Math.toDegrees(g.toDouble()) - real) / hz
        }
        return Math.toDegrees(bias.toDouble()) to yaw
    }

    /** Testa quieta: ondeggia di un terzo di grado in 7 s. */
    private val quiet = { s: Double -> 0.3 * 2 * PI / 7 * cos(2 * PI * s / 7) }

    @Test
    fun imparaLErrorePiccoloConLaTestaQuieta() {
        val (bias, drift) = run(0.3f, 180, quiet)
        assertEquals(0.3, bias, 0.06)
        assertTrue("deriva $drift", drift < 15) // senza correzione: 54°
    }

    @Test
    fun senzaErroreNonNeInventa() {
        val (bias, drift) = run(0f, 180, quiet)
        assertTrue("bias $bias", abs(bias) < 0.05)
        assertTrue("deriva $drift", abs(drift) < 3)
    }

    @Test
    fun conLaTestaInMovimentoNonTocca() {
        // si guarda in giro: ±25° ogni 3 s
        val (bias, _) = run(0f, 120) { s -> 25 * 2 * PI / 3 * sin(2 * PI * s / 3) }
        assertEquals(0.0, bias, 1e-6)
    }

    /** Girarsi piano per qualche secondo e fermarsi, più volte: somiglia a un errore ma non lo è (13 volte in 8 minuti dal vivo). */
    @Test
    fun girarsiPianoNonEUnErrore() {
        val (bias, _) = run(0f, 120) { s -> val k = s % 10; if (k < 2.6) 1.6 else if (k in 5.0..7.6) -1.6 else 0.0 }
        assertTrue("bias $bias", abs(bias) < 0.2)
    }

    @Test
    fun erroreGrandeCorrettoSubito() {
        val (bias, _) = run(2.5f, 8) { 0.0 }
        assertEquals(2.5, bias, 0.1)
    }
}
