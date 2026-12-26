package com.rayneodex.hands

import com.rayneodex.desktop.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class HeadPointerTest {
    /** Da un punto dello schermo allo sguardo e ritorno: se non tornasse, il puntatore salterebbe quando la testa riprende il comando. */
    @Test
    fun versoUnPuntoERitorno() {
        val out = FloatArray(2)
        for (curved in listOf(true, false)) for (eye in listOf(floatArrayOf(0f, 0f, 0f), floatArrayOf(0.3f, -0.1f, -0.4f), floatArrayOf(-0.2f, 0.1f, 0.5f))) {
            val wall = HandAim.Wall(Place.entries.toList(), 36f, curved, 16f / 9)
            for (p in Place.entries) for (u in listOf(0.1f, 0.5f, 0.85f)) for (v in listOf(0.15f, 0.5f, 0.9f)) {
                HandAim.toward(p, u, v, eye, wall, out)
                val h = HandAim.hit(out[0], out[1], eye, wall)
                assertNotNull("$p $u $v", h)
                assertEquals("$p $curved", p, h!!.place)
                assertEquals("$p $u $v $curved", u, h.u, 0.002f)
                assertEquals("$p $u $v $curved", v, h.v, 0.002f)
            }
        }
    }

    @Test
    fun dopoIlMouseSiRiparteDaDovE() {
        val a = HeadAim(); val out = FloatArray(2)
        a.start(5f, -3f)
        a.follow(0f, 0f, 1_000_000_000L, out)
        assertEquals(5f, out[0], 0.01f); assertEquals(-3f, out[1], 0.01f)
        // testa ferma: il puntatore non scivola verso il centro
        for (i in 1..100) a.follow(0f, 0f, 1_000_000_000L + i * 16_000_000L, out)
        assertEquals(5f, out[0], 0.05f)
        // girandola lo scarto si consuma
        for (i in 1..200) a.follow(i * 0.15f, 0f, 2_600_000_000L + i * 16_000_000L, out)
        for (i in 1..60) a.follow(30f, 0f, 5_800_000_000L + i * 16_000_000L, out)
        assertEquals(30f, out[0], 0.5f)
    }
}
