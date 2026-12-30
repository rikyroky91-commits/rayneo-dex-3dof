package com.rayneodex.hands

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer
import java.util.Random
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin

/** Fusione fra flusso ottico e MediaPipe, e confronto sulla registrazione. Il flusso in C ha la sua prova: `app/src/test/cpp/flow_test.c`. */
class PalmFlowTest {
    @get:Rule val folder = TemporaryFolder()

    /** Occhio finto: dov'è la mano sta scritto nei primi otto byte dell'immagine. */
    private class Told(private val grain: Float = 0.05f) : PointEye {
        private val r = Random(3)
        private var x = 0f; private var y = 0f; private var wx = 0f; private var wy = 0f
        var blind = false
        /** Quanti punti restano attaccati allo sfondo. */
        var stuck = 0

        override fun feed(luma: ByteArray, stride: Int) {
            wx = x; wy = y
            ByteBuffer.wrap(luma).let { x = it.getFloat(); y = it.getFloat() }
        }

        override fun track(points: FloatArray, n: Int, guessX: Float, guessY: Float, ok: ByteArray): Int {
            for (i in 0 until n) {
                ok[i] = if (blind) 0 else 1
                if (i < stuck) continue
                points[2 * i] += x - wx + grain * r.nextGaussian().toFloat()
                points[2 * i + 1] += y - wy + grain * r.nextGaussian().toFloat()
            }
            return if (blind) 0 else n
        }

        override fun pick(poly: FloatArray, corners: Int, have: FloatArray, n: Int, gap: Float, out: FloatArray, max: Int): Int {
            var cx = 0f; var cy = 0f
            for (i in 0 until corners) { cx += poly[2 * i] / corners; cy += poly[2 * i + 1] / corners }
            for (i in 0 until max) { out[2 * i] = cx + (i % 6 - 2.5f) * 7; out[2 * i + 1] = cy + (i / 6 - 2.5f) * 7 }
            return max
        }
    }

    private val shape = floatArrayOf(0f, 100f, -40f, 60f, -45f, 0f, -15f, -8f, 15f, -5f, 45f, 13f)
    private val rim = intArrayOf(0, 1, 5, 9, 13, 17)

    /** 21 punti con le nocche in media in (x, y). */
    private fun hand(x: Float, y: Float) = FloatArray(42) { x.takeIf { _ -> it % 2 == 0 } ?: y }.also { for ((i, k) in rim.withIndex()) { it[2 * k] += shape[2 * i]; it[2 * k + 1] += shape[2 * i + 1] } }

    private fun picture(x: Float, y: Float, size: Int = 64) = ByteArray(size).also { ByteBuffer.wrap(it).putFloat(x).putFloat(y) }

    private class Run(val flow: Float, val net: Float, val palm: PalmFlow)

    /** Camera a 60, MediaPipe ogni due immagini e 50 ms dopo, con le due reti in disaccordo. Errore medio di posizione, in punti. */
    private fun follow(eye: Told, at: (Float) -> Pair<Float, Float>, each: (Int, Told) -> Unit = { _, _ -> }): Run {
        val palm = PalmFlow(eye)
        val r = Random(1)
        var ef = 0f; var en = 0f; var n = 0
        val step = 16_666_667L
        for (i in 0 until 600) {
            each(i, eye)
            val (x, y) = at(i / 60f)
            palm.image(i * step + 1, picture(x, y), 8)
            if (i >= 3 && i % 2 == 1) {
                val (ox, oy) = at((i - 3) / 60f)
                val off = if (i % 4 == 1) 3f else -3f
                val nx = off + r.nextGaussian().toFloat() * 1.5f; val ny = -off + r.nextGaussian().toFloat() * 1.5f
                palm.landmarks((i - 3) * step + 1, hand(ox + nx, oy + ny))
                if (i > 90) en += hypot(nx, ny)
            }
            if (i > 90) { ef += hypot(palm.x - x, palm.y - y); n++ }
        }
        return Run(ef / n, en / (n / 2), palm)
    }

    private val wave = { t: Float -> 320f + 90f * sin(2 * PI * 0.7 * t).toFloat() to 240f + 60f * sin(2 * PI * 0.5 * t).toFloat() }

    @Test
    fun moltoPiuFermoDiMediaPipe() {
        val r = follow(Told(), wave)
        assertTrue("flusso ${r.flow}, MediaPipe ${r.net}", r.flow < 1.1f && r.flow < r.net / 4)
        assertEquals(0, r.palm.jumps)
        assertEquals(0, r.palm.lost)
    }

    @Test
    fun puntiAttaccatiAlloSfondo() {
        val eye = Told().apply { stuck = 8 }
        val r = follow(eye, wave)
        assertTrue("${r.flow}", r.flow < 2.5f)
    }

    /** Mezzo secondo senza ritrovare i punti: si riaggancia da sé alla lettura dopo. */
    @Test
    fun siRiprendeDopoUnBuco() {
        val r = follow(Told(), wave) { i, e -> e.blind = i in 200..230 }
        assertTrue(r.palm.live)
        assertTrue("${r.flow}", r.flow < 4f)
        assertTrue(r.palm.lost > 0)
    }

    /** Una lettura sola dall'altra parte dell'immagine non conta; se insiste, ha ragione lei. */
    @Test
    fun unaLetturaSbagliata() {
        val eye = Told(0f)
        val palm = PalmFlow(eye)
        val step = 16_666_667L
        for (i in 0 until 10) { palm.image(i * step + 1, picture(300f, 200f), 8); palm.landmarks(i * step + 1, hand(300f, 200f)) }
        palm.image(10 * step + 1, picture(300f, 200f), 8)
        palm.landmarks(10 * step + 1, hand(500f, 200f))
        assertEquals(300f, palm.x, 0.5f)
        for (i in 11 until 14) { palm.image(i * step + 1, picture(300f, 200f), 8); palm.landmarks(i * step + 1, hand(500f, 200f)) }
        assertEquals(500f, palm.x, 0.5f)
        assertEquals(1, palm.jumps)
    }

    @Test
    fun manoSparita() {
        val palm = PalmFlow(Told())
        palm.image(1, picture(300f, 200f), 8)
        palm.landmarks(1, hand(300f, 200f))
        assertTrue(palm.live)
        for (i in 1..40) palm.image(1 + i * 16_666_667L, picture(300f, 200f), 8)
        assertTrue(!palm.live)
    }

    /** I punti tornano nello stesso posto dell'immagine da cui [Yuv.upright] li ha presi, per ogni giro. */
    @Test
    fun puntiNellImmagineDellaCamera() {
        val w = 8; val h = 6
        for (turn in intArrayOf(0, 90, 180, 270)) for ((cx, cy) in listOf(1 to 2, 7 to 0, 4 to 5)) {
            val y = ByteArray(w * h); y[cy * w + cx] = 100
            val grey = ByteArray(w * h) { -128 }
            val out = IntArray(w * h)
            Yuv.upright(y, grey, grey, w, h, w, w / 2, 1, turn, out)
            val ow = if (turn % 180 != 0) h else w; val oh = if (turn % 180 != 0) w else h
            val i = out.indices.maxByOrNull { out[it] and 255 }!!
            val up = floatArrayOf(i % ow + 0.5f - ow / 2f, i / ow + 0.5f - oh / 2f)
            assertArrayEquals("giro $turn", floatArrayOf(cx.toFloat(), cy.toFloat()), FlowTape.raw(up, turn, w, h), 0.001f)
        }
    }

    /** Registrazione scritta e riletta, e confronto dall'inizio alla fine: col flusso meno ritardo, e meno tremolio del solo anticipo. */
    @Test
    fun confrontoIntero() {
        val f = folder.newFile()
        val w = 640; val h = 480; val focal = 420f; val z = 0.35f
        val tape = FlowTape(f)
        val r = Random(5)
        var clock = 1_000_000_000L
        val step = 16_666_667L
        for (p in FlowLab.Phase.values()) {
            val secs = if (p == FlowLab.Phase.STILL) 4 else 5
            val wide = when (p) { FlowLab.Phase.SLOW -> 60f; FlowLab.Phase.FAST -> 90f; else -> 0.4f }
            val hz = if (p == FlowLab.Phase.FAST) 1.5 else 0.6
            fun at(i: Int) = 320f + wide * sin(2 * PI * hz * i / 60).toFloat() to 240f + wide * 0.6f * sin(2 * PI * hz * 0.8 * i / 60).toFloat()
            tape.phase = p.ordinal
            for (i in 0 until secs * 60) {
                val t = clock + i * step
                val (x, y) = at(i)
                // la memoria è poca apposta: chi registra non deve mai fermare la camera
                while (tape.images.get() - written(f, w * h) > 12) Thread.sleep(1)
                tape.image(ByteBuffer.wrap(picture(x, y, w * h)), w, w, h, focal, t, t + 35_000_000L)
                if (i >= 3 && i % 2 == 1) {
                    val (ox, oy) = at(i - 3)
                    val off = if (i % 4 == 1) 3f else -3f
                    val raw = hand(ox + off + r.nextGaussian().toFloat() * 1.5f, oy - off + r.nextGaussian().toFloat() * 1.5f)
                    val up = FloatArray(42) { raw[it] + 0.5f - if (it % 2 == 0) w / 2 else h / 2 }
                    val world = FloatArray(63) { if (it % 3 == 2) 0f else up[it / 3 * 2 + it % 3] / focal * z }
                    tape.hand(0, up, world, clock + (i - 3) * step, t + 36_000_000L)
                }
            }
            tape.phase = -1
            tape.image(ByteBuffer.wrap(ByteArray(w * h)), w, w, h, focal, clock, clock) // fuori dalle fasi non si registra
            clock += (secs + 4) * 1_000_000_000L
        }
        tape.close()
        assertNull(tape.failed)
        assertEquals(0, tape.skipped.get())
        assertEquals(19 * 60, tape.images.get())
        var rows = 0
        val out = FlowLab { _, _ -> Told() }.run(f) { rows++ }
        assertNotNull(out)
        println(out!!.text())
        assertEquals(19 * 60, out.images)
        assertEquals(z, out.depth, 0.01f)
        assertTrue(rows > 19 * 60)
        assertTrue(out.flow.slowLag < out.now.slowLag - 60)
        assertTrue(out.flow.fastMiss < out.now.fastMiss / 2)
        assertTrue(out.flow.shake < out.push.shake / 3)
    }

    private fun written(f: java.io.File, one: Int) = (f.length() / one).toInt()

    /** Interrotta a metà (telefono spento, memoria piena): si legge quello che c'è. */
    @Test
    fun registrazioneTroncata() {
        val f = folder.newFile()
        val tape = FlowTape(f)
        tape.phase = 0
        for (i in 0 until 5) tape.image(ByteBuffer.wrap(ByteArray(160 * 128)), 160, 160, 128, 100f, i.toLong(), i.toLong())
        tape.close()
        java.io.RandomAccessFile(f, "rw").use { it.setLength(it.length() - 100) }
        var n = 0
        FlowTape.Player(f).use { while (it.next() != null) n++ }
        assertEquals(4, n)
        assertNull(FlowLab { _, _ -> Told() }.run(f))
    }
}
