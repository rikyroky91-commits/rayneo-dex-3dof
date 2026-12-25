package com.rayneodex.desktop

import com.rayneodex.shizuku.HidPad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class TouchPadTest {
    private val p = TouchPad(2.14f)
    private fun on(vararg b: Int) = b.fold(0) { a, i -> a or (1 shl i) }

    @Test
    fun laLevettaNasceDoveSiAppoggiaIlPollice() {
        p.down(1, 0.5f, 0.45f, 0)
        assertEquals(0f, p.sticks[0], 0f)
        p.move(1, 0.5f + TouchPad.STICK / 2, 0.45f)
        assertEquals(0.5f, p.sticks[0], 0.01f)
        // tirata molto oltre, l'origine segue: basta tornare indietro di una corsa per averla al centro
        p.move(1, 0.95f, 0.45f); assertEquals(1f, p.sticks[0], 0.01f)
        p.move(1, 0.95f - TouchPad.STICK, 0.45f); assertEquals(0f, p.sticks[0], 0.01f)
        // l'altra mano intanto fa altro
        p.down(2, p.faces[0].x, p.faces[0].y, 10); p.down(3, 2.1f, 0.05f, 12)
        assertEquals(on(HidPad.A), p.buttons); assertEquals(1f, p.sticks[5], 0f)
        p.up(1, 20); p.up(2, 21); p.up(3, 22)
        assertTrue(p.sticks.all { it == 0f }); assertEquals(0, p.buttons)
    }

    @Test
    fun dueTocchiPremonoLaLevetta() {
        p.down(1, 0.4f, 0.5f, 1000); p.up(1, 1080)
        p.down(1, 0.41f, 0.5f, 1200); assertEquals(on(HidPad.L3), p.buttons)
        p.up(1, 1300); assertEquals(0, p.buttons)
        p.down(1, 0.4f, 0.5f, 1400); assertEquals("il terzo tocco non vale", 0, p.buttons); p.up(1, 1450)
        // riappoggiando il pollice subito dopo una corsa no
        p.down(1, 0.4f, 0.5f, 5000); p.move(1, 0.55f, 0.5f); p.up(1, 5600)
        p.down(1, 0.4f, 0.5f, 5700); assertEquals(0, p.buttons)
    }

    @Test
    fun ilPolliceRotolaDaUnPulsanteAllAltro() {
        val a = p.faces[0]; val b = p.faces[1]
        p.down(1, a.x, a.y, 0); assertEquals(on(HidPad.A), p.buttons)
        p.move(1, (a.x + b.x) / 2, (a.y + b.y) / 2); assertEquals(on(HidPad.A, HidPad.B), p.buttons)
        p.move(1, b.x, b.y); assertEquals(on(HidPad.B), p.buttons)
    }

    @Test
    fun laCroceHaOttoDirezioniEIComandiNonSiCoprono() {
        p.down(1, p.hatX, p.hatY - 0.1f, 0); assertEquals(0 to -1, p.crossX to p.crossY)
        p.move(1, p.hatX + 0.08f, p.hatY - 0.08f); assertEquals(1 to -1, p.crossX to p.crossY)
        p.move(1, p.hatX, p.hatY); assertEquals(0 to 0, p.crossX to p.crossY)
        for (w in listOf(2.0f, 2.14f, 2.3f)) {
            val t = TouchPad(w)
            for ((i, k) in t.faces.withIndex()) {
                assertTrue(k.x + k.r <= w && k.y + k.r <= 1f)
                for (o in t.faces.drop(i + 1)) assertTrue(hypot(k.x - o.x, k.y - o.y) > k.r + o.r)
                // la levetta destra a riposo sta fuori dai pulsanti
                assertTrue("${k.name} $w", hypot(k.x - t.restRight[0], k.y - t.restRight[1]) > k.r * 1.45f)
            }
            t.down(9, t.restLeft[0], t.restLeft[1], 0); assertTrue("sinistra a $w", t.stick(false) != null)
            t.down(8, t.restRight[0], t.restRight[1], 0); assertTrue("destra a $w", t.stick(true) != null)
        }
    }

    @Test
    fun ilGiroscopioMuoveLaVisuale() {
        val o = FloatArray(6)
        p.aimed(0.5f, 0.5f, 1f, o); assertEquals("mano ferma", 0f, o[2], 0f)
        p.aimed(10f, 0f, 1f, o); assertTrue("oltre la soglia dei giochi: ${o[2]}", o[2] in 0.15f..0.3f); assertEquals(0f, o[3], 0f)
        p.aimed(0f, 30f, 1f, o); assertTrue("su = levetta in su", o[3] < -0.2f)
        p.aimed(900f, 0f, 1f, o); assertEquals(1f, o[2], 0f)
    }
}
