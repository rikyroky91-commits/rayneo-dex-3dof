package com.rayneodex.ui

import com.rayneodex.BuildConfig
import com.rayneodex.desktop.Desk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PhoneTest {
    /** Sui Samsung resta DeX: la scrivania dell'app non deve partire mai. */
    @Test
    fun samsung() {
        assertTrue(Phone.isDex("samsung"))
        assertTrue(Phone.isDex("Samsung"))
        for (m in listOf("Google", "Xiaomi", "OnePlus", "motorola", "", null)) assertFalse(Phone.isDex(m))
    }

    /** Ogni ingresso nella scrivania controlla prima il telefono. */
    @Test
    fun soloSenzaDex() {
        val desk = File("src/main/java/com/rayneodex/desktop/Desk.kt").readText()
        for (f in listOf("fun prepare(", "fun open(", "fun check(")) assertTrue(f, "Phone.dex" in desk.substringAfter(f).lineSequence().take(3).joinToString())
        assertTrue("!Phone.dex" in desk.substringAfter("fun isDesk(").lineSequence().first())
        assertTrue("if (!Phone.dex) DesktopWindows.context" in File("src/main/java/com/rayneodex/desktop/DesktopSession.kt").readText())
    }

    @Test
    fun appPreferite() {
        val installed = setOf("a", "b", "c", "d")
        assertEquals(listOf("c", "a", "b"), Desk.favourites(listOf("c", "x", ""), listOf("a", "c", "b", "d"), installed, 3))
        assertTrue(BuildConfig.APPLICATION_ID.isNotEmpty())
    }
}
