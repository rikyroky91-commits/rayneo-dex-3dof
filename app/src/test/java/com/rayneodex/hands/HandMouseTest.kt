package com.rayneodex.hands

import com.rayneodex.desktop.SnapTargets
import com.rayneodex.desktop.SnapTargets.Box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class HandMouseTest {
    private fun phone(out: DoubleArray, roll: Double): FloatArray {
        val z = out.map { it / sqrt(out.sumOf { v -> v * v }) }.toDoubleArray()
        fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        val r0 = cross(doubleArrayOf(0.0, 0.0, 1.0), z).let { v -> val l = sqrt(v.sumOf { it * it }); DoubleArray(3) { v[it] / l } }
        val u0 = cross(z, r0)
        val a = roll * PI / 180
        val y = DoubleArray(3) { u0[it] * cos(a) + r0[it] * sin(a) }
        val x = cross(y, z)
        return FloatArray(9) { listOf(x, y, z)[it % 3][it / 3].toFloat() }
    }

    /** La mano sta in [p] (destra, avanti, su): x, y nell'immagine girata e distanza. */
    private fun see(r: FloatArray, spot: Int, turn: Int, p: DoubleArray): FloatArray {
        val cam = if (spot == CameraSpot.BODY) doubleArrayOf(0.0, 0.05, -0.30) else doubleArrayOf(0.03, 0.6, -0.25)
        val d = DoubleArray(3) { k -> (0..2).sumOf { r[it * 3 + k] * (p[it] - cam[it]) } }
        val front = spot == CameraSpot.FRONT
        val z = if (front) d[2] else -d[2]
        val ix = (if (front) -d[0] else d[0]) / z
        val iy = -d[1] / z
        val a = turn * PI / 180
        return floatArrayOf((ix * cos(a) - iy * sin(a)).toFloat(), (ix * sin(a) + iy * cos(a)).toFloat(), z.toFloat())
    }

    @Test
    fun ilPuntatoreVaDoveVaLaMano() {
        for (spot in 0..2) for (roll in listOf(0.0, 90.0, 270.0)) for (lean in listOf(0.0, 0.35)) {
            val r = phone(if (spot == CameraSpot.FRONT) doubleArrayOf(0.1, -1.0, lean) else if (spot == CameraSpot.REAR) doubleArrayOf(0.1, -1.0, lean).let { doubleArrayOf(-it[0], 1.0, -lean) } else doubleArrayOf(0.1, -1.0, lean), roll)
            val front = spot == CameraSpot.FRONT
            val turn = PhoneTurn.quarter(r, front, 0)
            val m = HandMouse()
            m.put(0f, 0f)
            for (i in 0..60) {
                val k = (i / 30.0).coerceAtMost(1.0)
                val s = see(r, spot, turn, doubleArrayOf(0.05 * k, 0.3, -0.1 + 0.03 * k))
                m.move(r, spot, s[0], s[1], s[2], turn, front, 1 + i * 20_000_000L, 1f, false)
            }
            // 5 cm a destra e 3 in su in 0,6 s: 17-19 e 8-13 gradi; addosso e inclinato, con la mano molto sopra alla camera, 24 e 22
            assertTrue("$spot $roll $lean destra ${m.yaw}", m.yaw in 12f..27f)
            assertTrue("$spot $roll $lean su ${m.pitch}", m.pitch in 5f..25f)
        }
    }

    @Test
    fun mentreLeDitaSiChiudonoIlBersaglioNonSiMuove() {
        val r = phone(doubleArrayOf(0.0, -1.0, 0.2), 0.0)
        val m = HandMouse()
        m.put(3f, 2f)
        for (i in 0..30) m.move(r, 0, i * .01f, i * .01f, .4f, 0, true, 1 + i * 20_000_000L, 1f, true)
        assertEquals(3f, m.yaw, 0f); assertEquals(2f, m.pitch, 0f)
        // ripresa la mano altrove, nessun salto
        m.lift()
        m.move(r, 0, -.4f, .2f, .4f, 0, true, 2_000_000_000L, 1f, false)
        assertEquals(3f, m.yaw, 0f)
    }

    @Test
    fun siAgganciaAllIconaVicinaENonTrema() {
        val a = Box(100f, 100f, 160f, 160f)
        val b = Box(180f, 100f, 240f, 160f)
        val page = Box(0f, 0f, 1600f, 900f)
        val all = listOf(page, a, b)
        assertSame(a, SnapTargets.pick(all, 90f, 130f, null))
        // sul confine resta dov'era, da qualunque parte arrivi
        assertSame(a, SnapTargets.pick(all, 172f, 130f, a))
        assertSame(b, SnapTargets.pick(all, 168f, 130f, b))
        // spostandosi davvero passa all'altra, e lontano da tutto si stacca
        assertSame(b, SnapTargets.pick(all, 205f, 130f, a))
        assertNull(SnapTargets.pick(all, 600f, 500f, a))
        assertEquals(130f, a.x(90f), 0f)
        // medio, di serie: dentro all'icona ci si muove a metà velocità, e l'icona trattiene anche se la mano si sposta
        assertNull(SnapTargets.pick(all, 80f, 130f, null, SnapTargets.MEDIUM))
        assertSame(a, SnapTargets.pick(all, 92f, 130f, null, SnapTargets.MEDIUM))
        assertEquals(140f, a.x(150f, SnapTargets.MEDIUM), 0f); assertEquals(112f, a.x(60f, SnapTargets.MEDIUM), 0f)
        assertSame(a, SnapTargets.pick(listOf(a), 184f, 130f, a, SnapTargets.MEDIUM, 25f))
        assertNull(SnapTargets.pick(listOf(a), 188f, 130f, a, SnapTargets.MEDIUM))
        // morbido: aggancia solo da vicino e lascia andare presto
        assertNull(SnapTargets.pick(all, 80f, 130f, null, SnapTargets.SOFT))
        assertSame(a, SnapTargets.pick(all, 92f, 130f, null, SnapTargets.SOFT))
        assertSame(b, SnapTargets.pick(all, 185f, 130f, a, SnapTargets.SOFT))
        assertEquals(145.6f, a.x(150f, SnapTargets.SOFT), .1f); assertEquals(106f, a.x(60f, SnapTargets.SOFT), 0f)
        // verso il bordo segue la mano: né strappi né punti morti
        var last = a.x(100f, SnapTargets.SOFT)
        for (p in 101..154) { val now = a.x(p.toFloat(), SnapTargets.SOFT); assertTrue("$p", now - last in 0f..2f); last = now }
        // mano ferma: l'icona trattiene; se si sposta davvero lascia andare
        assertSame(a, SnapTargets.pick(listOf(a), 178f, 130f, a, SnapTargets.SOFT))
        assertNull(SnapTargets.pick(listOf(a), 178f, 130f, a, SnapTargets.SOFT, 25f))
        // una riga larga aggancia solo in verticale
        val row = Box(0f, 300f, 900f, 360f)
        assertEquals(500f, row.x(500f), 0f); assertEquals(330f, row.y(310f), 0f)
    }

    /** Gradi fatti dal puntatore spostando la mano di [cm] in [secs], a 28 immagini al secondo come al petto. */
    private fun reach(cm: Float, secs: Float, touching: Boolean): Float {
        val r = phone(doubleArrayOf(0.0, -1.0, 0.0), 0.0)
        val m = HandMouse()
        m.put(0f, 0f)
        for (i in 0..56) {
            val u = (i / 28f / secs).coerceAtMost(1f)
            val x = cm / 100f * u * u * u * (10f - 15f * u + 6f * u * u) / 0.3f
            m.move(r, CameraSpot.FRONT, x, 0f, 0.3f, 0, true, 1 + i * 35_700_000L, 1f, false, touching)
        }
        return kotlin.math.abs(m.yaw)
    }

    /** Due reti a turno, una mette la mano 3 mm più in là dell'altra: il puntatore non deve accorgersene (letto nel diario del 2026-12-29). */
    @Test
    fun leDueRetiNonFannoZigzag() {
        val r = phone(doubleArrayOf(0.0, -1.0, 0.0), 0.0)
        for (speed in listOf(0f, 0.05f, 0.2f)) {
            val m = HandMouse()
            m.put(0f, 0f)
            val at = ArrayList<Float>()
            for (i in 0..40) {
                val x = i / 30f * speed + if (i % 2 == 0) 0.003f else 0f
                m.move(r, CameraSpot.FRONT, x / 0.3f, 0f, 0.3f, 0, true, 1 + i * 33_333_333L, 1f, false)
                at += m.yaw
            }
            val steps = at.drop(10).zipWithNext { a, b -> b - a }
            val mean = steps.average()
            for (s in steps) assertEquals("a $speed m/s: $steps", mean, s.toDouble(), 0.02 + kotlin.math.abs(mean) * 0.05)
        }
    }

    @Test
    fun conPocaManoSiArrivaAllIconaAccanto() {
        val aim = reach(1.5f, 0.5f, false)
        assertTrue("mirando $aim", aim > 2.8f)
        // a dita chiuse resta lento: un clic non deve diventare un trascinamento
        val drag = reach(1.5f, 0.5f, true)
        assertTrue("trascinando $drag", drag < aim * 0.75f && drag > 1f)
    }

    @Test
    fun siScorreConPocoEIlClicRestaUnClic() {
        fun start() = PinchTouch().also { it.settleNs = 100_000_000L; it.hover(500f, 500f, 0); it.slop = 45f; it.pressAt(500f, 500f, 200_000_000L, 200_000_000L) }
        fun at(ms: Int) = 200_000_000L + ms * 1_000_000L
        // chiudendo le dita la mano si sposta di 100 px, poi trema: è un clic
        val click = start()
        for (ms in 33..100 step 33) assertFalse(click.drag(500f + ms, 500f, at(ms)))
        for (ms in 133..400 step 33) assertFalse(click.drag(600f + ms % 25, 480f, at(ms)))
        assertFalse(click.moved)
        // subito in su: parte entro un decimo di secondo dalla fine dell'assestamento
        val scroll = start()
        var from = 0
        for (ms in 33..400 step 33) { scroll.drag(500f, 500f - ms * .6f, at(ms)); if (from == 0 && scroll.moved) from = ms }
        assertTrue("$from ms", from in 100..200)
        assertTrue(scroll.vertical)
        // colpo deciso: non si aspetta
        val quick = start()
        quick.drag(500f, 420f, at(33)); quick.drag(500f, 330f, at(66)); assertTrue(quick.moved)
    }

    @Test
    fun ilToccoAgganciatoResta() {
        val p = PinchTouch(slop = 24f)
        p.hover(130f, 130f, 0)
        p.pressAt(118f, 141f, 200_000_000L)
        assertEquals(130f, p.x, 0f); assertEquals(130f, p.y, 0f)
        assertFalse(p.drag(130f, 150f)); assertEquals(130f, p.x, 0f)
        p.drag(150f, 141f)
        assertTrue(p.drag(250f, 141f)); assertEquals(230f, p.x, .1f)
    }
}
