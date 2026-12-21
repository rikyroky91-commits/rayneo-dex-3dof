package com.rayneodex

import com.rayneodex.desktop.ScreenButtons
import com.rayneodex.shizuku.VolumeKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenButtonsTest {
    @Test
    fun aggiungeFinoAlMassimoETogliSoloSeCenSonoPiuDiUno() {
        assertEquals(listOf(1), ScreenButtons.layout(1, false).map { it.delta })
        assertEquals(listOf(1, -1), ScreenButtons.layout(2, false).map { it.delta })
        assertEquals(listOf(-1), ScreenButtons.layout(3, false).map { it.delta })
    }

    @Test
    fun recentiHomeIndietroRestanoLiberi() {
        for (n in 1..3) for (r in listOf(false, true)) for (b in ScreenButtons.layout(n, r)) {
            for (x in listOf(54f, 104f, 154f)) assertTrue(!b.contains(x, 1052f)) // Recenti, Home, Indietro
            assertTrue(!b.contains(1826f, 74f)) // menu ⋮ di Recenti
        }
    }

    @Test
    fun inRecentiCopreIlPulsanteDesktopDiSamsung() {
        val b = ScreenButtons.layout(1, true).last()
        assertTrue(b.contains(1580f, 41f) && b.contains(1755f, 107f))
    }

    @Test
    fun trovaITastiVolume() {
        val text = """
            add device 1: /dev/input/event1
              name:     "power-keys"
                KEY (0001): KEY_VOLUMEDOWN        KEY_POWER
            add device 2: /dev/input/event4
              name:     "sec_touchscreen"
                KEY (0001): BTN_TOUCH
            add device 3: /dev/input/event0
                KEY (0001): KEY_VOLUMEUP
        """.trimIndent()
        assertEquals(listOf("/dev/input/event1", "/dev/input/event0"), VolumeKeys.devices(text))
    }
}
