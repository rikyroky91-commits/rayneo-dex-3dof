package com.rayneodex.pose

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 6DoF col telefono in tasca: nessuna camera, solo sensori. Lo spostamento lo dà l'accelerometro degli occhiali, che da solo in pochi secondi
 * sbaglierebbe di metri; ma a ogni passo la gamba col telefono sta ferma un attimo, e lì la velocità è zero: l'errore si azzera e si
 * corregge anche la strada appena fatta (Kalman: posizione, velocità, errore del sensore). In un taschino con la camera coperta vale lo stesso,
 * da fermi.
 *
 * In simulazione (2026-12-25), spostamenti di 84 cm: sbaglia di 8 cm, il 10% peggiore di oltre 20. È molto meno preciso di ARCore
 * ([BodyWalk]), e sporgendosi da fermi non si muove niente: vale come passo solo ciò che muove anche la gamba. In altezza non segue.
 *
 * Solo conti, niente Android. Assi come [PositionSource]: X destra, Z dietro, in metri. Tempi in System.nanoTime.
 */
class PocketWalk {
    // X e Z: posizione e velocità degli occhi, errore dell'accelerometro; una sola incertezza
    private val x = Array(2) { DoubleArray(3) }
    private val p = DoubleArray(9)
    private var t = 0L
    private var has = false

    private var phoneQuiet = 0L
    private var headQuiet = 0L
    private var level = 9.81f
    private var phoneAt = 0L
    private var stillAt = 0L

    /** Dov'era il collo quando ci si è fermati, e quanto gli assi sono stati trascinati dal guinzaglio. */
    private val held = DoubleArray(2)
    private val a = FloatArray(3)
    private val soft = FloatArray(3)
    private val neck = FloatArray(3)
    private val before = FloatArray(3)
    private val shown = FloatArray(2)
    private var lastOut = 0L

    /** Fermi: la posizione è bloccata. */
    val still get() = stillAt != 0L

    @Synchronized
    fun reset() {
        has = false
        shown.fill(0f)
        held.fill(0.0)
        stillAt = 0L; headQuiet = 0L; phoneQuiet = 0L; phoneAt = 0L
        lastOut = 0L
    }

    /** Il telefono all'istante [at]: quanto gira (rad/s) e quanto è forte l'accelerazione che sente, gravità compresa. */
    @Synchronized
    fun phone(at: Long, spin: Float, force: Float) {
        level += (force - level) * 0.02f
        val quiet = spin < SPIN && abs(force - level) < SHAKE
        if (!quiet) phoneQuiet = 0L else if (phoneQuiet == 0L) phoneQuiet = at
        phoneAt = at
    }

    /** Avanza fino a [now] con le accelerazioni [m] degli occhiali. [neckAt] = spostamento degli occhi dovuto alla rotazione della testa. */
    @Synchronized
    fun run(now: Long, m: Motion, zone: BodyWalk.Zone, neckAt: (Long, FloatArray) -> Unit) {
        val end = now - Motion.STEP
        if (!has || end - t > 500_000_000L || t > now) {
            if (!m.at(end, a)) return
            // ripartenza (o sensori spariti per un po'): si resta dov'era il collo
            neckAt(end, neck)
            for (i in 0..1) { x[i][0] = held[i] + neck[2 * i]; x[i][1] = 0.0; if (!has) x[i][2] = 0.0 }
            p.fill(0.0); p[0] = 1e-6; p[4] = 1e-4; p[8] = BIAS * BIAS
            t = end
            has = true
            return
        }
        while (t + Motion.STEP <= end) {
            t += Motion.STEP
            if (!m.at(t, a)) { headQuiet = 0L; continue }
            step(m.spin, neckAt)
        }
        leash(zone)
    }

    private fun step(spin: Float, neckAt: (Long, FloatArray) -> Unit) {
        val dt = Motion.STEP / 1e9
        for (i in 0..1) {
            val v = x[i]
            val acc = a[2 * i] - v[2]
            v[0] += v[1] * dt + acc * dt * dt / 2
            v[1] += acc * dt
        }
        // P = F P F' + Q, con F = [1 dt -dt²/2; 0 1 -dt; 0 0 1]
        val c = dt * dt / 2
        val r = p.copyOf()
        for (j in 0..2) {
            r[j] = p[j] + dt * p[3 + j] - c * p[6 + j]
            r[3 + j] = p[3 + j] - dt * p[6 + j]
        }
        for (i in 0..2) {
            p[3 * i] = r[3 * i] + dt * r[3 * i + 1] - c * r[3 * i + 2]
            p[3 * i + 1] = r[3 * i + 1] - dt * r[3 * i + 2]
            p[3 * i + 2] = r[3 * i + 2]
        }
        p[4] += 0.02 * dt
        p[8] += 1e-3 * dt

        for (i in 0..2) soft[i] += 0.3f * (a[i] - (if (i == 1) 0f else x[i / 2][2].toFloat()) - soft[i])
        val calm = sqrt(soft[0] * soft[0] + soft[1] * soft[1] + soft[2] * soft[2]) < CALM && spin < 60f
        if (!calm) headQuiet = 0L else if (headQuiet == 0L) headQuiet = t
        val byLeg = phoneQuiet != 0L && t - phoneQuiet > LEG_NS && t - phoneAt < 100_000_000L
        // camminando la testa sobbalza sempre: mezzo secondo di quiete vuol dire che si è fermi, anche se la gamba dondola
        val byHead = headQuiet != 0L && t - headQuiet > HEAD_NS
        neckAt(t, neck)
        if (!byLeg && !byHead) {
            stillAt = 0L
            return
        }
        neckAt(t - TURN_NS, before)
        // girando in fretta la testa gli occhi si muovono davvero: quella parte si sa, ma con un po' di ritardo
        val doubt = 0.02 + 0.004 * spin
        val s = p[4] + doubt * doubt
        val k = doubleArrayOf(p[1] / s, p[4] / s, p[7] / s)
        for (i in 0..1) {
            val e = (neck[2 * i] - before[2 * i]) / (TURN_NS / 1e9) - x[i][1]
            for (j in 0..2) x[i][j] += k[j] * e
        }
        val row = doubleArrayOf(p[3], p[4], p[5])
        for (i in 0..2) for (j in 0..2) p[3 * i + j] -= k[i] * row[j]
        if (stillAt == 0L) stillAt = t
        if (t - stillAt < SETTLE_NS) for (i in 0..1) held[i] = x[i][0] - neck[2 * i]
        else for (i in 0..1) x[i][0] = held[i] + neck[2 * i]
    }

    /** Oltre una certa distanza gli schermi vengono dietro, come con la camera. */
    private fun leash(z: BodyWalk.Zone) {
        val ox = x[0][0] - neck[0]
        val oz = x[1][0] - neck[2]
        val ahead = min(oz, 0.0)
        val r = hypot(ox, ahead)
        val k = if (r > z.reach) 1 - z.reach / r else 0.0
        pull(0, ox * k)
        pull(1, if (oz > z.back) oz - z.back else ahead * k)
    }

    private fun pull(i: Int, by: Double) {
        x[i][0] -= by
        held[i] -= by
    }

    /** Spostamento del collo a [now], più [more] secondi di anticipo. Falso finché non si sa niente. */
    @Synchronized
    fun offset(now: Long, out: FloatArray, neckNow: FloatArray, more: Float): Boolean {
        if (!has) return false
        val dt = if (lastOut == 0L) 0f else ((now - lastOut) / 1e9f).coerceIn(0f, 0.1f)
        lastOut = now
        val k = 1 - kotlin.math.exp(-dt / SMOOTH)
        val ahead = ((now - t) / 1e9).coerceIn(0.0, 0.1) + more + SMOOTH
        for (i in 0..1) {
            val to = if (stillAt != 0L) held[i] else x[i][0] - neck[2 * i] + (x[i][1] * ahead).coerceIn(-0.2, 0.2)
            shown[i] += k * (to.toFloat() - shown[i])
        }
        out[0] = shown[0]; out[1] = 0f; out[2] = shown[1]
        return true
    }

    /** Spostamento in cm, per il registro. */
    @Synchronized
    fun text() = "%.0f %.0f%s".format(shown[0] * 100, shown[1] * 100, if (still) " fermo" else "")

    private companion object {
        const val SPIN = 0.12f
        const val SHAKE = 0.5f
        const val CALM = 0.3f
        const val LEG_NS = 120_000_000L
        const val HEAD_NS = 500_000_000L
        const val SETTLE_NS = 150_000_000L
        const val TURN_NS = 50_000_000L
        const val BIAS = 0.1
        const val SMOOTH = 0.04f
    }
}
