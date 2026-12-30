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

    @Test fun laStanzaSiDisegnaDalPiuVicino() {
        val b = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val from = mesh.data + mesh.vertices * RoomMesh.STRIDE
        val before = IntArray(mesh.indices) { b.getInt(from + it * 4) }
        val after = mesh.nearFirst(b).map { it.toInt() and 0xFFFF }
        fun faces(l: List<Int>) = l.chunked(3).map { (x, y, z) -> (x.toLong() shl 32) or (y.toLong() shl 16) or z.toLong() }.sorted()
        // gli stessi triangoli, con lo stesso verso, in un altro ordine; gli oggetti al loro posto
        assertEquals(faces(before.toList()), faces(after))
        val (first, count) = mesh.groups[0]
        for (i in before.indices) if (i < first || i >= first + count) assertEquals(before[i], after[i])
        fun far(range: IntRange) = range.map { i -> (0..2).sumOf { k -> b.getShort(mesh.data + after[i] * RoomMesh.STRIDE + 2 * k).toDouble().let { it * it } } }.map(Math::sqrt).average()
        val tenth = count / 10
        val steps = (0..9).map { far(first + it * tenth until first + (it + 1) * tenth) }
        assertEquals(steps.sorted(), steps)
    }

    @Test fun leOmbreStannoTutteNellaSfera() {
        val t = toys()
        t.toys[1].pos[0] = 2f // uno è finito lontano
        val each = FloatArray(24); val all = FloatArray(4)
        t.shadows(each, all)
        for (o in t.toys) {
            val w = each[o.index * 4 + 3]
            assertTrue(w > 0)
            val d = Math.sqrt((0..2).sumOf { ((o.pos[it] - all[it]) * (o.pos[it] - all[it])).toDouble() })
            assertTrue(d + w * Toys.SHADOW <= Math.sqrt(all[3].toDouble()) + 1e-3)
        }
        assertEquals(0f, each[5 * 4 + 3], 0f) // posto vuoto: nessuna ombra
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

    /** Il bordo della vista ferma l'oggetto in mano, non il lancio. */
    @Test fun controIlBordoDellaVistaIlLancioVale() {
        val t = toys()
        val can = t.toys[Toys.CAN]
        assertTrue(t.grab("a", can, 0.4f, 0))
        var now = 0L
        repeat(60) { t.carry("a", 0f, 11f, 0.4f, 1, now); t.step(1f / 60); now += 16_666_667 }
        assertEquals(0f, t.speed("a", now), 0.05f)
        for (i in 1..9) { t.carry("a", 0f, 11f, 0.4f, 1, now, 0f, 11f + 150f * i / 60); now += 16_666_667 }
        assertTrue("${t.speed("a", now)}", t.speed("a", now) > 1.2f)
        t.release("a", now)
        assertTrue(can.vel[2] < -1.5f)
    }

    /** Spinta dritta in avanti: di lato la mano quasi non si sposta, la si vede solo rimpicciolire (camera davanti a chi la muove). */
    @Test fun laSpintaInAvantiLancia() {
        val t = toys()
        val can = t.toys[Toys.CAN]
        assertTrue(t.grab("a", can, 0.5f, 0))
        var now = 0L
        // ferma, con la distanza che balla di un centimetro
        repeat(60) { t.carry("a", 0f, -10f, 0.5f + (it % 2) * 0.01f, 1, now); t.step(1f / 60); now += 33_333_333 }
        assertTrue("${t.speed("a", now)}", t.speed("a", now) < 0.35f)
        for (i in 1..6) { t.carry("a", 0f, -10f, 0.5f - 0.05f * i, 1, now); now += 33_333_333 }
        t.release("a", now)
        assertTrue("${can.vel.toList()}", can.vel[2] < -1.5f)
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
