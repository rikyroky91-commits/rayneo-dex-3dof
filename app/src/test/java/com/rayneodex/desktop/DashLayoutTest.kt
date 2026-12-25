package com.rayneodex.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DashLayoutTest {
    private val apps = List(DashLayout.PER_PAGE) { it }
    private fun at(b: Box, apps: List<Any?>? = null) = DashLayout.at(b.cx, b.cy, 7, 12, apps, 3, 9, 2, 15)

    @Test
    fun ogniBersaglioRispondeAlCentro() {
        for (i in 0 until 7) assertEquals(DashLayout.SECTION + i, at(DashLayout.section(i, 7)))
        for (i in 0 until 12) assertEquals(i, at(DashLayout.card(i)))
        for (i in 0 until 9) assertEquals(DashLayout.TOGGLE + i, at(DashLayout.toggle(i)))
        for (i in 0 until 2) assertEquals(DashLayout.SLIDE + i, at(DashLayout.slide(i)))
        for (i in 0 until 15) assertEquals(DashLayout.DOCK + i, at(DashLayout.dock(i, 15)))
        for (i in apps) assertEquals(DashLayout.APP + i, at(DashLayout.app(i), apps))
        assertEquals(DashLayout.PREV, at(DashLayout.prev, apps))
        assertEquals(DashLayout.NEXT, at(DashLayout.next, apps))
        assertEquals("posto vuoto", -1, at(DashLayout.app(3), listOf(1, 2, 3, null, 5)))
        assertEquals("tra un pannello e l'altro", -1, DashLayout.at(118f, 300f, 7, 12, apps, 3, 9, 2, 15))
    }

    @Test
    fun tuttoStaNelMenuENienteSiCopre() {
        val quick = List(9) { DashLayout.toggle(it) } + List(2) { DashLayout.slide(it) }
        val centre = List(18) { DashLayout.app(it) } + DashLayout.prev + DashLayout.next
        val dock = List(15) { DashLayout.dock(it, 15) }
        for (group in listOf(quick, centre, dock, List(12) { DashLayout.card(it) }, List(7) { DashLayout.section(it, 7) })) for ((i, a) in group.withIndex()) {
            assertTrue("$i esce", a.l >= 0 && a.t >= 0 && a.r <= DashLayout.W && a.b <= DashLayout.H)
            for (b in group.drop(i + 1)) assertTrue("$i coperto", a.r <= b.l + 0.01f || b.r <= a.l + 0.01f || a.b <= b.t + 0.01f || b.b <= a.t + 0.01f)
        }
        assertTrue(quick.all { it.r <= DashLayout.quick.r && it.b <= DashLayout.quick.b && it.l >= DashLayout.quick.l })
        assertTrue(centre.all { it.r <= DashLayout.main.r && it.b <= DashLayout.main.b && it.l >= DashLayout.main.l })
    }

    @Test
    fun ogniAppSiTrovaUnaVoltaSola() {
        for (n in listOf(0, 1, 11, 12, 13, 18, 30, 31, 97)) for (r in listOf(emptyList(), listOf(-1, -2))) {
            val all = List(n) { it }
            val pages = DashLayout.pages(n, r.size)
            val seen = (0 until pages).flatMap { DashLayout.slots(all, r, it) }.filterNotNull().filter { it >= 0 }
            assertEquals("$n app, ${r.size} recenti", all, seen)
            assertTrue((0 until pages).all { DashLayout.slots(all, r, it).size <= DashLayout.PER_PAGE })
        }
    }

    @Test
    fun laLevettaArrivaAiDueCapi() {
        val b = DashLayout.slide(0)
        assertEquals(0f, DashLayout.value(0, b.l + 5f), 0f)
        assertEquals(1f, DashLayout.value(0, b.r - 5f), 0f)
        assertEquals(0.5f, DashLayout.value(0, b.cx), 0.001f)
    }
}
