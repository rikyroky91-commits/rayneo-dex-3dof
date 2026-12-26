package com.rayneodex.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Una persona finta che cammina col telefono al petto. Mondo vero: X destra, Y avanti, Z alto; ARCore lo vede girato di un angolo a caso. */
class BodyWalkTest {
    private class Body(
        /** Bacino, metri. */ val hips: (Double) -> DoubleArray,
        /** Petto: giro verso destra, piegamento in avanti, radianti. */ val chest: (Double) -> DoubleArray = { doubleArrayOf(0.0, 0.0) },
        /** Testa: giro verso destra, su. */ val head: (Double) -> DoubleArray = { doubleArrayOf(0.0, 0.0) },
        /** Telefono storto rispetto al petto. */ val mount: Double = 0.0,
        val arYaw: Double = 0.7,
        /** Centro del telefono rispetto al bacino, negli assi del petto (la base del collo è a 50 cm), e quanto oscilla col laccio: avanti, di lato. */
        val pocket: DoubleArray = doubleArrayOf(0.02, 0.13, 0.3), val swing: ((Double) -> DoubleArray)? = null,
        /** Deriva dell'imbardata degli occhiali, radianti al secondo: gli assi degli schermi girano piano. */
        val drift: Double = 0.0,
        /** Dove guardano gli assi degli schermi (cambia col ricentro), radianti verso destra. */
        val axes: (Double) -> Double = { 0.0 },
    )

    /** Attorno a Y: positivo = la parte bassa va a destra. */
    private fun sway(a: Double) = doubleArrayOf(cos(a), 0.0, -sin(a), 0.0, 1.0, 0.0, sin(a), 0.0, cos(a))
    private fun hung(b: Body, t: Double) = b.swing?.invoke(t)?.let { mul(bow(-it[0]), sway(it[1])) } ?: yaw(0.0)
    private fun phoneAt(b: Body, t: Double): DoubleArray {
        val d = of(hung(b, t), doubleArrayOf(b.pocket[0], b.pocket[1], b.pocket[2] - 0.5))
        return of(chestRot(b, t), doubleArrayOf(d[0], d[1], d[2] + 0.5)).let { o -> b.hips(t).let { h -> DoubleArray(3) { h[it] + o[it] } } }
    }

    private fun mul(a: DoubleArray, b: DoubleArray) = DoubleArray(9) { i -> (0..2).sumOf { a[i / 3 * 3 + it] * b[it * 3 + i % 3] } }
    private fun of(m: DoubleArray, v: DoubleArray) = DoubleArray(3) { r -> (0..2).sumOf { m[3 * r + it] * v[it] } }
    /** Attorno a Z, in senso orario visto dall'alto (verso destra). */
    private fun yaw(a: Double) = doubleArrayOf(cos(a), sin(a), 0.0, -sin(a), cos(a), 0.0, 0.0, 0.0, 1.0)
    /** Attorno a X: positivo = l'alto va in avanti. */
    private fun bow(a: Double) = doubleArrayOf(1.0, 0.0, 0.0, 0.0, cos(a), sin(a), 0.0, -sin(a), cos(a))
    private val phoneOnChest = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, -1.0, 0.0, 1.0, 0.0) // schermo verso il petto

    private fun chestRot(b: Body, t: Double) = b.chest(t).let { mul(yaw(it[0]), bow(it[1])) }
    private fun neck(b: Body, t: Double) = b.hips(t).let { h -> of(chestRot(b, t), doubleArrayOf(0.0, 0.0, 0.5)).let { d -> DoubleArray(3) { h[it] + d[it] } } }
    /** Rotazione della testa negli assi degli schermi (X destra, Y alto, Z dietro). */
    private fun headRot(b: Body, t: Double, on: Double = b.axes(t)): FloatArray {
        val (h, p) = b.head(t)
        val a = h - on
        val y = doubleArrayOf(cos(a), 0.0, -sin(a), 0.0, 1.0, 0.0, sin(a), 0.0, cos(a))
        val x = doubleArrayOf(1.0, 0.0, 0.0, 0.0, cos(p), -sin(p), 0.0, sin(p), cos(p))
        return mul(y, x).map { it.toFloat() }.toFloatArray()
    }
    private val model = NeckModel { 1f }
    private fun around(b: Body, t: Double, on: Double = b.axes(t)) = FloatArray(3).also { model.position(headRot(b, t, on), 0, it) }
    /** Dove sono davvero gli occhi rispetto alla partenza. */
    private fun eyes(b: Body, t: Double, on: Double = b.axes(t)): DoubleArray {
        val n = neck(b, t); val n0 = neck(b, 0.0); val r = around(b, t, on)
        // negli assi degli occhiali, che con la deriva girano
        val x = n[0] - n0[0]; val z = -(n[1] - n0[1]); val c = cos(b.drift * t - on); val s = sin(b.drift * t - on)
        return doubleArrayOf(x * c - z * s + r[0], n[2] - n0[2] + r[1], x * s + z * c + r[2])
    }

    private class Run(val t: Double, val shown: FloatArray, val real: DoubleArray) {
        val off get() = sqrt((0..2).sumOf { (shown[it] - real[it]) * (shown[it] - real[it]) })
    }

    private val far = BodyWalk.Zone(50f, 50f, 50f)

    /** 60 disegni al secondo; ARCore a 30, con [late] di ritardo. [seen] falso = perso in quell'istante; [slip] = errore della mappa. */
    private fun play(
        b: Body, secs: Double, w: BodyWalk = BodyWalk(), imu: Boolean = true, zone: BodyWalk.Zone = far, late: Double = 0.045, every: Int = 16,
        seen: (Double) -> Boolean = { true }, slip: (Double) -> DoubleArray = { DoubleArray(3) },
        /** ARCore riparte da capo: da quell'istante un altro mondo, girato e spostato. */ reborn: Double = 1e9, tilt: Double = 0.0, each: (Double) -> Unit = {},
    ): List<Run> {
        val rnd = java.util.Random(5)
        val m = Motion()
        val out = ArrayList<Run>()
        val first = yaw(b.arYaw); val second = yaw(b.arYaw + 2.3)
        var born = false
        val start = 1_000_000_000L
        val e = 0.004
        var i = 0
        while (i * 0.002 < secs) {
            val t = i * 0.002
            val ns = start + (t * 1e9).toLong()
            if (imu) {
                val on = b.axes(t); val p = eyes(b, t - e, on); val q = eyes(b, t, on); val r = eyes(b, t + e, on)
                val a = DoubleArray(3) { (p[it] - 2 * q[it] + r[it]) / (e * e) + 0.15 * rnd.nextGaussian() }
                val h0 = b.head(t - e); val h1 = b.head(t + e)
                m.spin = Math.toDegrees(hypot(h1[0] - h0[0], h1[1] - h0[1]) / (2 * e)).toFloat()
                m.add(ns, (a[0] + 0.09 + tilt * sin(t * 1.7)).toFloat(), (a[1] - 0.05).toFloat(), (a[2] + 0.07 + tilt * sin(t * 2.3)).toFloat())
            }
            val s = t - late
            if (!born && t > reborn + late + 0.01) { born = true; w.again() }
            if (i % every == 3 && s > 0 && seen(s)) {
                val c = chestRot(b, s)
                val ar = if (s > reborn) second else first
                val rot = mul(ar, mul(mul(mul(c, hung(b, s)), yaw(b.mount)), phoneOnChest))
                val h = phoneAt(b, s); val k = slip(s)
                val pos = of(ar, DoubleArray(3) { h[it] + k[it] })
                w.sample(FloatArray(9) { rot[it].toFloat() }, FloatArray(3) { (pos[it] + 3 + 0.001 * rnd.nextGaussian()).toFloat() },
                    ns - (late * 1e9).toLong(), around(b, s), if (imu) m else null, zone)
            }
            if (i % 8 == 5) {
                each(t)
                val n = around(b, t)
                val o = FloatArray(3)
                w.offset(ns, o, n, 0f)
                for (j in 0..2) o[j] += n[j]
                out += Run(t, o, eyes(b, t))
            }
            i++
        }
        return out
    }

    private fun rms(l: List<Run>) = sqrt(l.sumOf { it.off * it.off } / l.size)

    /** Avanti e indietro, con l'ondeggiare dei passi (2 al secondo) e la testa che si guarda attorno. */
    private fun stroll(mount: Double = 0.0, look: Double = 0.25) = Body(
        hips = { t ->
            val g = (t - 1).coerceIn(0.0, 1.0)
            doubleArrayOf(0.02 * g * sin(PI * 2 * t) + 0.4 * g * sin(t * 0.7), 0.9 * g * sin(t * 0.8), 0.02 * g * (1 - cos(PI * 4 * t)) / 2)
        },
        chest = { t -> val g = (t - 1).coerceIn(0.0, 1.0); doubleArrayOf(0.08 * g * sin(PI * 2 * t), 0.03 * g * sin(PI * 4 * t)) },
        head = { t -> val g = (t - 1).coerceIn(0.0, 1.0); doubleArrayOf(look * g * sin(t * 1.3), 0.1 * g * sin(t * 0.9)) },
        mount = mount,
    )

    @Test
    fun camminandoGliSchermiRestanoFermi() {
        val r = play(stroll(), 30.0).filter { it.t > 3 }
        println("camminando: errore medio %.1f mm, massimo %.1f mm".format(rms(r) * 1000, r.maxOf { it.off } * 1000))
        assertTrue("medio ${rms(r)}", rms(r) < 0.012)
        assertTrue("massimo ${r.maxOf { it.off }}", r.maxOf { it.off } < 0.025)
    }

    @Test
    fun ilTelefonoStortoSiCorreggeCamminando() {
        for (deg in listOf(-25.0, 20.0)) {
            val w = BodyWalk()
            val all = play(stroll(deg * PI / 180), 40.0, w)
            // gli ultimi 10 s: conta come ci si muove, non da dove si è partiti
            val r = all.filter { it.t > 30 }
            val mid = DoubleArray(3) { i -> r.sumOf { it.shown[i] - it.real[i] } / r.size }
            val off = sqrt(r.sumOf { o -> (0..2).sumOf { (o.shown[it] - o.real[it] - mid[it]).let { d -> d * d } } } / r.size)
            println("storto di $deg: imparati %.1f gradi, errore di movimento %.1f mm".format(w.learnedDeg, off * 1000))
            assertEquals(-deg.toFloat(), w.learnedDeg, 3f)
            assertTrue("errore $off", off < 0.02)
            // imparando niente salti
            for (k in 1 until all.size) for (i in 0..2) assertTrue(abs(all[k].shown[i] - all[k - 1].shown[i]) < 0.05f)
        }
    }

    @Test
    fun ancheSenzaGliAccelerometriDegliOcchiali() {
        val r = play(stroll(), 20.0, imu = false).filter { it.t > 3 }
        println("senza accelerometri: errore medio %.1f mm, massimo %.1f mm".format(rms(r) * 1000, r.maxOf { it.off } * 1000))
        assertTrue("medio ${rms(r)}", rms(r) < 0.02)
    }

    @Test
    fun daFermiNonTrema() {
        val r = play(Body({ doubleArrayOf(0.0, 0.0, 0.0) }), 10.0).filter { it.t > 2 }
        val wide = (0..2).maxOf { i -> r.maxOf { it.shown[i] } - r.minOf { it.shown[i] } }
        println("da fermi: %.1f mm".format(wide * 1000))
        assertTrue("$wide", wide < 0.005f)
    }

    @Test
    fun persoERitrovatoSenzaScatti() {
        // un passo di lato mentre la camera è coperta
        val b = Body({ t -> doubleArrayOf(0.4 * ((t - 5.2) / 1.0).coerceIn(0.0, 1.0).let { it * it * (3 - 2 * it) }, 0.0, 0.0) })
        val r = play(b, 14.0, seen = { it !in 5.0..7.0 })
        for (k in 1 until r.size) for (i in 0..2) assertTrue("scatto a ${r[k].t}", abs(r[k].shown[i] - r[k - 1].shown[i]) < 0.02f)
        val lost = r.filter { it.t in 5.6..7.0 }
        // per un attimo bastano gli accelerometri, poi si resta fermi lì
        assertTrue(lost.all { it.shown[0] in -0.05f..0.4f })
        assertEquals(lost.first { it.t > 6 }.shown[0], lost.last().shown[0], 1e-4f)
        assertEquals(0.4f, r.last().shown[0], 0.01f)
    }

    @Test
    fun laMappaCheSiCorreggeNonFaSaltareGliSchermi() {
        val r = play(Body({ doubleArrayOf(0.0, 0.0, 0.0) }), 12.0, slip = { doubleArrayOf(if (it > 5) 0.2 else 0.0, 0.0, 0.0) })
        for (k in 1 until r.size) assertTrue(abs(r[k].shown[0] - r[k - 1].shown[0]) < 0.01f)
        // un mondo del tutto diverso (ARCore ripartito): si resta dove si era
        val far = play(Body({ doubleArrayOf(0.0, 0.0, 0.0) }), 12.0, slip = { doubleArrayOf(if (it > 5) 3.0 else 0.0, 0.0, 0.0) })
        for (o in far) assertEquals(0f, o.shown[0], 0.02f)
    }

    @Test
    fun allontanandosiGliSchermiVengonoDietro() {
        // sei metri avanti: senza limite si attraverserebbe lo schermo, che è a due
        val b = Body({ t -> doubleArrayOf(0.0, (t - 2).coerceIn(0.0, 6.0), 0.0) })
        val w = BodyWalk()
        val r = play(b, 12.0, w, zone = BodyWalk.DESK)
        assertTrue("${r.minOf { it.shown[2] }}", r.minOf { it.shown[2] } > -1.75f)
        assertEquals(-1.4f, r.last().shown[2], 0.03f)
        // e tornando indietro di uno ci si allontana di uno
        val back = play(Body({ t -> doubleArrayOf(0.0, (t - 2).coerceIn(0.0, 6.0) - (t - 9).coerceIn(0.0, 1.0), 0.0) }), 13.0, zone = BodyWalk.DESK)
        assertEquals(-0.4f, back.last().shown[2], 0.04f)
    }

    @Test
    fun ricentrandoGiratiAvantiEDoveSiGuarda() {
        // cammina un po', si gira tutto di 90° a destra, ricentra e fa un passo dove guarda
        val turn = PI / 2
        fun ease(t: Double, a: Double, s: Double) = ((t - a) / s).coerceIn(0.0, 1.0).let { it * it * (3 - 2 * it) }
        val walk = stroll()
        val b = Body(
            hips = { t ->
                val on = 1 - ease(t, 24.0, 1.0)
                walk.hips(minOf(t, 25.0)).let { h -> doubleArrayOf(h[0] * on + 0.6 * ease(t, 30.0, 1.0), h[1] * on, h[2] * on) }
            },
            chest = { t -> doubleArrayOf(turn * ease(t, 26.0, 1.0), 0.0) },
            head = { t -> doubleArrayOf(turn * ease(t, 26.0, 1.0), 0.0) },
            axes = { t -> if (t > 28) turn else 0.0 },
        )
        val w = BodyWalk()
        var done = false
        val r = play(b, 34.0, w) { t -> if (!done && t > 28) { done = true; w.recenter(90f) } }
        // il collo, senza quello che aggiunge la testa: 60 cm avanti a dove si guarda adesso
        val n = around(b, 33.9)
        val o = r.last().shown
        assertEquals(0f, o[0] - n[0], 0.05f)
        assertEquals(-0.6f, o[2] - n[2], 0.05f)
    }

    @Test
    fun ricentrandoMentreLaCameraNonVedeSiRipartePulito() {
        // un metro a destra, poi buio; si ricentra al buio, si fa ancora mezzo metro e torna la luce
        val b = Body({ t -> doubleArrayOf((t - 2).coerceIn(0.0, 1.0) + (t - 7).coerceIn(0.0, 0.5), 0.0, 0.0) })
        val w = BodyWalk()
        var done = false
        val r = play(b, 12.0, w, seen = { it !in 4.0..9.0 }) { t -> if (!done && t > 6) { done = true; w.recenter(0f) } }
        assertEquals(1f, r.last { it.t < 5.9 }.shown[0], 0.05f)
        for (o in r.filter { it.t > 6.1 }) assertEquals("a ${o.t}", 0f, o.shown[0], 0.03f)
    }

    @Test
    fun gliAssiDiArCoreDiventanoQuelliDelTelefono() {
        // telefono in piedi, camera verso -Z di ARCore, un metro più in alto e due più avanti
        val m = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0.5f, 1f, -2f, 1f)
        val rot = FloatArray(9); val pos = FloatArray(3)
        ArBody.toZUp(m, rot, pos)
        assertEquals(listOf(0.5f, 2f, 1f), pos.toList())
        assertEquals("il lato alto del telefono punta in alto", 1f, rot[7], 0f)
        val f = com.rayneodex.hands.PhoneTurn.forward(rot, com.rayneodex.hands.CameraSpot.BODY)!!
        assertEquals(0f, f[0], 1e-6f); assertEquals(1f, f[1], 1e-6f)
        val det = rot[0] * (rot[4] * rot[8] - rot[5] * rot[7]) - rot[1] * (rot[3] * rot[8] - rot[5] * rot[6]) + rot[2] * (rot[3] * rot[7] - rot[4] * rot[6])
        assertEquals("nessuno specchio", 1f, det, 1e-6f)
    }

    @Test
    fun ilCentroSiMetteQuandoIlTelefonoEAlSuoPosto() {
        val w = Worn()
        val hand = FloatArray(9).also { it[8] = 0.8f } // inclinato, come leggendo
        val chest = FloatArray(9).also { it[8] = 0.1f }
        val fired = ArrayList<Double>()
        for (i in 0 until 30 * 100) {
            val t = i / 30.0
            // 4 s in mano, poi al petto con l'ondeggiare di chi sta fermo; a 20 s lo si riprende per 3 s; da 40 s si cammina e ci si ferma
            val lying = t < 4 || t in 20.0..23.0
            val x = if (lying) 0.3 else 0.01 * sin(t * 2)
            val far = (t - 40).coerceIn(0.0, 5.0)
            if (w.settled(if (lying) hand else chest, floatArrayOf(x.toFloat(), far.toFloat(), 1f), 1_000_000_000L + (t * 1e9).toLong())) fired += t
        }
        assertEquals(fired.toString(), 2, fired.size)
        assertEquals(5.4, fired[0], 0.3)
        assertEquals(24.4, fired[1], 0.3)
    }

    private fun like(b: Body, pocket: DoubleArray = b.pocket, swing: ((Double) -> DoubleArray)? = null, drift: Double = 0.0, mount: Double = b.mount) =
        Body(b.hips, b.chest, b.head, mount, b.arYaw, pocket, swing, drift)

    private fun report(name: String, l: List<Run>, mean: Double, most: Double) {
        println("%-36s medio %5.1f mm, massimo %5.1f mm".format(name, rms(l) * 1000, l.maxOf { it.off } * 1000))
        assertTrue("$name: medio ${rms(l)}", rms(l) < mean)
        assertTrue("$name: massimo ${l.maxOf { it.off }}", l.maxOf { it.off } < most)
    }
    private fun go(t: Double) = (t - 1).coerceIn(0.0, 1.0)
    private val rope = doubleArrayOf(0.0, 0.14, 0.08)
    private fun rocking(ahead: Double, side: Double) = { t: Double -> doubleArrayOf(ahead * go(t) * sin(PI * 1.9 * t), side * go(t) * sin(PI * 0.95 * t + 1)) }

    /** Appeso al collo sta più in basso e oscilla: con una lunghezza fissa gli schermi andavano a spasso di 15-25 cm. */
    @Test
    fun appesoAUnLaccio() {
        report("taschino, persona alta", play(like(stroll(), doubleArrayOf(0.06, 0.16, 0.2)), 30.0).filter { it.t > 3 }, 0.012, 0.03)
        report("laccio, oscilla poco", play(like(stroll(), rope, rocking(0.05, 0.05)), 30.0).filter { it.t > 3 }, 0.02, 0.06)
        report("laccio, oscilla tanto", play(like(stroll(), rope, rocking(0.14, 0.10)), 30.0).filter { it.t > 3 }, 0.025, 0.08)
        val w = BodyWalk()
        report("laccio lungo", play(like(stroll(), doubleArrayOf(0.0, 0.16, -0.05), rocking(0.05, 0.05)), 40.0, w).filter { it.t > 3 }, 0.02, 0.07)
        assertEquals("ha capito quanto è lungo", 57f, w.dropCm, 8f)
        report("laccio, da fermi", play(like(Body({ DoubleArray(3) }), rope, rocking(0.05, 0.05)), 20.0).filter { it.t > 3 }, 0.008, 0.015)
    }

    /** Telefono caldo o carico: meno immagini, e in ritardo. */
    @Test
    fun conIlTelefonoRallentato() {
        report("ritardo 120 ms", play(stroll(), 30.0, late = 0.12).filter { it.t > 3 }, 0.015, 0.045)
        report("15 al secondo, 150 ms", play(stroll(), 30.0, every = 32, late = 0.15).filter { it.t > 3 }, 0.015, 0.04)
        report("7 al secondo, 200 ms", play(stroll(), 30.0, every = 72, late = 0.2).filter { it.t > 3 }, 0.02, 0.05)
    }

    @Test
    fun laManoDavantiAllaCamera() {
        report("coperta 0,3 s ogni 2", play(stroll(), 30.0, seen = { it % 2 > 0.3 }).filter { it.t > 3 }, 0.015, 0.045)
        report("coperta 1 s ogni 4", play(stroll(), 30.0, seen = { it % 4 > 1 }).filter { it.t > 3 }, 0.12, 0.35)
    }

    @Test
    fun conSensoriVeri() {
        // l'inclinazione degli occhiali sbaglia di mezzo grado: un po' di gravità sembra movimento
        report("accelerometri imprecisi", play(stroll(), 30.0, tilt = 0.1).filter { it.t > 3 }, 0.015, 0.045)
        report("e col laccio", play(like(stroll(), rope, rocking(0.05, 0.05)), 30.0, tilt = 0.1).filter { it.t > 3 }, 0.025, 0.08)
        val rnd = java.util.Random(9); var x = 0.0; var y = 0.0
        val wobble = List(4000) { x += -0.25 * x + 0.004 * rnd.nextGaussian(); y += -0.25 * y + 0.004 * rnd.nextGaussian(); doubleArrayOf(x, y, 0.0) }
        report("telefono che ballonzola", play(stroll(), 30.0, slip = { wobble[(it * 100).toInt().coerceIn(0, 3999)] }).filter { it.t > 3 }, 0.02, 0.05)
        report("deriva degli occhiali 6 gradi/min", play(like(stroll(), drift = 6 * PI / 180 / 60), 120.0).filter { it.t > 3 }, 0.045, 0.09)
    }

    /** Accese le mani, o finita una telefonata, ARCore ha un mondo nuovo: gli schermi restano dov'erano. */
    @Test
    fun arCoreRiparteSenzaSpostareGliSchermi() {
        val hips = { t: Double -> doubleArrayOf(0.5 * (t - 1).coerceIn(0.0, 1.0), 0.8 * (t - 2).coerceIn(0.0, 1.0) - 0.6 * (t - 12).coerceIn(0.0, 1.0), 0.0) }
        val w = BodyWalk()
        val r = play(Body(hips), 16.0, w, seen = { it !in 6.0..7.8 }, reborn = 6.0)
        for (o in r.filter { it.t in 5.0..11.9 }) { assertEquals("a ${o.t}", 0.5f, o.shown[0], 0.03f); assertEquals("a ${o.t}", -0.8f, o.shown[2], 0.03f) }
        assertEquals("un passo indietro nel mondo nuovo", -0.2f, r.last().shown[2], 0.04f)
        assertEquals(0.5f, r.last().shown[0], 0.05f)
    }

    /** Al buio per tanto tempo: gli schermi tornano piano a distanza normale, invece di restare a un palmo dal naso. */
    @Test
    fun persoDaTantoGliSchermiTornanoAPosto() {
        val r = play(Body({ t -> doubleArrayOf(0.0, (t - 1).coerceIn(0.0, 1.0), 0.0) }), 24.0, seen = { it < 5 })
        assertEquals(-1f, r.last { it.t < 12 }.shown[2], 0.06f)
        assertEquals(0f, r.last().shown[2], 0.03f)
        for (k in 1 until r.size) assertTrue("scatto a ${r[k].t}", abs(r[k].shown[2] - r[k - 1].shown[2]) < 0.03f)
    }
}
