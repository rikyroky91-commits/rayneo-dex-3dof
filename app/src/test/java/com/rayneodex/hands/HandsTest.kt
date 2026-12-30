package com.rayneodex.hands

import com.rayneodex.desktop.Place
import com.rayneodex.math.Quat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

class HandsTest {
    private val none = FloatArray(3)

    /** Punto nello spazio di (u, v) su uno schermo, con le stesse formule del renderer. */
    private fun point(p: Place, u: Float, v: Float, w: HandAim.Wall): DoubleArray {
        val th = w.panelDeg * PI / 180
        val width = if (w.curved) 2 * th else 4 * tan(th / 2)
        var x: Double
        var z: Double
        if (w.curved) { val a = (u - .5) * th; x = 2 * sin(a); z = -2 * cos(a) } else { x = (u - .5) * width; z = -2.0 }
        var y = (.5 - v) * width / w.aspect
        val b = p.row * Place.stepY(w.panelDeg, w.curved, w.aspect) * PI / 180 // attorno a X
        val y1 = y * cos(b) - z * sin(b); val z1 = y * sin(b) + z * cos(b); y = y1; z = z1
        val a = -p.col * Place.stepX(w.panelDeg) * PI / 180 // attorno a Y
        val x2 = x * cos(a) + z * sin(a); val z2 = -x * sin(a) + z * cos(a)
        return doubleArrayOf(x2, y, z2)
    }

    @Test
    fun siPuntaIlPuntoGiustoDiOgniSchermo() {
        for (curved in listOf(true, false)) for (eye in listOf(none, floatArrayOf(.1f, .05f, -.15f))) {
            val w = HandAim.Wall(Place.entries, 38f, curved, 16f / 9)
            for (p in Place.entries) for (u in listOf(.1f, .5f, .85f)) for (v in listOf(.15f, .5f, .9f)) {
                val q = point(p, u, v, w)
                val d = DoubleArray(3) { q[it] - eye[it] }
                val yaw = Math.toDegrees(atan2(d[0], -d[2])).toFloat()
                val pitch = Math.toDegrees(atan2(d[1], sqrt(d[0] * d[0] + d[2] * d[2]))).toFloat()
                val h = HandAim.hit(yaw, pitch, eye, w)
                assertNotNull("$p $u $v", h)
                assertEquals("$p curvo=$curved", p, h!!.place)
                assertEquals(u, h.u, 1e-3f); assertEquals(v, h.v, 1e-3f)
            }
        }
    }

    @Test
    fun lontanoDagliSchermiNiente() {
        val w = HandAim.Wall(listOf(Place.CENTER), 40f, false, 16f / 9)
        assertNull(HandAim.hit(60f, 0f, none, w))
        assertEquals(1f, HandAim.hit(21f, 0f, none, w)!!.u, 0f) // appena oltre il bordo si resta sul bordo
    }

    /** Telefono appoggiato davanti, inclinato indietro di [tilt], girato di [yaw] rispetto a chi guarda. */
    private fun stand(tilt: Double, yaw: Double): FloatArray {
        val t = tilt * PI / 180; val a = yaw * PI / 180
        fun turn(v: DoubleArray) = doubleArrayOf(cos(a) * v[0] - sin(a) * v[1], sin(a) * v[0] + cos(a) * v[1], v[2])
        val c = listOf(turn(doubleArrayOf(1.0, 0.0, 0.0)), turn(doubleArrayOf(0.0, sin(t), cos(t))), turn(doubleArrayOf(0.0, -cos(t), sin(t))))
        return FloatArray(9) { c[it % 3][it / 3].toFloat() }
    }

    @Test
    fun laLineaOcchioDitoConTelefonoStorto() {
        // mondo: avanti = +Y, su = +Z. Occhio a 60 cm dal telefono, dito a 40 cm dall'occhio
        val eye = doubleArrayOf(0.02, -0.6, 0.30)
        for (tilt in listOf(10.0, 25.0)) for (turned in listOf(0.0, 12.0)) {
            val r = stand(tilt, turned)
            fun phone(p: DoubleArray) = FloatArray(3) { k -> (0..2).sumOf { r[it * 3 + k] * p[it] }.toFloat() }
            fun tip(yaw: Double, pitch: Double): FloatArray {
                val y = yaw * PI / 180; val q = pitch * PI / 180
                return phone(doubleArrayOf(eye[0] + .4 * sin(y) * cos(q), eye[1] + .4 * cos(y) * cos(q), eye[2] + .4 * sin(q)))
            }
            val aim = HandAim()
            val o = FloatArray(2)
            assertTrue(aim.angles(r, phone(eye), tip(0.0, 0.0), o))
            aim.calibrate(o, floatArrayOf(0f, 0f))
            for ((y, p) in listOf(10.0 to 5.0, -15.0 to -8.0, 0.0 to 9.0)) {
                aim.angles(r, phone(eye), tip(y, p), o)
                assertEquals(y.toFloat(), o[0], 0.6f)
                assertEquals(p.toFloat(), o[1], 0.6f)
            }
        }
    }

    @Test
    fun distanzaDellaMano() {
        val world = FloatArray(63) { listOf(0f, .02f, .08f, -.03f, .05f, .01f)[(it * 7) % 6] + it * .0005f }
        val f = 480f
        for (d in listOf(.25f, .4f, .7f)) {
            val px = FloatArray(42) { i -> 300 + f * world[i / 2 * 3 + i % 2] / d }
            assertEquals(d, HandAim.depth(world, px, f), 0.001f)
        }
    }

    /** Mano finta: polso in basso, dita distese o piegate, pollice a [gap] metri dalla punta dell'indice. */
    private fun hand(gap: Float, fingers: Boolean = true, index: Boolean = true): FloatArray {
        val w = FloatArray(63)
        fun set(i: Int, x: Float, y: Float) { w[i * 3] = x; w[i * 3 + 1] = y }
        set(0, 0f, .09f); set(9, 0f, 0f)
        for ((k, base) in listOf(5, 9, 13, 17).withIndex()) {
            val x = -.03f + k * .02f
            val straight = if (k == 0) index else fingers
            set(base, x, 0f); set(base + 1, x, -.03f); set(base + 2, x, if (straight) -.05f else -.01f); set(base + 3, x, if (straight) -.07f else .02f)
        }
        set(4, w[24] - gap, w[25])
        return w
    }

    @Test
    fun pizzicoSenzaTremolio() {
        val h = HandPose()
        var t = 0L
        fun see(gap: Float, times: Int, steady: Boolean = true) = repeat(times) { t += 22_000_000L; h.update(hand(gap, fingers = false), t, steady = steady) }
        see(.07f, 10); assertFalse(h.pinched); assertTrue(h.pointing)
        see(.015f, 1); see(.07f, 3); assertFalse("una lettura sbagliata non è un clic", h.pinched)
        see(.015f, 4); assertTrue(h.pinched)
        see(.032f, 5); assertTrue(h.pinched) // tra le due soglie resta chiuso
        see(.07f, 1); see(.015f, 2); assertTrue("un fotogramma solo non molla", h.pinched)
        see(.07f, 4); assertFalse(h.pinched)
        // mano rilassata: dita semichiuse, che ballano
        see(.07f, 30); for (i in 0..60) { see(.042f + (i % 3) * .003f, 1); assertFalse("rilassata", h.pinched) }
        // in volo non si clicca
        see(.07f, 30); see(.015f, 6, steady = false); assertFalse(h.pinched)
        see(.07f, 10); h.update(hand(.08f, fingers = false, index = false), t + 1); assertFalse(h.pointing) // pugno
    }

    /** La distanza vista nell'immagine conferma o smentisce quella nello spazio. */
    @Test
    fun lImmagineConfermaIlPizzico() {
        fun after(gap: Float, tips: Float, times: Int): HandPose {
            val h = HandPose()
            var t = 0L
            repeat(12) { t += 25_000_000L; h.update(hand(.08f, fingers = false), t, tips = .07f) }
            repeat(times) { t += 25_000_000L; h.update(hand(gap, fingers = false), t, tips = tips) }
            return h
        }
        assertFalse("punte lontane nell'immagine: non si toccano", after(.02f, .055f, 8).pinched)
        assertTrue("nette per tutte e due: vale alla seconda immagine", after(.015f, .012f, 2).pinched)
        assertFalse("una sola lettura sbagliata no", after(.015f, .012f, 1).pinched)
        assertFalse("senza conferma se ne aspetta un'altra", after(.015f, .03f, 2).pinched)
        assertTrue(after(.015f, .03f, 3).pinched)
        assertEquals(1f, after(.015f, .012f, 3).strength, 0f)
        assertEquals(0f, after(.08f, .07f, 3).strength, 0f)
    }

    /** Letture vere del 2026-12-29, telefono nel taschino: ms, apertura nello spazio | nell'immagine (una riga ogni due immagini). */
    private fun replay(rows: String, steady: Boolean = true): Int {
        val list = rows.trim().split(Regex("\\s+")).map { r -> val (t, g, f) = r.split(':', '|'); Triple(t.toLong(), g.toFloat(), f.toFloat()) }
        val h = HandPose()
        var n = 0
        var was = false
        fun see(t: Long, g: Float, f: Float) {
            h.update(hand(g * .09f, fingers = false), (t + 2_000) * 1_000_000L, steady = steady, tips = f * .09f, settled = true)
            if ((h.pinched && !was) || h.flick) n++
            was = h.pinched
        }
        for (i in 20 downTo 1) see(list[0].first - i * 33, list[0].second, list[0].third)
        for ((i, r) in list.withIndex()) {
            see(r.first, r.second, r.third)
            if (i < list.lastIndex) see((r.first + list[i + 1].first) / 2, r.second, r.third)
        }
        return n
    }

    @Test
    fun pizzichiVeriDellaProva() {
        assertEquals("mano rilassata", 1, replay("-500:0.49|0.44 -400:0.49|0.43 -334:0.50|0.42 -267:0.51|0.43 -200:0.51|0.44 -134:0.49|0.44 -67:0.47|0.37 0:0.36|0.21 100:0.25|0.07 166:0.21|0.06 233:0.21|0.09 300:0.27|0.20 366:0.35|0.26 433:0.36|0.28 500:0.38|0.30 600:0.38|0.33 666:0.42|0.34"))
        assertEquals("dita già vicine", 1, replay("-500:0.44|0.23 -400:0.44|0.23 -333:0.45|0.22 -267:0.45|0.22 -200:0.42|0.21 -133:0.42|0.21 -67:0.44|0.21 0:0.40|0.19 100:0.37|0.09 167:0.24|0.07 233:0.24|0.07 300:0.23|0.06 400:0.20|0.06 467:0.22|0.05"))
        val moving = "-467:0.61|0.64 -401:0.61|0.64 -334:0.61|0.62 -267:0.67|0.60 -201:0.71|0.65 -134:0.45|0.45 0:0.20|0.11 100:0.32|0.30 166:0.92|0.86 233:1.03|0.97 300:1.06|1.03 366:1.09|1.02 433:1.05|0.98"
        assertEquals("perso perché la mano si spostava di 3,7 cm", 1, replay(moving, steady = false))
        assertEquals("due di fila, senza riaprire del tutto le dita", 2, replay("-434:0.45|0.38 -367:0.45|0.38 -301:0.45|0.38 -234:0.45|0.37 -167:0.44|0.37 -67:0.43|0.37 0:0.39|0.31 66:0.33|0.19 100:0.31|0.11 133:0.29|0.10 200:0.21|0.09 266:0.30|0.14 333:0.37|0.26 433:0.42|0.33 500:0.44|0.37 566:0.44|0.39 633:0.44|0.39 700:0.44|0.41 766:0.43|0.40 833:0.42|0.40 900:0.36|0.31 966:0.21|0.16 1033:0.21|0.05 1100:0.22|0.05"))
    }

    @Test
    fun clicPartitiDaSoliNellaProva() {
        assertEquals(0, replay("-66:0.44|0.28 0:0.38|0.27 100:0.39|0.28 234:0.33|0.29 267:0.33|0.29 301:0.35|0.29 367:0.35|0.28 434:0.35|0.27 501:0.40|0.25 567:0.47|0.27 634:0.50|0.27"))
        assertEquals(0, replay("-467:0.49|0.24 -400:0.52|0.24 -333:0.54|0.24 -233:0.52|0.24 -167:0.49|0.24 -100:0.42|0.25 0:0.34|0.25 67:0.33|0.28 100:0.33|0.32 467:0.52|0.34 534:0.46|0.33 600:0.56|0.29"))
        assertEquals("la mano si rilassa piano", 0, replay("-500:0.59|0.37 -434:0.53|0.37 -367:0.48|0.35 -300:0.50|0.33 -234:0.50|0.30 -134:0.46|0.30 -67:0.44|0.30 0:0.39|0.29 67:0.34|0.27 133:0.28|0.23 200:0.26|0.23 267:0.24|0.25 367:0.24|0.23 433:0.26|0.23 500:0.26|0.22 567:0.24|0.22 633:0.26|0.24 700:0.27|0.26"))
    }

    /** Pizzicando in fretta si raccoglie tutta la mano: vale se si riapre subito e resta ferma (letto il 2026-12-22). */
    @Test
    fun ilPizzicoConLaManoRaccoltaVale() {
        fun clicks(shut: Int, move: Float): Int {
            val h = HandPose()
            var t = 0L
            var n = 0
            fun see(gap: Float, times: Int, fist: Boolean = false, dx: Float = 0f) = repeat(times) { i ->
                t += 25_000_000L
                h.update(hand(gap, fingers = !fist, index = !fist), t, dx * (i + 1) / times, 0f)
                if (h.flick || (h.pinched && !fist)) n++
            }
            see(.09f, 20); see(.05f, 2); see(.02f, shut, fist = true, dx = move); see(.09f, 10)
            return n
        }
        assertEquals("riaperta subito", 1, clicks(5, 0f))
        assertEquals("pugno tenuto", 0, clicks(30, 0f))
        assertEquals("mano spostata", 0, clicks(8, .08f))
    }

    @Test
    fun manoApertaPerUnPo() {
        val h = HandPose()
        for (i in 1..8) h.update(hand(.09f), i * 25_000_000L)
        assertFalse(h.calm)
        for (i in 9..20) h.update(hand(.09f), i * 25_000_000L)
        assertTrue(h.calm)
    }

    /** Mano con le sole dita [up] distese (0 = indice ... 3 = mignolo), V larga. */
    private fun fingers(vararg up: Int): FloatArray {
        val w = hand(.09f)
        for (k in 0..3) if (k !in up) { val t = (k * 4 + 8) * 3; w[t + 1] = .02f }
        if (up.size == 2) { w[8 * 3] -= .02f; w[12 * 3] += .02f }
        return w
    }

    private fun held(h: HandPose, w: FloatArray, from: Long, frames: Int): List<HandPose.Sign> =
        (0..frames).mapNotNull { h.update(w, from + it * 33_000_000L); h.fired.takeIf { f -> f != HandPose.Sign.NONE } }

    @Test
    fun ogniGestoScattaUnaVoltaSola() {
        assertEquals("mano aperta: si punta e basta", emptyList<HandPose.Sign>(), held(HandPose(), fingers(0, 1, 2, 3), 1, 90))
        val h = HandPose()
        held(h, hand(.07f), 1, 15)
        assertEquals(listOf(HandPose.Sign.FIST), held(h, fist, 600_000_000L, 60))
        assertEquals("senza riaprire la mano non si ripete", emptyList<HandPose.Sign>(), held(h, half, 2_700_000_000L, 10) + held(h, fist, 3_100_000_000L, 60))
        assertEquals(listOf(HandPose.Sign.THREE), held(HandPose(), fingers(0, 1, 2), 1, 60))
        assertEquals(listOf(HandPose.Sign.V), held(HandPose(), fingers(0, 1), 1, 60))
        assertEquals(emptyList<HandPose.Sign>(), held(HandPose(), fingers(0), 1, 60)) // solo indice: si punta
        assertEquals(emptyList<HandPose.Sign>(), held(HandPose().also { held(it, hand(.07f), 1, 15) }, fist, 600_000_000L, 20)) // troppo breve
        assertEquals("comparsa già chiusa", emptyList<HandPose.Sign>(), held(HandPose(), fist, 1, 60))
        assertEquals("dita solo piegate", emptyList<HandPose.Sign>(), held(HandPose().also { held(it, hand(.07f), 1, 15) }, half, 600_000_000L, 60))
    }

    @Test
    fun aprendoLaManoNonParteIlMenuContestuale() {
        // si passa per V e tre dita prima di arrivare alla mano aperta
        val h = HandPose()
        val out = held(h, fingers(0, 1), 1, 6) + held(h, fingers(0, 1, 2), 300_000_000L, 6) + held(h, fingers(0, 1, 2, 3), 600_000_000L, 40)
        assertEquals(emptyList<HandPose.Sign>(), out)
    }

    @Test
    fun chiudendoIlPugnoNonSiClicca() {
        val h = HandPose()
        var t = 0L
        fun see(w: FloatArray, times: Int) = repeat(times) { t += 22_000_000L; h.update(w, t) }
        see(hand(.07f), 15); see(hand(.015f), 4); assertTrue(h.pinched)
        see(fist, 1); assertFalse(h.pinched); assertTrue(h.cancelled); assertFalse(h.pointing)
        see(fist, 10); assertFalse(h.pinched)
        // trascinando si può stringere tutta la mano
        see(hand(.07f), 15); see(hand(.015f), 20); see(hand(.015f, fingers = false, index = false), 5); assertTrue(h.pinched); assertFalse(h.cancelled)
    }

    /** Prova del 2026-12-29: raccogliendo la mano mentre scorreva, il pizzico si annullava e la pagina si fermava. */
    @Test
    fun raccogliendoLaManoIlPizzicoResta() {
        fun run(shut: Int, dragging: Boolean): Pair<HandPose, Int> {
            val h = HandPose()
            var t = 0L
            var menus = 0
            fun see(w: FloatArray, tips: Float, n: Int) = repeat(n) { t += 33_000_000L; h.update(w, t, tips = tips); if (h.fired == HandPose.Sign.FIST) menus++ }
            see(hand(.07f), .05f, 20); see(hand(.015f), .008f, 3); assertTrue(h.pinched)
            h.dragging = dragging
            see(hand(.015f, fingers = false, index = false), .008f, shut)
            if (menus == 0) assertTrue(h.pinched)
            see(hand(.07f), .05f, 6); assertFalse(h.pinched)
            return h to menus
        }
        run(6, false).let { (h, menus) -> assertFalse("riaperta presto: clic", h.cancelled); assertEquals(0, menus) }
        run(24, false).let { (h, menus) -> assertTrue("tenuta chiusa: non è un clic", h.cancelled); assertEquals(0, menus) }
        run(50, false).let { (h, menus) -> assertTrue(h.cancelled); assertEquals("pugno fermo: menu", 1, menus) }
        run(50, true).let { (_, menus) -> assertEquals("sta scorrendo: niente menu", 0, menus) }
    }

    /** Prova del 2026-12-29: mano rilassata con le punte vicine nell'immagine ma mai chiuse (0,36). La presa è durata 5,7 secondi. */
    @Test
    fun laManoRilassataNonRestaChiusa() {
        fun held(gap: Float, tips: Float): HandPose {
            val h = HandPose()
            var t = 0L
            fun see(w: FloatArray, tips: Float, n: Int) = repeat(n) { t += 33_000_000L; h.update(w, t, tips = tips) }
            see(hand(.055f), .055f, 20)
            see(hand(gap), tips, 4); assertTrue(h.pinched)
            see(hand(gap), tips, 20)
            return h
        }
        held(.036f, .025f).let { assertFalse(it.pinched); assertTrue("non è un clic", it.cancelled) }
        assertTrue("chiusa davvero: si trascina", held(.02f, .01f).pinched)
    }

    @Test
    fun daDitaSpalancateBastaUnaChiusuraNetta() {
        val h = HandPose()
        var t = 0L
        fun see(gap: Float, times: Int) = repeat(times) { t += 22_000_000L; h.update(hand(gap), t) }
        see(.125f, 15); see(.043f, 5); assertTrue(h.pinched)
        see(.125f, 4); assertFalse(h.pinched); assertFalse("riaperte: è un clic", h.cancelled)
        see(.125f, 15); see(.043f, 5); assertTrue(h.pinched)
        see(.045f, 20); assertFalse(h.pinched); assertTrue("rimaste socchiuse: mano rilassata", h.cancelled)
    }

    @Test
    fun ilPizzicoVeloceVale() {
        fun run(gaps: List<Float>, still: Boolean = true, steady: Boolean = true, curl: Boolean = false, open: Float = .1f, step: Float = .01f): Int {
            val h = HandPose()
            var n = 0
            for ((i, g) in (List(20) { open } + gaps + List(12) { open }).withIndex()) {
                val w = hand(g)
                if (curl && g < .08f) for (k in listOf(12, 16, 20)) w[k * 3 + 1] = -.01f // si piegano anche le altre dita
                h.update(w, 1 + i * 22_000_000L, if (still) 0f else i * step, 0f, steady)
                if (h.flick) { n++; assertFalse(h.pinched); assertFalse(h.cancelled) }
            }
            return n
        }
        val quick = listOf(.075f, .055f, .047f, .048f, .06f, .085f) // mai sotto 0,5: prima si perdeva
        assertEquals(1, run(quick))
        val half = listOf(.06f, .049f, .048f, .049f, .049f, .06f) // da 0,83 a 0,53: i pizzichi persi nella prova del 2026-12-22
        assertEquals("mano immobile", 1, run(half, open = .075f))
        assertEquals("a due terzi, mano che scivola piano", 0, run(half, still = false, open = .075f, step = .003f))
        assertEquals("chiusura netta, mano che scivola piano", 1, run(quick, still = false, step = .003f))
        assertEquals("mano che si sposta", 0, run(quick, still = false))
        assertEquals("chiusura netta, mano spostata di 2-3 cm", 1, run(quick, still = false, step = .005f))
        assertEquals("mano in volo", 0, run(quick, steady = false))
        assertEquals("si chiude tutta la mano", 0, run(quick, curl = true))
        assertEquals("troppo poco", 0, run(listOf(.09f, .08f, .072f, .08f, .09f)))
        assertEquals("chiuse piano e rimaste socchiuse", 0, run(List(40) { (.1f - it * .002f).coerceAtLeast(.05f) }))
        assertEquals("un pizzico normale non vale due volte", 0, run(listOf(.06f, .03f) + List(8) { .015f } + listOf(.05f)))
    }

    private val fist get() = hand(.07f, fingers = false, index = false)

    /** Dita piegate a metà, come tenendo la mano rilassata vicino al telefono: prima valeva come pugno. */
    private val half get() = fist.also { for (k in 0..3) { it[(k * 4 + 7) * 3 + 1] = -.04f; it[(k * 4 + 8) * 3 + 1] = -.02f } }

    @Test
    fun spostandoLaManoNonPartonoGesti() {
        val h = HandPose()
        held(h, hand(.07f), -600_000_000L, 15)
        for (i in 0..60) {
            h.update(fist, 1 + i * 33_000_000L, i * .01f, 0f)
            assertEquals(HandPose.Sign.NONE, h.fired)
            assertFalse("il puntatore deve seguirla", h.waving)
        }
    }

    @Test
    fun unFotogrammaSbagliatoNonAzzeraIlGesto() {
        val h = HandPose()
        val a = held(h, fingers(0, 1), 1, 8)
        h.update(fingers(0), 300_000_000L)
        assertEquals(listOf(HandPose.Sign.V), a + held(h, fingers(0, 1), 333_000_000L, 40))
    }

    /** Il 2026-12-30 la V era tenuta 1,3-4,2 s aspettando il ricentro, e lasciandola partivano clic e trascinamenti. */
    @Test
    fun laVBreveETenutaELasciataNonPizzicano() {
        fun play(vFrames: Int): Triple<Boolean, Boolean, Boolean> {
            val h = HandPose()
            var t = 1L; var tapped = false; var pinched = false; var recentered = false
            fun go(w: FloatArray, tips: Float, frames: Int) = repeat(frames) {
                h.update(w, t, tips = tips); t += 20_000_000L
                tapped = tapped || h.tapped; pinched = pinched || h.pinched || h.flick; recentered = recentered || h.fired == HandPose.Sign.V
            }
            go(hand(.05f), .05f, 60)
            go(fingers(0, 1), .11f, vFrames)
            // il pollice torna di colpo vicino all'indice
            go(hand(.02f), .015f, 6)
            go(hand(.045f), .04f, 20)
            assertFalse("pizzico falso dopo $vFrames immagini di V", pinched)
            go(hand(.01f), .006f, 8)
            assertTrue("poi si pizzica come sempre", pinched)
            return Triple(tapped, recentered, pinched)
        }
        assertEquals(Triple(true, false, true), play(35))
        assertEquals(Triple(false, true, true), play(100))
        assertEquals("un'occhiata non vale", Triple(false, false, true), play(16))
    }

    /** Assi del telefono nel mondo (avanti = +Y, su = +Z): schermo verso [out], lato alto girato di [roll] gradi in senso orario. */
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

    /** Tutta la catena: punto nel mondo → camera → immagine girata → assi del telefono → angoli. */
    @Test
    fun siPuntaUgualeInOgniPosizioneDelTelefono() {
        for (spot in 0..2) for (roll in listOf(0.0, 90.0, 180.0, 270.0, 20.0, -75.0)) for (lean in listOf(0.0, 0.35)) {
            val front = spot == CameraSpot.FRONT
            val body = spot == CameraSpot.BODY
            // davanti: schermo (frontale) o dorso (posteriore) verso chi guarda; addosso: dorso in avanti
            val r = phone(if (spot == CameraSpot.REAR) doubleArrayOf(0.1, 1.0, -lean) else doubleArrayOf(0.1, -1.0, lean), roll)
            val cam = if (body) doubleArrayOf(0.0, 0.05, -0.30) else doubleArrayOf(0.03, 0.6, -0.25)
            fun shot(p: DoubleArray): FloatArray {
                val d = FloatArray(3) { k -> (0..2).sumOf { r[it * 3 + k] * (p[it] - cam[it]) }.toFloat() }
                val z = if (front) d[2] else -d[2]
                assertTrue("dietro alla camera $spot $roll", z > 0)
                val ix = (if (front) -d[0] else d[0]) / z // immagine dritta per il telefono in verticale
                val iy = -d[1] / z
                val turn = PhoneTurn.quarter(r, front, 0)
                val a = turn * PI / 180
                val x = (ix * cos(a) - iy * sin(a)).toFloat(); val y = (ix * sin(a) + iy * cos(a)).toFloat()
                return FloatArray(3).also { PhoneTurn.toDevice(x, y, z, turn, front, it) }
            }
            fun tip(yaw: Double, pitch: Double) = shot(doubleArrayOf(.4 * sin(yaw * PI / 180) * cos(pitch * PI / 180), .4 * cos(yaw * PI / 180) * cos(pitch * PI / 180), .4 * sin(pitch * PI / 180)))
            val eye = if (body) null else shot(DoubleArray(3))
            val aim = HandAim()
            val o = FloatArray(2)
            assertTrue(aim.angles(r, eye, tip(0.0, 0.0), o, spot))
            assertEquals("verso grosso modo giusto già prima di allineare", 0f, o[0], 8f)
            aim.calibrate(o, floatArrayOf(0f, 0f))
            for ((y, p) in listOf(12.0 to 6.0, -15.0 to -8.0)) {
                aim.angles(r, eye, tip(y, p), o, spot)
                assertEquals("$spot $roll $lean", y.toFloat(), o[0], 0.8f)
                assertEquals("$spot $roll $lean", p.toFloat(), o[1], 0.8f)
            }
        }
    }

    @Test
    fun lImmagineSiRaddrizzaConLaGravita() {
        for (front in listOf(true, false)) for (roll in listOf(0.0, 90.0, 180.0, 270.0)) {
            val r = phone(doubleArrayOf(0.0, -1.0, 0.2), roll)
            val turn = PhoneTurn.quarter(r, front, 0)
            // l'alto del mondo deve finire in alto nell'immagine
            val ix = if (front) -r[6] else r[6]; val iy = -r[7]
            val a = turn * PI / 180
            assertTrue("$front $roll", ix * sin(a) + iy * cos(a) < -0.9)
        }
        val tilted = phone(doubleArrayOf(0.0, -1.0, 0.0), 50.0)
        assertEquals(0, PhoneTurn.quarter(tilted, true, 0)) // a metà strada resta com'era
        assertEquals(PhoneTurn.quarter(phone(doubleArrayOf(0.0, -1.0, 0.0), 90.0), true, 0), PhoneTurn.quarter(tilted, true, 90 * 3).let { if (it == 0) PhoneTurn.quarter(tilted, true, 90) else it })
    }

    @Test
    fun puntoSullaVistaConLaTestaGirata() {
        val o = FloatArray(2)
        val q = Quat.fromRotationVector(0f, (-20 * PI / 180).toFloat(), 0f) // testa 20° a destra
        val head = FloatArray(9).also { q.toMatrix(it) }
        assertTrue(HandAim.onView(20f, 0f, head, 40.7f, 16f / 9, .1f, o))
        assertEquals(.5f, o[0], 1e-3f); assertEquals(.5f, o[1], 1e-3f)
        assertTrue(HandAim.onView(30f, 5f, head, 40.7f, 16f / 9, .1f, o))
        assertTrue(o[0] > .6f && o[1] < .4f)
        assertFalse(HandAim.onView(-20f, 0f, head, 40.7f, 16f / 9, .1f, o))
    }

    @Test
    fun ilToccoParteDaDoveSiMirava() {
        val p = PinchTouch()
        for (i in 0..9) p.hover(500f, 300f, i * 33_000_000L)
        for (i in 10..12) p.hover(500f, 300f + (i - 9) * 9, i * 33_000_000L) // chiudendo le dita la punta scende
        p.press(505f, 335f, 13 * 33_000_000L)
        assertEquals(500f, p.x, 0f); assertEquals(309f, p.y, 10f)
        val y0 = p.y
        assertFalse(p.drag(510f, 340f)); assertEquals(y0, p.y, 0f)
        p.drag(540f, 335f) // supera la soglia, ma senza scatto
        assertEquals(500f, p.x, 0f)
        assertTrue(p.drag(640f, 335f)); assertEquals(600f, p.x, 0.1f)
    }

    @Test
    fun immagineRaddrizzata() {
        // 4x2, luminosità = posizione; colori neutri
        val y = ByteArray(8) { (it * 30).toByte() }
        val c = ByteArray(2) { 128.toByte() }
        fun lum(turn: Int) = IntArray(8).also { Yuv.upright(y, c, c, 4, 2, 4, 2, 1, turn, it) }.map { (it and 255) / 30 }
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6, 7), lum(0))
        assertEquals(listOf(4, 0, 5, 1, 6, 2, 7, 3), lum(90))
        assertEquals(listOf(7, 6, 5, 4, 3, 2, 1, 0), lum(180))
        assertEquals(listOf(3, 7, 2, 6, 1, 5, 0, 4), lum(270))
    }
}
