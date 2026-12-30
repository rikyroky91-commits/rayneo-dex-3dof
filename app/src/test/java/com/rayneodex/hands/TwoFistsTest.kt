package com.rayneodex.hands

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TwoFistsTest {
    private val f = TwoFists(12f, 100f)
    private var deg = 40f

    /** Da [from] a [to] secondi, 25 immagini al secondo per mano. [far] = distanza fra le mani. */
    private fun run(from: Double, to: Double, shutA: (Double) -> Boolean = { true }, shutB: (Double) -> Boolean = { true }, free: Boolean = true, far: (Double) -> Double) {
        var s = from
        while (s < to) {
            val t = 1_000_000_000L + (s * 1e9).toLong()
            val d = far(s).toFloat() / 2
            f.step("a", shutA(s), -d, 0f, t, free, deg)?.let { deg = it }
            f.step("b", shutB(s), d, 0f, t, free, deg)?.let { deg = it }
            s += 0.04
        }
    }
    private fun ramp(s: Double, at: Double, a: Double, b: Double) = a + (b - a) * ((s - at) / 0.8).coerceIn(0.0, 1.0)

    /** Com'è andata il 2026-12-30: mani già chiuse, la seconda un secondo e mezzo dopo, e un quarto di secondo letto male in mezzo. */
    @Test
    fun maniEntrateGiaChiuse() {
        run(0.0, 5.0, shutA = { it !in 2.6..2.85 }, shutB = { it > 1.5 }) { ramp(it, 3.0, 0.8, 1.4) }
        assertEquals(40f * 1.4f / 0.8f / Stretch.FISTS, deg, 1.5f)
        assertTrue(f.live && f.busy("a") && f.busy("b"))
    }

    @Test
    fun avvicinandoleRimpicciolisce() {
        run(0.0, 3.0) { ramp(it, 1.0, 1.4, 0.7) }
        assertTrue("$deg", deg in 21f..24f)
    }

    @Test
    fun fermeNonCambiaNiente() {
        run(0.0, 6.0) { 0.9 + 0.03 * Math.sin(it * 9) }
        assertEquals(40f, deg, 0f)
        assertTrue(f.paired && !f.busy("a"))
    }

    /** Chiudere un pugno solo serve a spostare la mano senza muovere il puntatore. */
    @Test
    fun unPugnoSoloNonConta() {
        run(0.0, 4.0, shutB = { false }) { ramp(it, 1.0, 0.8, 1.6) }
        assertEquals(40f, deg, 0f)
        // e nemmeno se l'altra mano era chiusa e ferma da un pezzo
        f.reset()
        run(0.0, 8.0, shutB = { it > 5.0 }) { ramp(it, 6.0, 0.8, 1.6) }
        assertEquals(40f, deg, 0f)
    }

    @Test
    fun chiTrascinaNonZooma() {
        run(0.0, 4.0, free = false) { ramp(it, 1.0, 0.8, 1.6) }
        assertEquals(40f, deg, 0f)
    }

    /** Dopo aver tirato, la mano rimasta chiusa resta impegnata finché non si riapre: se no aprirebbe il menu. */
    @Test
    fun finitoRestaImpegnataFinoAllApertura() {
        run(0.0, 4.0, shutB = { it < 3.0 }) { ramp(it, 1.0, 0.8, 1.4) }
        val end = deg
        assertTrue(!f.live && f.busy("a") && !f.busy("b"))
        run(4.0, 5.0, shutA = { false }, shutB = { false }) { 0.5 }
        assertTrue(!f.busy("a"))
        assertEquals(end, deg, 0f)
    }

    @Test
    fun manoPersaLasciaLaPresa() {
        run(0.0, 3.0) { ramp(it, 1.0, 0.8, 1.4) }
        f.drop("a")
        assertTrue(!f.live)
        assertNull(f.step("b", true, 2f, 0f, 5_000_000_000L, true, deg))
    }
}
