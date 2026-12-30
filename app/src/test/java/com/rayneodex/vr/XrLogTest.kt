package com.rayneodex.vr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XrLogTest {
    private val ms = 1_000_000L
    private val out = FloatArray(9)
    private fun head(i: Int) = FloatArray(9) { i.toFloat() }

    @Test
    fun iColoriDiventanoNumeri() {
        for (id in 0..63) {
            val c = listOf(id and 3, id shr 2 and 3, id shr 4 and 3).map { it * 85 }
            assertEquals(id, XrLog.bits(c[0], c[1], c[2]))
            assertEquals(id, XrLog.bits((c[0] + 9).coerceAtMost(255), (c[1] - 9).coerceAtLeast(0), c[2]))
        }
        assertEquals(-1, XrLog.bits(128, 0, 0))
    }

    /** L'immagine arriva tre fotogrammi dopo: si deve raddrizzare con la testa di allora, non con l'ultima. */
    @Test
    fun ilRitardoSiMisura() {
        val l = XrLog()
        assertFalse(l.pick(0, out))
        for (i in 0 until 200) {
            val t = 1000 * ms + i * 16_667_000L
            l.add(i, t, head(i))
            if (i >= 3) {
                val shown = t + 2 * ms // arriva poco dopo che la pagina ha già chiesto la testa nuova
                l.seen((i - 3) and 63, shown)
                if (l.settled) { assertTrue(l.pick(shown, out)); assertEquals((i - 3).toFloat(), out[0], 0f) }
            }
        }
        assertEquals(52.0, l.lag / 1e6, 0.1)
    }

    @Test
    fun unNumeroVecchioNonConta() {
        val l = XrLog()
        l.add(5, 0, head(5))
        l.seen(5, 900 * ms)
        l.seen(7, 20 * ms)
        assertEquals(40 * ms, l.lag)
    }
}
