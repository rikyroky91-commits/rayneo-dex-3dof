package com.rayneodex

import com.rayneodex.desktop.Place
import com.rayneodex.desktop.ScreenButtons
import com.rayneodex.desktop.StickyEdge
import com.rayneodex.shizuku.VolumeKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenButtonsTest {
    private val all = listOf(Place.CENTER) + Place.EXTRA
    private fun configs() = (0..4).map { all.take(it + 1) }

    @Test
    fun siAggiungeFincheCeUnLatoLiberoESiTogliSoloSeCenSonoPiuDiUno() {
        fun actions(p: List<Place>) = ScreenButtons.layout(p, Place.CENTER, false, null).map { it.action }
        assertEquals(listOf(ScreenButtons.Pick(false)), actions(all.take(1)))
        assertEquals(listOf(ScreenButtons.Pick(false), ScreenButtons.Remove(null)), actions(all.take(2)))
        assertEquals(listOf(ScreenButtons.Remove(null)), actions(all))
    }

    @Test
    fun daUnoSchermoAggiuntoSiTogliQuello() {
        val b = ScreenButtons.layout(all, Place.UP, false, null).single()
        assertEquals(ScreenButtons.Remove(Place.UP), b.action)
    }

    @Test
    fun laSceltaOffreSoloILatiLiberi() {
        for (r in listOf(false, true)) {
            val b = ScreenButtons.layout(listOf(Place.CENTER, Place.UP), Place.CENTER, r, ScreenButtons.Pick(r))
            assertEquals(listOf(Place.RIGHT, Place.LEFT, Place.DOWN), b.mapNotNull { (it.action as? ScreenButtons.Add)?.place })
            assertEquals(1, b.count { it.action == ScreenButtons.Cancel })
        }
    }

    @Test
    fun recentiHomeIndietroEAppRestanoLiberiENienteSiSovrappone() {
        for (p in configs()) for (r in listOf(false, true)) for (k in listOf(null, ScreenButtons.Pick(r))) {
            val list = ScreenButtons.layout(p, Place.CENTER, r, k)
            for ((i, b) in list.withIndex()) {
                for (x in listOf(54f, 104f, 154f, 830f)) assertTrue(!b.contains(x, 1052f)) // Recenti, Home, Indietro, cerca
                assertTrue(!b.contains(1826f, 74f)) // menu ⋮ di Recenti
                for (o in list.drop(i + 1)) {
                    assertTrue(b.x + b.w <= o.x || o.x + o.w <= b.x || b.y + b.h <= o.y || o.y + o.h <= b.y)
                }
            }
        }
    }

    /** Con le icone grandi (1600x900) barra e pulsanti di Samsung restano alla stessa distanza dai bordi. */
    @Test
    fun conLeIconeGrandiIPulsantiSeguonoIBordi() {
        for (p in configs()) for (r in listOf(false, true)) for (k in listOf(null, ScreenButtons.Pick(r))) {
            val full = ScreenButtons.layout(p, Place.CENTER, r, k, 1920, 1080, 240)
            val large = ScreenButtons.layout(p, Place.CENTER, r, k, 1600, 900, 240)
            assertEquals(full.map { it.action }, large.map { it.action })
            for ((a, b) in full.zip(large)) {
                if (a.y > 900) { // barra: dal basso, a sinistra, prima della lente di ricerca
                    assertEquals(1080 - a.y, 900 - b.y)
                    assertTrue(b.x >= 190 && b.x + b.w <= 650)
                }
                else assertEquals(1920 - a.x, 1600 - b.x) // Recenti: da destra
                assertTrue(b.x + b.w <= 1600 && b.y + b.h <= 900)
            }
        }
    }

    /** Misurato a 1600x900 con i DPI al 125%: «＋ Desktop» va da 1190 a 1408 e da 19 a 103, il menu ⋮ parte da 1442. */
    @Test
    fun inRecentiSegueIDpi() {
        for (p in configs()) for (k in listOf(null, ScreenButtons.Pick(true))) {
            val list = ScreenButtons.layout(p, Place.CENTER, true, k, 1600, 900, 300)
            assertEquals(1, list.count { it.contains(1190f, 19f) && it.contains(1408f, 103f) })
            assertTrue(list.none { it.contains(1442f, 61f) })
        }
    }

    @Test
    fun inRecentiCopreIlPulsanteDesktopDiSamsung() {
        for (p in configs()) for (k in listOf(null, ScreenButtons.Pick(true))) {
            val hits = ScreenButtons.layout(p, Place.CENTER, true, k).filter { it.contains(1580f, 41f) && it.contains(1755f, 107f) }
            assertEquals(1, hits.size)
        }
    }

    /** Uno schermo sopra non deve coprire quello centrale, nemmeno agli angoli, che da curvo sono i punti più vicini. */
    @Test
    fun gliSchermiSopraNonToccanoQuelloCentrale() {
        val aspect = 16.0 / 9
        for (deg in listOf(12f, 40f, 60f, 100f)) for (curved in listOf(false, true)) {
            val step = Math.toRadians(Place.stepY(deg, curved, aspect.toFloat()).toDouble())
            val half = Math.toRadians(deg / 2.0)
            val h = if (curved) half / aspect else Math.tan(half) / aspect
            for (a in listOf(0.0, half / 2, half)) {
                val z = if (curved) Math.cos(a) else 1.0 // profondità del bordo a quell'altezza dello schermo
                val top = Math.atan2(h, z)
                val bottomOfUpper = step + Math.atan2(-h, z)
                assertTrue("$deg $curved $a", bottomOfUpper > top)
            }
        }
    }

    @Test
    fun ilBordoTrattieneIlCursoreFinoAChiInsiste() {
        val e = StickyEdge(150f)
        assertEquals(0, e.push(1112f, 1080f)) // 33 px oltre: resta sulla barra
        assertEquals(0, e.push(900f, 1080f)) // rientrato: si ricomincia
        repeat(4) { assertEquals(0, e.push(1109f, 1080f)) } // 4 x 30
        assertEquals(-1, e.push(1109f, 1080f))
        assertEquals(0, e.push(-100f, 1080f))
        assertEquals(1, e.push(-60f, 1080f))
    }

    @Test
    fun postiSalvati() {
        assertEquals(listOf(Place.UP, Place.RIGHT), Place.parse("UP,RIGHT,CENTER,boh,UP"))
        assertEquals(emptyList<Place>(), Place.parse(""))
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
