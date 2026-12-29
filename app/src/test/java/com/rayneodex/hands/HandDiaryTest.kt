package com.rayneodex.hands

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.hypot

/** Le letture di una prova vera ripassate con il codice di adesso: `-Pdiario=mani-diario.csv` (e `-i` per leggere il risultato). */
class HandDiaryTest {
    private val frame = 1_000_000_000L / 60

    private class Read(val t: Long, val id: String, val z: Float, val x: Float, val y: Float)

    /** Quanto lontano dallo sguardo la sola mano porta il puntatore, a testa ferma. */
    private fun away(list: List<Read>, now: Boolean): List<Float> {
        val rot = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f) // telefono in piedi, schermo verso chi lo usa
        val out = ArrayList<Float>()
        var id = ""; var m = HandMouse(); var h = HeadAim(); val p = FloatArray(2)
        for (r in list) {
            if (r.id != id) { id = r.id; m = HandMouse(); h = HeadAim(); p.fill(0f) }
            val a = m.yaw; val b = m.pitch
            m.move(rot, CameraSpot.FRONT, r.x / r.z, r.y / r.z, r.z, 0, true, r.t, 1f, false)
            if (!m.placed) m.put(0f, 0f)
            // prima: metà dello spostamento, senza limiti
            if (!h.held) { if (now) h.nudge((m.yaw - a) * 0.5f, (m.pitch - b) * 0.5f, m.speed) else h.shift((m.yaw - a) * 0.5f, (m.pitch - b) * 0.5f) }
            p[0] = m.yaw; p[1] = m.pitch
            h.follow(0f, 0f, r.t, p)
            m.put(p[0], p[1])
            out += hypot(p[0], p[1])
        }
        return out
    }

    @Test
    fun ripassaUnDiarioVero() {
        val f = System.getProperty("diario")?.takeIf { it.isNotEmpty() } ?: return
        val list = File(f).readLines().map { it.split(',') }.filter { it.size >= 18 && it[0] == "m" }
            .map { Read(it[1].toLong() * 1_000_000, it[2].trim(), it[7].toFloat(), it[15].toFloat(), it[16].toFloat()) }
        for (k in listOf(false, true)) {
            val d = away(list, k).sorted()
            println("diario, %s: distanza dallo sguardo metà %.1f, 80%% %.1f, 95%% %.1f, massimo %.1f gradi".format(if (k) "adesso" else "prima", d[d.size / 2], d[d.size * 8 / 10], d[d.size * 95 / 100], d.last()))
        }
    }

    @Test
    fun spostandoLaManoInFrettaIlPuntatoreResta() {
        // 9 cm in 0,5 s a testa ferma, come nella prova
        fun run(cm: Float, secs: Float): Float {
            val n = (secs * 45).toInt()
            return away((0..n + 10).map { Read((it + 1) * 1_000_000_000L / 45, "a", 0.22f, 0.10f - cm / 100 * minOf(it, n) / n, 0.1f) }, true).last()
        }
        val swept = run(9f, 0.4f)
        val fine = run(3f, 0.5f)
        println("mano spostata %.1f, ritocco %.1f gradi".format(swept, fine))
        assertTrue("spostata di $swept", swept < 1.3f)
        assertTrue("ritocco di $fine", fine in 0.3f..1.21f)
    }

    @Test
    fun laManoNonPortaIlPuntatoreLontanoDalloSguardo() {
        val h = HeadAim(); val p = FloatArray(2)
        var t = 1L
        fun look() { t += frame; h.follow(0f, 0f, t, p) }
        look()
        repeat(200) { h.nudge(0.2f, 0f); look() }
        assertEquals(1.2f, p[0], 0.1f)
        // lasciato lontano da un trascinamento: non scatta, e può solo tornare
        h.hold(); p[0] = 11f; look()
        assertEquals(11f, p[0], 0.05f)
        repeat(20) { h.nudge(0.2f, 0f); look() }
        assertTrue("${p[0]}", p[0] < 12.21f)
        // e poi rientra piano da solo
        repeat(300) { t += frame; h.follow(0f, 0f, t, p, home = true) }
        assertEquals(0f, p[0], 0.2f)
    }

    /** Chiudendo le dita la mano si sposta: dopo il clic il puntatore torna dove si guarda, invece di allontanarsi un po' ogni volta. */
    @Test
    fun diClicInClicNonSiAllontana() {
        val h = HeadAim(); val p = FloatArray(2); var t = 1L
        repeat(10) {
            repeat(30) { t += frame; h.follow(0f, 0f, t, p, home = true) }
            h.hold(false); p[0] += 1.5f; t += 200_000_000L
        }
        t += frame; h.follow(0f, 0f, t, p, home = true)
        assertEquals(0f, p[0], 0.05f)
    }

    /** Dalla prova da seduti: punte da 1,23 a 0,21 nell'immagine, ma nello spazio solo fino a 0,48. */
    @Test
    fun ilPizzicoVicinoAllaCameraVale() {
        fun hand(gap: Float) = FloatArray(63).also { w ->
            fun set(i: Int, x: Float, y: Float) { w[i * 3] = x; w[i * 3 + 1] = y }
            set(0, 0f, .09f); set(9, 0f, 0f)
            for ((k, b) in listOf(5, 9, 13, 17).withIndex()) { val x = -.03f + k * .02f; set(b, x, 0f); set(b + 1, x, -.03f); set(b + 2, x, -.05f); set(b + 3, x, -.07f) }
            set(4, w[24] - gap * .09f, w[25])
        }
        fun clicks(low: Float, flat: Float): Int {
            val h = HandPose(); var n = 0; var was = false; var i = 0L
            fun see(g: Float, f: Float, times: Int) = repeat(times) {
                i++; h.update(hand(g), i * 22_000_000L, steady = false, tips = f * .09f, settled = true)
                if ((h.pinched && !was) || h.flick) n++
                was = h.pinched
            }
            see(1.1f, 1.2f, 40); see(low, flat, 6); see(1.1f, 1.2f, 15)
            return n
        }
        assertEquals(1, clicks(.5f, .22f))
        assertEquals("punte ancora lontane", 0, clicks(.5f, .6f))
    }

    /** Chiudendo le dita la mano si sposta di 3-5 cm: il puntatore fermo non deve partire. */
    @Test
    fun assestandosiNonDiventaUnTrascinamento() {
        val p = PinchTouch()
        p.hover(500f, 500f, 0)
        p.settleNs = 150_000_000L; p.wide = Float.MAX_VALUE; p.slop = 45f
        p.pressAt(500f, 500f, 200_000_000L, 200_000_000L)
        for (i in 1..7) p.drag(500f + i * 40, 500f, 200_000_000L + i * 20_000_000L)
        for (i in 8..14) p.drag(780f + i, 500f, 200_000_000L + i * 20_000_000L)
        assertTrue(!p.moved)
        for (i in 15..20) p.drag(794f + (i - 14) * 20, 500f, 200_000_000L + i * 20_000_000L)
        assertTrue(p.moved)
    }
}
