package com.rayneodex.pose

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * 6DoF col telefono appoggiato: la camera dice dov'è la testa senza derive, ma tardi e tremando; l'accelerometro degli occhiali dice
 * subito come si muove, ma da solo scappa via. Un filtro di Kalman per asse tiene posizione, velocità ed errore
 * dell'accelerometro; [ahead] porta l'ultima immagine fino a adesso. Così sporgendosi gli schermi restano fermi nello spazio
 * invece di inseguire.
 *
 * Solo conti, niente Android. Assi come [PositionSource], in metri.
 */
class HeadGlide {
    /** Per asse: posizione, velocità, errore dell'accelerometro. */
    private val x = Array(3) { DoubleArray(3) }
    private val p = Array(3) { DoubleArray(9) }
    private val a = FloatArray(3)
    private var lastT = 0L
    private val v = DoubleArray(3)

    val ready get() = lastT != 0L

    fun pos(i: Int) = x[i][0].toFloat()
    val speed get() = kotlin.math.sqrt(x[0][1] * x[0][1] + x[1][1] * x[1][1] + x[2][1] * x[2][1]).toFloat()

    fun reset() {
        lastT = 0L
    }

    /** L'errore dell'accelerometro già imparato resta. */
    fun start(at: FloatArray, t: Long) {
        for (i in 0..2) {
            val known = p[i][8] in 1e-9..0.04
            x[i][0] = at[i].toDouble()
            x[i][1] = 0.0
            if (!known) x[i][2] = 0.0
            val b = if (known) p[i][8] else 0.04
            p[i].fill(0.0)
            p[i][0] = 1e-5; p[i][4] = 1e-3; p[i][8] = b
        }
        lastT = t
    }

    /** Il centro si è spostato di [by]: gli schermi no. */
    fun shift(i: Int, by: Float) {
        x[i][0] -= by.toDouble()
    }

    /** Testa vista in [at] all'istante [t]. */
    fun seen(at: FloatArray, t: Long, m: Motion) {
        if (lastT == 0L || t - lastT !in 1..500_000_000L) return start(at, t)
        var from = lastT
        while (from < t) {
            val step = minOf(Motion.STEP, t - from)
            m.at(from, a)
            // girando in fretta il sensore, che non sta in mezzo agli occhi, sente anche il giro: ci si fida di più della camera
            val noise = if (m.spin > 30f) SHAKE * 25 else SHAKE
            for (i in 0..2) predict(i, step / 1e9, noise)
            from += step
        }
        lastT = t
        for (i in 0..2) {
            val q = p[i]
            val r = if (i == 2) DEPTH else SIDE
            val s = q[0] + r * r
            val g0 = q[0] / s; val g1 = q[3] / s; val g2 = q[6] / s
            val e = at[i] - x[i][0]
            x[i][0] += g0 * e; x[i][1] += g1 * e; x[i][2] += g2 * e
            val q0 = q[0]; val q1 = q[1]; val q2 = q[2]
            q[0] -= g0 * q0; q[1] -= g0 * q1; q[2] -= g0 * q2
            q[3] -= g1 * q0; q[4] -= g1 * q1; q[5] -= g1 * q2
            q[6] -= g2 * q0; q[7] -= g2 * q1; q[8] -= g2 * q2
        }
    }

    private fun predict(i: Int, dt: Double, noise: Double) {
        val s = x[i]
        val real = a[i] - s[2]
        s[0] += s[1] * dt + real * dt * dt / 2
        s[1] += real * dt
        val q = p[i]
        // F = [1 dt -dt²/2; 0 1 -dt; 0 0 1]
        val h = -dt * dt / 2
        for (c in 0..2) {
            q[c] += dt * q[3 + c] + h * q[6 + c]
            q[3 + c] -= dt * q[6 + c]
        }
        for (r in 0..2) {
            q[3 * r] += dt * q[3 * r + 1] + h * q[3 * r + 2]
            q[3 * r + 1] -= dt * q[3 * r + 2]
        }
        q[4] += noise * dt
        q[8] += DRIFT * dt
    }

    /** Quanto si è spostata la testa dall'ultima immagine a [now] e nei [more] secondi dopo. */
    fun ahead(now: Long, more: Float, m: Motion, out: FloatArray) {
        for (i in 0..2) { v[i] = x[i][1]; out[i] = 0f }
        var from = lastT
        val end = minOf(now, lastT + REACH)
        while (from < end) {
            val step = minOf(Motion.STEP, end - from)
            val dt = step / 1e9
            val known = m.at(from, a)
            for (i in 0..2) {
                val real = if (known) a[i] - x[i][2] else 0.0
                out[i] += (v[i] * dt + real * dt * dt / 2).toFloat()
                v[i] += real * dt
            }
            from += step
        }
        for (i in 0..2) out[i] += (v[i] * more).toFloat()
    }

    private companion object {
        const val SIDE = 0.0025
        /** La distanza viene dalla larghezza del viso: più incerta. */
        const val DEPTH = 0.007
        const val SHAKE = 6e-4
        const val DRIFT = 4e-4
        const val REACH = 300_000_000L
    }
}

/**
 * Da che parte è girato il telefono rispetto a chi guarda. Finora si dava per scontato che gli stesse proprio davanti: con il telefono
 * di lato, sporgendosi in avanti gli schermi andavano anche di traverso. Gli stessi spostamenti li sente l'accelerometro degli
 * occhiali, nei loro assi: confrontando i due si trova l'angolo, e anche se i due raccontano davvero la stessa cosa.
 */
class SeatAngle {
    private val at = LongArray(SIZE)
    private val px = FloatArray(SIZE)
    private val pz = FloatArray(SIZE)
    private var n = 0
    private var skip = 0
    private val a = FloatArray(3)

    private var re = 0.0
    private var im = 0.0
    private var head = 0.0
    private var cam = 0.0

    /** Quanto vanno d'accordo, da 0 a 1. */
    val agree get() = if (head < 1e-9 || cam < 1e-9) 0f else (hypot(re, im) / kotlin.math.sqrt(head * cam)).toFloat()
    private val enough get() = head > ENOUGH

    /** Falso se si è visto abbastanza da sapere che i due non vanno d'accordo. */
    val fits get() = !enough || (agree > 0.6f && abs(atan2(im, re)) < 1.4)

    /** Di quanto vanno girati gli assi della camera, in radianti; 0 se non si sa ancora. */
    val angle get() = if (enough && agree > 0.8f) atan2(im, re).toFloat() else 0f

    fun reset() {
        n = 0
        re = 0.0; im = 0.0; head = 0.0; cam = 0.0
    }

    /** Il centro è cambiato: le posizioni di prima non si possono confrontare con quelle di dopo. */
    fun cut() {
        n = 0
    }

    /** Gli assi sono stati girati di [by]: quello che si sapeva vale ancora. */
    fun turned(by: Float) {
        val c = cos(-by.toDouble()); val s = sin(-by.toDouble())
        val r = re * c - im * s
        im = re * s + im * c
        re = r
        n = 0
    }

    /** Testa vista in ([x], [z]) all'istante [t]. */
    fun seen(x: Float, z: Float, t: Long, m: Motion) {
        if (n > 0 && t - at[(n - 1) % SIZE] !in 1..120_000_000L) n = 0
        val i = n++ % SIZE
        at[i] = t; px[i] = x; pz[i] = z
        if (++skip % 3 != 0 || m.spin > 40f) return
        val b = find(t - SPAN) ?: return
        val c = find(t - 2 * SPAN) ?: return
        // differenza seconda delle posizioni = accelerazioni pesate a triangolo: niente velocità né centro da conoscere
        val cx = px[i] - 2 * px[b] + px[c]
        val cz = pz[i] - 2 * pz[b] + pz[c]
        var mx = 0.0; var mz = 0.0
        val sec = Motion.STEP / 1e9
        var k = at[c]
        while (k < t) {
            if (!m.at(k, a)) return
            val w = (SPAN - abs(k - at[b])) / 1e9
            if (w > 0) { mx += a[0] * w * sec; mz += a[2] * w * sec }
            k += Motion.STEP
        }
        if (hypot(mx, mz) < MOVED && hypot(cx, cz) < MOVED) return
        val keep = 0.995
        re = re * keep + mx * cx + mz * cz
        im = im * keep + mx * cz - mz * cx
        head = head * keep + mx * mx + mz * mz
        cam = cam * keep + cx * cx + cz * cz
    }

    private fun find(t: Long): Int? {
        var best = -1
        for (k in 0 until minOf(n, SIZE)) if (best < 0 || abs(at[k] - t) < abs(at[best] - t)) best = k
        return if (best >= 0 && abs(at[best] - t) < 20_000_000L) best else null
    }

    companion object {
        private const val SIZE = 40
        private const val SPAN = 200_000_000L
        private const val MOVED = 0.02
        private const val ENOUGH = 0.02
        const val MAX_STEP = (4 * PI / 180).toFloat() // radianti al secondo
    }
}
