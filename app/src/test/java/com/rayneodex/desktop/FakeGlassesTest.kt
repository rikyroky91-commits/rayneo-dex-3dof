package com.rayneodex.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeGlassesTest {
    @Test
    fun leggeLaModalita() {
        val m = FakeGlasses.parse(" 3840x1080@120 ")!!
        assertEquals(listOf(3840, 1080, 120), listOf(m.width, m.height, m.hz))
        for (bad in listOf("no", "", "1920x1080", "1920x1080@0", "9999x1080@60", "1920x1080@999")) assertNull(bad, FakeGlasses.parse(bad))
    }

    @Test
    fun contaISalti() {
        val b = FakeGlasses.Beat()
        val p = 16_666_667L
        var t = 1L
        var line: String? = null
        var i = 0
        while (line == null) {
            line = b.frame(t)
            t += if (++i % 50 == 0) 2 * p else p
        }
        assertTrue(line, line.contains(" 5 salti su ") || line.contains(" 6 salti su "))
        assertTrue(line, line.endsWith("33 ms"))
    }
}
