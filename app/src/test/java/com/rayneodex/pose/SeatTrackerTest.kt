package com.rayneodex.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class SeatTrackerTest {
    private val zero = FloatArray(3)

    /** Telefono in mano rivolto a chi guarda (che guarda verso +Y del mondo), inclinato indietro di [tilt] e girato di [yaw]. */
    private fun phone(tilt: Double, yaw: Double = 0.0): FloatArray {
        // colonne: X del telefono a destra, Y in alto/avanti, Z verso chi guarda/in alto
        val t = tilt * PI / 180; val a = yaw * PI / 180
        val x = doubleArrayOf(1.0, 0.0, 0.0)
        val y = doubleArrayOf(0.0, sin(t), cos(t))
        val z = doubleArrayOf(0.0, -cos(t), sin(t))
        fun turn(v: DoubleArray) = doubleArrayOf(cos(a) * v[0] - sin(a) * v[1], sin(a) * v[0] + cos(a) * v[1], v[2])
        val c = listOf(turn(x), turn(y), turn(z))
        return FloatArray(9) { c[it % 3][it / 3].toFloat() }
    }

    /** Dove la camera vede una testa che nel mondo sta in [head] rispetto al polso. */
    private fun see(s: SeatTracker, r: FloatArray, head: DoubleArray, t: Long) {
        val d = DoubleArray(3) { c -> (0..2).sumOf { r[it * 3 + c] * head[it] } }
        d[1] -= 0.12
        s.sample(r, (-d[0] / d[2]).toFloat(), (-d[1] / d[2]).toFloat(), d[2].toFloat(), t, zero)
    }

    private fun play(s: SeatTracker, from: Int, n: Int, r: (Int) -> FloatArray, head: (Int) -> DoubleArray): FloatArray {
        val out = FloatArray(3)
        for (i in from until from + n) {
            val t = 1_000_000_000L + i * 33_000_000L
            see(s, r(i), head(i), t)
            s.offset(t, out); s.offset(t + 16_000_000, out)
        }
        return out
    }

    private val base = doubleArrayOf(0.0, -0.35, 0.35)

    @Test
    fun sporgersiSiVede() {
        for (tilt in listOf(20.0, 45.0, 70.0)) {
            val s = SeatTracker()
            play(s, 0, 60, { phone(tilt) }, { base })
            // 10 cm a destra, 8 in alto, 12 in avanti
            val o = play(s, 60, 90, { phone(tilt) }, { doubleArrayOf(0.10, -0.35 + 0.12, 0.43) })
            assertEquals("destra a $tilt", 0.10f, o[0], 0.01f)
            assertEquals("alto a $tilt", 0.08f, o[1], 0.012f)
            assertEquals("avanti a $tilt", -0.12f, o[2], 0.012f)
        }
    }

    @Test
    fun girareIlTelefonoNonSpostaLoSchermo() {
        val s = SeatTracker()
        play(s, 0, 60, { phone(45.0) }, { base })
        for (k in 1..60) {
            val o = play(s, 60 + k, 1, { phone(45 + 12 * sin(it / 6.0), 15 * sin(it / 9.0)) }, { base })
            assertTrue(o.toList().toString(), o.all { abs(it) < 0.01f })
        }
    }

    @Test
    fun persoIlVisoGliSchermiRestanoDoveSono() {
        val s = SeatTracker()
        play(s, 0, 60, { phone(45.0) }, { base })
        val o = play(s, 60, 60, { phone(45.0) }, { doubleArrayOf(0.1, -0.35, 0.35) })
        val there = o[0]
        assertTrue(there > 0.08f)
        var t = 1_000_000_000L + 119 * 33_000_000L
        repeat(900) { t += 16_000_000; s.offset(t, o); assertEquals(there, o[0], 0.01f) } // 14 s
        // mai più ritrovato: si torna piano al centro
        var before = o[0]
        repeat(4000) {
            t += 16_000_000
            s.offset(t, o)
            assertTrue("scatto da $before a ${o[0]}", before - o[0] < 0.001f)
            before = o[0]
        }
        assertTrue(o[0] < 0.01f)
        // ricentrando a viso perso si torna subito
        play(s, 5000, 60, { phone(45.0) }, { doubleArrayOf(0.1, -0.35, 0.35) })
        s.recenter()
        t = 1_000_000_000L + 5060 * 33_000_000L
        repeat(30) { t += 16_000_000; s.offset(t, o) }
        assertEquals(0f, o[0], 0.002f)
    }

    @Test
    fun perdereIlVisoATrattiNonMuoveGliSchermi() {
        // due secondi sì e due no, e quando torna lo misura un riconoscimento che lo vede 3 cm più in là
        val s = SeatTracker()
        play(s, 0, 60, { phone(45.0) }, { base })
        val o = FloatArray(3)
        for (k in 0 until 6) {
            s.rebase()
            for (i in 0 until 120) {
                val t = 1_000_000_000L + (60 + k * 120 + i) * 33_000_000L
                if (i >= 60) see(s, phone(45.0), doubleArrayOf(if (k % 2 == 0) 0.03 else 0.0, -0.35, 0.35), t)
                s.offset(t, o)
                assertTrue("${o.toList()}", o.all { abs(it) < 0.01f })
            }
        }
    }

    @Test
    fun ilRiconoscimentoDiRiservaUsaGliStessiAssi() {
        val a = FloatArray(3); val b = FloatArray(3); val c = FloatArray(3)
        for (turn in listOf(0, 90, 180, 270)) {
            com.rayneodex.hands.PhoneTurn.toDevice(.2f, -.1f, .5f, turn, true, a)
            FaceFinder.back(.2f, -.1f, turn, b)
            com.rayneodex.hands.PhoneTurn.toDevice(b[0], b[1], .5f, 0, true, c)
            for (i in 0..2) assertEquals(a[i], c[i], 1e-5f)
        }
    }

    @Test
    fun laManoDavantiAlVisoNonFaTremareLoSchermo() {
        val s = SeatTracker()
        play(s, 0, 60, { phone(45.0) }, { base })
        val o = play(s, 60, 90, { phone(45.0) }, { doubleArrayOf(0.1, -0.35, 0.35) })
        val there = o[0]
        assertTrue(there > 0.08f)
        var t = 1_000_000_000L + 149 * 33_000_000L
        // coperto per due secondi: fermo dov'era
        repeat(60) { t += 33_000_000L; s.hold(t); s.offset(t, o) }
        assertEquals(there, o[0], 0.01f)
        // riappare 5 cm più in là: ci arriva piano
        var before = o[0]
        for (i in 210 until 330) {
            val at = 1_000_000_000L + i * 33_000_000L
            see(s, phone(45.0), doubleArrayOf(0.15, -0.35, 0.35), at)
            for (k in 0..1) {
                s.offset(at + k * 16_000_000L, o)
                assertTrue("scatto da $before a ${o[0]}", abs(o[0] - before) < 0.004f)
                before = o[0]
            }
        }
        assertEquals(0.15f, o[0], 0.012f)
    }

    /** Da 0 ad [a] metri in [secs] a partire da [from], partendo e arrivando fermi. */
    private fun move(t: Double, from: Double, secs: Double, a: Double): Double {
        val u = ((t - from) / secs).coerceIn(0.0, 1.0)
        return a * u * u * u * (10 - 15 * u + 6 * u * u)
    }

    /**
     * Telefono in mano, inclinato di 45° e che oscilla un po'; [head] e [phone] = spostamenti nel mondo (destra, avanti, alto). Gli
     * accelerometri hanno un errore e un po' di rumore. Ritorna, a ogni immagine, tempo e spostamento mostrato.
     */
    private fun inHand(secs: Double, head: (Double) -> DoubleArray, phone: (Double) -> DoubleArray): List<Pair<Double, FloatArray>> {
        val s = SeatTracker()
        val h = Motion(); val p = Motion()
        s.inHand = SeatTracker.InHand(h, p)
        val rnd = java.util.Random(7)
        fun acc(f: (Double) -> DoubleArray, t: Double): DoubleArray {
            val e = 0.005
            val a = f(t - e); val b = f(t); val c = f(t + e)
            return DoubleArray(3) { (a[it] - 2 * b[it] + c[it]) / (e * e) + 0.05 * rnd.nextGaussian() }
        }
        val out = ArrayList<Pair<Double, FloatArray>>()
        var i = 0
        while (i * 0.005 < secs) {
            val t = i * 0.005
            val ns = 1_000_000_000L + (t * 1e9).toLong()
            val a = acc(head, t); val b = acc(phone, t)
            h.add(ns, (a[0] + 0.08).toFloat(), (a[2] - 0.06).toFloat(), (-a[1] + 0.05).toFloat())
            p.add(ns, (b[0] - 0.07).toFloat(), (b[1] + 0.09).toFloat(), (b[2] + 0.05).toFloat())
            if (i % 7 == 6) {
                val at = t - 0.03 // la camera è in ritardo
                val r = phone(45 + 6 * sin(at * 2), 5 * sin(at * 1.3))
                val x = head(at); val y = phone(at)
                val apart = DoubleArray(3) { base[it] + x[it] - y[it] }
                val d = DoubleArray(3) { c -> (0..2).sumOf { r[it * 3 + c] * apart[it] } }
                d[1] -= 0.065
                val when0 = ns - 30_000_000L
                s.sample(r, (-d[0] / d[2]).toFloat(), (-d[1] / d[2]).toFloat(), d[2].toFloat(), when0, zero)
                val o = FloatArray(3)
                s.offset(when0, o); s.offset(when0 + 16_000_000, o)
                out += at to o
            }
            i++
        }
        return out
    }

    @Test
    fun inManoSpostareIlTelefonoNonMuoveGliSchermi() {
        val o = inHand(9.0, { doubleArrayOf(0.0, 0.0, 0.0) }) { t ->
            doubleArrayOf(move(t, 4.0, 0.6, 0.12), move(t, 5.5, 0.5, 0.08), move(t, 7.0, 0.7, -0.10))
        }
        for ((t, v) in o) assertTrue("a $t: ${v.toList()}", v.all { abs(it) < 0.03f })
    }

    @Test
    fun inManoSporgersiSiVede() {
        val o = inHand(7.0, { t -> doubleArrayOf(move(t, 4.0, 1.0, 0.12), move(t, 4.0, 1.0, 0.08), 0.0) }) { doubleArrayOf(0.0, 0.0, 0.0) }
        val v = o.last().second
        assertEquals("destra", 0.12f, v[0], 0.035f)
        assertEquals("alto", 0f, v[1], 0.03f)
        assertEquals("avanti", -0.08f, v[2], 0.035f)
    }

    /** Mano e testa giù insieme di mezzo metro, come alzandosi o piegandosi: gli schermi non devono scappare. Il 2026-12-30 erano finiti a 86 cm. */
    @Test
    fun inManoNonScappaLontano() {
        val o = inHand(12.0, { t -> doubleArrayOf(0.0, move(t, 4.0, 2.0, 0.7), move(t, 4.0, 2.0, -0.5)) }) { t -> doubleArrayOf(0.0, move(t, 4.0, 2.0, 0.7), move(t, 4.0, 2.0, -0.5)) }
        for ((t, v) in o) assertTrue("a $t: ${v.toList()}", kotlin.math.sqrt((0..2).sumOf { (v[it] * v[it]).toDouble() }) < 0.33)
    }

    @Test
    fun inManoInsiemeSiSeparano() {
        // la testa a destra mentre il telefono va a sinistra: la camera ne vede la somma, 20 cm
        val o = inHand(7.0, { t -> doubleArrayOf(move(t, 4.0, 0.9, 0.10), 0.0, 0.0) }) { t -> doubleArrayOf(move(t, 4.2, 0.7, -0.10), 0.0, 0.0) }
        assertEquals(0.10f, o.last().second[0], 0.045f)
    }

    /**
     * Telefono appoggiato, camera a 30 immagini al secondo in ritardo di 70 ms e con qualche mm di tremolio, occhiali a 60 disegni al
     * secondo. [side] = di quanto il telefono sta di lato, in gradi. Ritorna, a ogni disegno, tempo, posizione vera e mostrata.
     */
    private fun stand(glasses: Boolean, secs: Double, side: Double = 0.0, head: (Double) -> DoubleArray): List<Triple<Double, DoubleArray, FloatArray>> {
        val s = SeatTracker()
        val h = Motion()
        if (glasses) s.motion = h
        val rnd = java.util.Random(11)
        val out = ArrayList<Triple<Double, DoubleArray, FloatArray>>()
        val r = phone(60.0, side)
        val a = side * PI / 180
        // il telefono gira attorno a chi guarda: sta sempre a mezzo metro dal viso
        val from = doubleArrayOf(-sin(a) * -0.45, cos(a) * -0.45, 0.25)
        for (i in 0 until (secs / 0.002).toInt()) {
            val t = i * 0.002
            val ns = 1_000_000_000L + (t * 1e9).toLong()
            val e = 0.004
            val x0 = head(t - e); val x1 = head(t); val x2 = head(t + e)
            val acc = DoubleArray(3) { (x0[it] - 2 * x1[it] + x2[it]) / (e * e) + 0.15 * rnd.nextGaussian() }
            // errore del sensore più mezzo grado di inclinazione sbagliata
            h.add(ns, (acc[0] + 0.12).toFloat(), (acc[2] - 0.05).toFloat(), (-acc[1] + 0.09).toFloat())
            if (i % 17 == 0 && t > 0.1) {
                val at = head(t - 0.07)
                val d0 = DoubleArray(3) { from[it] + at[it] }
                val d = DoubleArray(3) { c -> (0..2).sumOf { r[it * 3 + c] * d0[it] } }
                d[1] -= 0.12
                val z = d[2] + 0.004 * rnd.nextGaussian()
                s.sample(r, ((-d[0] + 0.0012 * rnd.nextGaussian()) / d[2]).toFloat(), ((-d[1] + 0.0012 * rnd.nextGaussian()) / d[2]).toFloat(), z.toFloat(), ns - 70_000_000L, zero)
            }
            if (i % 8 == 0) {
                val o = FloatArray(3)
                s.offset(ns, o)
                out += Triple(t, doubleArrayOf(x1[0], x1[2], -x1[1]), o)
            }
        }
        return out
    }

    private fun error(o: List<Triple<Double, DoubleArray, FloatArray>>, from: Double) = kotlin.math.sqrt(o.filter { it.first > from }
        .map { (_, x, y) -> (0..2).sumOf { (x[it] - y[it]) * (x[it] - y[it]) } }.average())

    /** Ci si sporge a destra, avanti e in alto, più volte. */
    private fun lean(t: Double) = doubleArrayOf(
        move(t % 6, 2.0, 0.7, 0.12) - move(t % 6, 4.5, 0.8, 0.12), move(t % 6, 3.0, 0.8, 0.10) - move(t % 6, 4.5, 0.8, 0.10), move(t % 6, 2.4, 0.6, 0.05) - move(t % 6, 4.5, 0.8, 0.05))

    @Test
    fun conGliOcchialiLoSpostamentoNonInsegue() {
        val old = error(stand(false, 20.0) { lean(it) }, 1.9)
        val new = error(stand(true, 20.0) { lean(it) }, 1.9)
        println("6DoF, errore efficace in mm: solo camera %.1f, con gli occhiali %.1f".format(old * 1000, new * 1000))
        assertTrue("da $old a $new", new < old * 0.6)
    }

    @Test
    fun telefonoDiLatoGliAssiSiRaddrizzano() {
        val old = error(stand(false, 40.0, 30.0) { lean(it) }, 25.0)
        val new = error(stand(true, 40.0, 30.0) { lean(it) }, 25.0)
        println("telefono a 30° di lato, mm: solo camera %.1f, con gli occhiali %.1f".format(old * 1000, new * 1000))
        assertTrue("da $old a $new", new < old * 0.5)
    }

    @Test
    fun aTestaFermaNonTrema() {
        val o = stand(true, 12.0) { doubleArrayOf(0.0, 0.0, 0.0) }.filter { it.first > 3 }
        val step = o.zipWithNext { a, b -> (0..2).maxOf { abs(a.third[it] - b.third[it]) } }
        println("ferma, mm: scarto massimo %.1f, passo massimo %.2f".format(o.maxOf { it.third.maxOf { v -> abs(v) } } * 1000, step.max() * 1000))
        assertTrue(o.all { it.third.all { v -> abs(v) < 0.012f } })
        assertTrue(step.max() < 0.0015f)
    }

    /** Se gli accelerometri raccontano altro (occhiali su un treno) si torna alla sola camera. */
    @Test
    fun seNonVannoDAccordoValeLaCamera() {
        val a = SeatAngle()
        val m = Motion()
        val rnd = java.util.Random(5)
        var wander = 0.0
        for (i in 0 until 12_000) {
            val t = i * 0.005
            val ns = 1_000_000_000L + (t * 1e9).toLong()
            wander += 0.02 * (rnd.nextGaussian() * 6 - wander)
            m.add(ns, wander.toFloat() * 3, 0f, (rnd.nextGaussian() * 0.2).toFloat())
            if (i % 7 == 0) a.seen((0.1 * sin(t * 4)).toFloat(), 0f, ns, m)
        }
        assertTrue("accordo ${a.agree}", !a.fits)
        assertEquals(0f, a.angle, 0f)
    }

    @Test
    fun unSaltoNonMuoveLoSchermo() {
        val s = SeatTracker()
        play(s, 0, 60, { phone(45.0) }, { base })
        val o = play(s, 60, 60, { phone(45.0) }, { doubleArrayOf(0.4, -0.35, 0.35) })
        assertTrue(o.toList().toString(), o.all { abs(it) < 0.01f })
    }
}
