package com.rayneodex.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RingKeysTest {
    private val did = ArrayList<String>()
    private var turned = 0f
    private var aside = 0f
    private val ring = RingKeys(1000, 2000, object : RingKeys.Out {
        override fun wheel(v: Float, h: Float) { turned += v; aside += h }
        override fun click() { did += "clic" }
        override fun act(a: PcAct) { did += a.name }
    })

    private fun at(x: Int, y: Int) { ring.abs(0x35, x); ring.abs(0x36, y); ring.sync() }

    @Test
    fun toccoEStrisciata() {
        ring.abs(0x39, 7); at(500, 1000); at(503, 1004); ring.abs(0x39, -1); ring.sync()
        assertEquals(listOf("clic"), did)
        assertEquals(0f, turned, 0f)
        // un altro tocco, lontano dal primo: il salto non conta come strisciata
        ring.abs(0x39, 8); at(100, 200); ring.abs(0x39, -1)
        assertEquals(2, did.size)
        ring.abs(0x39, 9); for (i in 0..10) at(500, 1500 - i * 100); ring.abs(0x39, -1)
        assertEquals("nessun clic strisciando", 2, did.size)
        assertEquals("dito in su = pagina in giù", -4f, turned, 0.5f)
        assertEquals(0f, aside, 0.01f)
    }

    @Test
    fun tastiEUnSoloTocco() {
        assertTrue(ring.key(158, true)); ring.key(158, false); ring.key(115, true)
        assertEquals(listOf("BACK", "LOUDER"), did)
        assertFalse(ring.key(500, true))
        // chi manda sia la traccia sia BTN_TOUCH non deve cliccare due volte
        ring.key(0x14a, true); ring.abs(0x39, 1); at(5, 5); ring.abs(0x39, -1); ring.key(0x14a, false)
        assertEquals(1, did.count { it == "clic" })
    }
}
