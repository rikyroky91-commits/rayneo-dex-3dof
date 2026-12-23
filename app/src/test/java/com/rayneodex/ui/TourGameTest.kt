package com.rayneodex.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ogni esercizio riesce col gesto giusto, e solo con quello. */
class TourGameTest {
    private fun TourGame.goTo(px: Float, py: Float) = move(px - x, py - y)

    @Test
    fun nessunoRiescePerCaso() {
        for (l in Lesson.entries) {
            val g = TourGame(l)
            assertFalse("$l", g.done)
            g.click() // un tocco dov'è la freccia all'inizio
            assertFalse("$l", g.done)
        }
    }

    @Test
    fun muoviEClicca() {
        val m = TourGame(Lesson.MOVE)
        m.goTo(TourGame.DOT_X, TourGame.DOT_Y)
        assertTrue(m.done)
        val c = TourGame(Lesson.CLICK)
        c.click()
        assertEquals(1, c.misses)
        c.goTo(TourGame.CX, TourGame.CY)
        assertFalse(c.done)
        c.click()
        assertTrue(c.done)
    }

    @Test
    fun trascina() {
        val g = TourGame(Lesson.DRAG)
        g.goTo(TourGame.CARD_X, TourGame.CARD_Y)
        g.press()
        assertTrue(g.grabbed)
        g.move(200f, 0f)
        g.release() // lasciata a metà strada: torna indietro
        assertFalse(g.done)
        assertEquals(TourGame.CARD_X, g.cardX, 0f)
        g.goTo(TourGame.CARD_X, TourGame.CARD_Y)
        g.press()
        g.goTo(TourGame.ZONE_X, TourGame.ZONE_Y)
        assertFalse(g.done) // il dito è ancora giù
        g.release()
        assertTrue(g.done)
        // muovere senza aver preso la scheda non la sposta
        val h = TourGame(Lesson.DRAG)
        h.press()
        h.goTo(TourGame.ZONE_X, TourGame.ZONE_Y)
        h.release()
        assertFalse(h.done)
        assertEquals(TourGame.CARD_X, h.cardX, 0f)
    }

    @Test
    fun scorriEAvvicina() {
        val s = TourGame(Lesson.SCROLL)
        s.scroll(500f) // verso il basso: si è già in cima
        assertEquals(0f, s.scrolled, 0f)
        repeat(10) { s.scroll(-100f) }
        assertTrue(s.done)
        val z = TourGame(Lesson.SCREENS)
        z.zoomBy(0.8f)
        assertFalse(z.done)
        repeat(8) { z.zoomBy(1.1f) }
        assertTrue(z.done)
    }

    @Test
    fun gestiSenzaMira() {
        assertTrue(TourGame(Lesson.RIGHT).apply { hold(); menu(); assertFalse(done); rightClick() }.done)
        assertTrue(TourGame(Lesson.RECENTER).apply { rightClick(); assertFalse(done); hold() }.done)
        assertTrue(TourGame(Lesson.MENU).apply { rightClick(); assertFalse(done); menu() }.done)
    }

    @Test
    fun laFrecciaRestaDentro() {
        val g = TourGame(Lesson.CLICK)
        g.move(-9999f, 9999f)
        assertEquals(0f, g.x, 0f)
        assertEquals(TourGame.H - 1, g.y, 0f)
    }
}
