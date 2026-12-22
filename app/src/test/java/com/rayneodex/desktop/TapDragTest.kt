package com.rayneodex.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TapDragTest {
    private val log = StringBuilder()
    private val t = TapDrag({ log.append("giu ") }, { log.append("su ") }, { log.append("clic ") })

    private fun check(expected: String) = assertEquals(expected, log.toString().trim())

    @Test
    fun toccoSingolo() {
        t.tap()
        check("giu")
        t.timeout()
        check("giu su")
        t.timeout()
        check("giu su")
    }

    /** Il punto della correzione: una pressione sola, nessun clic prima. */
    @Test
    fun trascina() {
        t.tap()
        assertTrue(t.down(near = true))
        t.timeout() // il tempo scade col dito giù: si continua a trascinare
        check("giu")
        assertTrue(t.up(quick = false))
        check("giu su")
    }

    @Test
    fun doppioClic() {
        t.tap()
        t.down(near = true)
        t.up(quick = true)
        check("giu su clic")
    }

    @Test
    fun toccoLontano() {
        t.tap()
        assertFalse(t.down(near = false))
        check("giu su")
        assertFalse(t.up(quick = true))
        check("giu su")
    }

    @Test
    fun altroGestoRilascia() {
        t.tap()
        t.down(near = true)
        t.finish() // secondo dito
        assertFalse(t.up(quick = false))
        check("giu su")
        t.tap()
        t.tap() // due tocchi di fila non lasciano il tasto giù
        t.timeout()
        check("giu su giu su giu su")
    }
}
