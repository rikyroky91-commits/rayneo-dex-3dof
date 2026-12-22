package com.rayneodex.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

class StillHoldTest {
    /** Scarto finale dell'imbardata dal vero dopo [secs] secondi; [error] = errore del giroscopio, °/s. */
    private fun run(secs: Int, error: Float, rate: (Double) -> Double): Double {
        val h = StillHold()
        var yaw = 0.0
        for (i in 0 until secs * 500) {
            val real = rate(i / 500.0)
            val g = (real + error).toFloat()
            yaw += g / 500 + h.add(g, abs(g) + 0.1f, 0.002f) - real / 500
        }
        return yaw
    }

    @Test
    fun aTestaFermaNonDeriva() {
        assertTrue(abs(run(60, 0.4f) { 0.0 }) < 1.5) // senza: 24°
        // respiro: mezzo grado avanti e indietro in 4 s
        assertTrue(abs(run(60, 0.4f) { t -> 0.5 * PI / 2 * cos(PI / 2 * t) }) < 2.2)
    }

    @Test
    fun girarsiPianoNonSiIncolla() {
        assertEquals("2 gradi al secondo", 0.0, run(20, 0f) { t -> if (t > 5) 2.0 else 0.0 }, 1.2)
        assertEquals("in fretta", 0.0, run(10, 0f) { t -> if (t in 5.0..5.5) 60.0 else 0.0 }, 0.5)
    }
}
