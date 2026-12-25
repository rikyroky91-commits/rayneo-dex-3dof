package com.rayneodex.shizuku

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class UhidTest {
    private fun at(b: ByteArray, i: Int) = ByteBuffer.wrap(b).order(ByteOrder.nativeOrder()).apply { position(i) }
    private fun text(b: ByteArray, from: Int, max: Int) = String(b, from, max).substringBefore('\u0000')

    @Test fun createFollowsTheKernelLayout() {
        val d = byteArrayOf(5, 1, 9, 6)
        val b = Uhid.create(HidId(3, 0x046D, 0xC31C, "Real Dex Tastiera"), "realdex-tasti0", d)
        assertEquals(280 + 4, b.size)
        assertEquals(11, at(b, 0).int)
        assertEquals("Real Dex Tastiera", text(b, 4, 128))
        assertEquals("realdex-tasti0", text(b, 132, 64))
        assertEquals(4, at(b, 260).short.toInt())
        assertEquals(3, at(b, 262).short.toInt())
        assertEquals(0x046D, at(b, 264).int)
        assertEquals(0xC31C, at(b, 268).int)
        assertArrayEquals(d, b.copyOfRange(280, 284))
    }

    @Test fun longNamesAreCutBetweenCharacters() {
        val b = Uhid.create(HidId(3, 1, 1, "a" + "è".repeat(100)), "p", ByteArray(1))
        val name = text(b, 4, 128)
        assertTrue(name.toByteArray().size <= 127)
        assertTrue(name.drop(1).all { it == 'è' })
    }

    @Test fun inputCarriesSizeAndReport() {
        val b = Uhid.input(byteArrayOf(1, 2, 3))
        assertEquals(12, at(b, 0).int)
        assertEquals(3, at(b, 4).short.toInt())
        assertArrayEquals(byteArrayOf(1, 2, 3), b.copyOfRange(6, 9))
    }

    /** Bit di un rapporto secondo il suo descrittore: se non tornano, il kernel scarta il dispositivo o legge male i tasti. */
    private fun bits(descriptor: ByteArray, output: Boolean = false): Map<Int, Int> {
        var size = 0; var count = 0; var id = 0; var i = 0
        val out = HashMap<Int, Int>()
        while (i < descriptor.size) {
            val h = descriptor[i].toInt() and 0xff
            val n = (h and 3).let { if (it == 3) 4 else it }
            var v = 0
            for (k in 0 until n) v = v or ((descriptor[i + 1 + k].toInt() and 0xff) shl (8 * k))
            when (h and 0xfc) {
                0x74 -> size = v
                0x94 -> count = v
                0x84 -> id = v
                0x80 -> if (!output) out.merge(id, size * count, Int::plus)
                0x90 -> if (output) out.merge(id, size * count, Int::plus)
            }
            i += 1 + n
        }
        return out
    }

    @Test fun reportsMatchTheirDescriptors() {
        val k = HidKeyboard()
        val kb = bits(HidKeyboard.DESCRIPTOR)
        assertEquals(kb[1], (k.key(30, true)!!.size - 1) * 8)
        assertEquals(kb[2], (k.key(163, true)!!.size - 1) * 8)
        assertEquals(bits(HidMouse.DESCRIPTOR)[0], HidMouse.report(0, 0, 0, 0, 0).size * 8)
        assertEquals(bits(HidPad.DESCRIPTOR)[0], HidPad.report(0f, 0f, 0f, 0f, 0f, 0f, 0, 0, 0).size * 8)
    }

    @Test fun keyboardHoldsManyKeysTogether() {
        val k = HidKeyboard()
        k.key(29, true) // Ctrl
        k.key(42, true) // Maiusc
        val r = k.key(30, true)!! // A
        assertEquals(1, r[0].toInt())
        assertEquals(0b11, r[1].toInt())
        assertEquals(1 shl 4, r[2].toInt())
        val up = k.key(30, false)!!
        assertEquals(0, up[2].toInt())
        assertEquals(0b11, up[1].toInt())
    }

    @Test fun keyboardMediaAndUnknownKeys() {
        val k = HidKeyboard()
        assertArrayEquals(byteArrayOf(2, 0xB5.toByte(), 0), k.key(163, true))
        assertArrayEquals(byteArrayOf(2, 0, 0), k.key(163, false))
        assertNull(k.key(0x2ff, true))
    }

    @Test fun everyUsageFitsTheMapAndIsUsedOnce() {
        val u = HidKeyboard.USAGE.values
        assertEquals(u.size, u.toSet().size)
        assertTrue(u.all { it in 0x04..0xDF || it in 0xE0..0xE7 })
        // le lettere, le cifre e la fila sopra di una tastiera normale ci sono tutte
        for (c in (1..14) + (15..28) + (30..41) + (43..53) + 57 + 58 + (59..68) + 87 + 88) assertTrue("manca $c", HidKeyboard().knows(c))
    }

    @Test fun mouseKeepsNegativeMovesAndFractions() {
        val r = HidMouse.report(0b101, -300, 2, -1, 0)
        assertEquals(0b101, r[0].toInt())
        assertEquals(-300, at(r, 1).short.toInt())
        assertEquals(2, at(r, 3).short.toInt())
        assertEquals(-1, r[5].toInt())
        val s = HidMouse.Steps()
        var x = 0
        repeat(100) { s.add(0.3f, -0.3f); x += s.x }
        assertEquals(30, x)
    }

    @Test fun padSticksTriggersAndHat() {
        val r = HidPad.report(-1f, 1f, 0f, 0f, 1f, 0.5f, (1 shl HidPad.A) or (1 shl HidPad.R3), 1, -1)
        assertEquals(0, at(r, 0).short.toInt())
        assertEquals(65535, at(r, 2).short.toInt() and 0xffff)
        assertEquals(255, r[8].toInt() and 0xff)
        assertEquals(128, r[9].toInt() and 0xff)
        assertEquals(1, r[10].toInt())
        assertEquals(1 shl 6, r[11].toInt())
        assertEquals(2, r[12].toInt())
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8), listOf(0 to -1, 1 to -1, 1 to 0, 1 to 1, 0 to 1, -1 to 1, -1 to 0, -1 to -1).map { HidPad.hat(it.first, it.second) })
    }
}
