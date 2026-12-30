package com.rayneodex.render

import com.rayneodex.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GamutTest {
    private fun apply(m: FloatArray, c: FloatArray) = FloatArray(3) { r -> (0..2).sumOf { (m[it * 3 + r] * c[it]).toDouble() }.toFloat() }

    @Test
    fun grigiEBiancoNonCambiano() {
        for (m in listOf(Gamut.PANEL, Gamut.WIDE, Gamut.of(Prefs.COLORS_HDR, true)!!)) for (g in listOf(1f, 0.5f, 0.02f))
            for (x in apply(m, floatArrayOf(g, g, g))) assertEquals(g, x, 0.001f * g)
    }

    /** Il rosso puro del telefono, sul pannello, deve tornare quello di sRGB: meno rosso e un filo di verde. */
    @Test
    fun ilRossoTornaQuelloDelTelefono() {
        val r = apply(Gamut.PANEL, floatArrayOf(1f, 0f, 0f))
        assertTrue(r.toList().toString(), r[0] in 0.75f..0.8f && r[1] in 0.02f..0.05f && r[2] in 0f..0.03f)
    }

    @Test
    fun ogniModoHaLaSua() {
        assertTrue(Gamut.of(0, false) === Gamut.PANEL)
        assertTrue(Gamut.of(Prefs.COLORS_VIVID, false) === Gamut.PANEL)
        // chiesto l'HDR ma il collegamento non ci è andato: vale il pannello
        assertTrue(Gamut.of(Prefs.COLORS_HDR, false) === Gamut.PANEL)
        assertNull(Gamut.of(Prefs.COLORS_RAW, false))
        assertNull(Gamut.of(Prefs.COLORS_HDR_FULL, true))
    }
}
