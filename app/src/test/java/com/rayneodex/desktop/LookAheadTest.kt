package com.rayneodex.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LookAheadTest {
    /** Ritorna quando si ricentra (ms) e con che altezza dello sguardo. */
    private fun play(patient: Boolean, pitch: (Long) -> Float): Pair<Long, Float> {
        val c = LookAhead.Calm(patient)
        var t = 0L
        while (true) { if (c.ready(t + 5000, 0f, pitch(t))) return t to pitch(t); t += 50 }
    }

    /** «Ricentra» sta in fondo al menu: si legge il messaggio ancora in basso, poi si alza la testa. */
    @Test
    fun aspettaCheLaTestaSiRialzi() {
        val (t, p) = play(true) { if (it < 1200) -9.7f else if (it < 1700) -9.7f + (it - 1200) / 500f * 9.7f else 0f }
        assertEquals(0f, p, 0.1f)
        assertTrue("$t", t in 2000..2600)
    }

    @Test
    fun seGuardaGiaDrittoNonAspettaPerSempre() {
        assertEquals(3000L, play(true) { 0f }.first)
        assertTrue(play(false) { 0f }.first <= 600)
        // testa che non si ferma mai
        assertTrue(play(true) { if (it / 200 % 2 == 0L) 2f else -2f }.first <= 6000)
    }
}
