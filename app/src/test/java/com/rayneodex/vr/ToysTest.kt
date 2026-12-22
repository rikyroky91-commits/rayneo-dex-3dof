package com.rayneodex.vr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

class ToysTest {
    private val file = listOf("src/main/assets/stanza/stanza.bin", "app/src/main/assets/stanza/stanza.bin").map(::File).first { it.exists() }
    private val mesh = RoomMesh.read(ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN))
    private fun toys() = Toys(mesh.solids, mesh.shapes)
    private fun Toys.run(seconds: Float) = repeat((seconds * 60).toInt()) { step(1f / 60) }
    private fun yaw(o: Toys.Toy) = Math.toDegrees(atan2(o.pos[0], -o.pos[2]).toDouble()).toFloat()
    private fun pitch(o: Toys.Toy) = Math.toDegrees(atan2(o.pos[1], hypot(o.pos[0], o.pos[2])).toDouble()).toFloat()

    /** Prende un oggetto e lo muove di tanti gradi al secondo prima di aprire la mano. */
    private fun fling(t: Toys, o: Toys.Toy, toYaw: Float, upPerS: Float) {
        assertTrue(t.grab("a", o, 0.4f, 0))
        var now = 0L
        repeat(60) { t.carry("a", toYaw, -18f, 0.4f, 1, now); t.step(1f / 60); now += 16_666_667 }
        for (i in 1..9) { t.carry("a", toYaw, -18f + upPerS * i / 60, 0.4f, 1, now); t.step(1f / 60); now += 16_666_667 }
        t.release("a", now)
    }

    @Test fun ilFileDellaStanzaSiLegge() {
        assertEquals(6, mesh.groups.size)
        assertEquals(5, mesh.shapes.size)
        assertTrue(mesh.vertices > 10_000 && mesh.indices % 3 == 0)
        assertTrue(mesh.materials.size <= 96 * 4)
        assertTrue(mesh.solids.size > 10)
    }

    @Test fun sulTavolinoStannoFermi() {
        val t = toys()
        for (o in t.toys) o.resting = false
        t.run(3f)
        for (o in t.toys) {
            assertTrue("oggetto ${o.index} fermo", o.resting)
            assertTrue("oggetto ${o.index} al suo posto", hypot(o.pos[0] - o.home[0], o.pos[2] - o.home[2]) < 0.02f && abs(o.pos[1] - o.home[1]) < 0.01f)
        }
    }

    @Test fun siPrendeQuelloIndicato() {
        val t = toys()
        for (o in t.toys) assertEquals(o.index, t.aim(yaw(o), pitch(o))?.index)
        assertNull(t.aim(0f, 0f)) // lo schermo
        val can = t.toys[Toys.CAN]
        assertTrue(t.grab("a", can, 0.4f, 0))
        assertFalse(t.grab("b", can, 0.4f, 0))
        assertFalse(t.aim(yaw(can), pitch(can)) === can)
        repeat(60) { t.carry("a", 5f, -10f, 0.4f, 1, it * 16_666_667L); t.step(1f / 60) }
        assertEquals(5f, yaw(can), 0.5f)
        assertEquals(-10f, pitch(can), 0.5f)
        assertEquals(0.62f, hypot(hypot(can.pos[0], can.pos[1]), can.pos[2]), 0.03f)
    }

    @Test fun lasciatoPianoCade() {
        val t = toys()
        val ball = t.toys[Toys.BALL]
        fling(t, ball, 0f, 0f)
        assertTrue(hypot(ball.vel[0], ball.vel[2]) < 0.2f)
        t.run(2f)
        assertTrue(ball.pos[1] < -0.5f)
    }

    @Test fun lanciatoVolaInAvanti() {
        val t = toys()
        val can = t.toys[Toys.CAN]
        fling(t, can, 0f, 150f)
        assertTrue("in avanti", can.vel[2] < -1.5f)
        assertTrue("verso l'alto", can.vel[1] > 0.5f)
        t.run(1.5f)
        assertTrue(can.pos[2] < -1.5f)
        assertNotNull(can)
    }

    @Test fun nessunoEsceDallaStanza() {
        for (speed in listOf(60f, 150f, 300f, 600f)) for (dir in listOf(-60f, -20f, 0f, 20f, 60f, 140f)) for (i in 0..4) {
            val t = toys()
            val o = t.toys[i]
            fling(t, o, dir, speed)
            repeat(240) {
                t.step(1f / 60)
                assertTrue("oggetto $i, $speed gradi/s verso $dir: ${o.pos.toList()}", abs(o.pos[0]) < 3.3f && o.pos[1] > -1.2f && o.pos[1] < 1.7f && o.pos[2] > -4f && o.pos[2] < 2.3f)
            }
        }
    }

    @Test fun versoIlCestoFaCanestroETornaSulTavolo() {
        val t = toys()
        var rang = 0
        t.onHit = { what, _ -> if (what == Toys.BASKET) rang++ }
        val ball = t.toys[Toys.BALL]
        fling(t, ball, 28f, 130f)
        t.run(3f)
        assertEquals("canestro, palla in ${ball.pos.toList()}", 1, t.score)
        assertEquals(1, rang)
        t.run(9f)
        assertTrue("tornata al suo posto", hypot(ball.pos[0] - ball.home[0], ball.pos[2] - ball.home[2]) < 0.05f)
    }

    @Test fun ferendosiSiRaddrizza() {
        val t = toys()
        val can = t.toys[Toys.CAN]
        can.resting = false
        Toys.turn(can.rot, floatArrayOf(1.4f, 0f, 0.6f), 1f)
        t.run(2f)
        assertTrue(can.rot[4] > 0.999f)
        assertTrue(can.resting)
    }
}
