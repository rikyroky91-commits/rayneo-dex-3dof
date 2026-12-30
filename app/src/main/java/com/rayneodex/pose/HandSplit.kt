package com.rayneodex.pose

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Accelerazioni degli ultimi istanti, medie di 10 ms, in un riferimento fermo e senza gravità. La camera è in ritardo: quando
 * arriva il viso serve sapere cosa succedeva allora.
 */
class Motion {
    private val at = LongArray(SIZE)
    private val v = FloatArray(SIZE * 3)
    private var n = 0
    private var bucket = 0L
    private var count = 0
    private val sum = FloatArray(3)
    /** Ogni passo completo, per il diario: istante e accelerazione. */
    @Volatile var each: ((Long, FloatArray) -> Unit)? = null
    /** Spento non costa niente. */
    @Volatile var on = false
    /** Quanto in fretta gira la testa, in gradi al secondo. */
    @Volatile var spin = 0f

    @Synchronized
    fun add(t: Long, x: Float, y: Float, z: Float) {
        val b = t / STEP
        if (b != bucket) {
            if (count > 0) {
                val i = n++ % SIZE
                at[i] = bucket
                for (k in 0..2) v[i * 3 + k] = sum[k] / count
                each?.invoke(bucket * STEP, v.copyOfRange(i * 3, i * 3 + 3))
            }
            bucket = b
            count = 0
            sum.fill(0f)
        }
        sum[0] += x; sum[1] += y; sum[2] += z
        count++
    }

    /** Falso se in quel momento (entro 40 ms) non c'erano dati. */
    @Synchronized
    fun at(t: Long, out: FloatArray): Boolean {
        val b = t / STEP
        var best = -1
        for (i in 0 until minOf(n, SIZE)) if (best < 0 || abs(at[i] - b) < abs(at[best] - b)) best = i
        if (best < 0 || abs(at[best] - b) > 4) {
            out.fill(0f)
            return false
        }
        for (k in 0..2) out[k] = v[best * 3 + k]
        return true
    }

    companion object {
        const val STEP = 10_000_000L
        private const val SIZE = 80
    }
}

/**
 * Telefono in mano: la camera vede solo la distanza tra viso e telefono, non chi dei due si è mosso. Lo dicono gli
 * accelerometri, uno negli occhiali e uno nel telefono: un filtro di Kalman tiene posizione, velocità ed errore del sensore di
 * tutti e due, e la camera ne tiene ferma la differenza. A cose ferme le velocità tornano a zero, se no l'errore cresce.
 * In simulazione (2026-12-22), spostando solo il telefono: da 6,5 a 1,3 cm di errore. Quando si muovono insieme sbaglia di più, e in
 * quel che resta la testa torna piano al centro.
 *
 * Solo conti, niente Android. Assi come [PositionSource]: X destra, Y alto, Z dietro, in metri; tre assi, una sola incertezza.
 */
class HandSplit {
    // per ogni asse: testa (posizione, velocità, errore dell'accelerometro) e telefono (gli stessi)
    private val x = Array(3) { DoubleArray(6) }
    private val p = Array(6) { DoubleArray(6) }
    private val f = Array(6) { DoubleArray(6) }
    private val tmp = Array(6) { DoubleArray(6) }
    private val gain = DoubleArray(6)
    private val h = DoubleArray(6)
    private val pull = Array(2) { FloatArray(3) }
    private val quiet = FloatArray(2)
    private val past = Array(PAST) { FloatArray(3) }
    private val pastT = LongArray(PAST)
    private var seen = 0
    private var lastT = 0L
    private var strange = 0
    private val ah = FloatArray(3)
    private val ap = FloatArray(3)

    /** Di quanto si è mossa la testa dal ricentro. */
    val head = FloatArray(3)
    /** E il telefono, per il registro. */
    val phone = FloatArray(3)

    /** Si riparte con la testa in [at]; [apart] = viso rispetto al telefono. Gli errori dei sensori già imparati restano. */
    fun start(at: FloatArray, apart: FloatArray, t: Long) {
        val fresh = lastT == 0L
        for (i in 0..2) {
            x[i][0] = at[i].toDouble(); x[i][1] = 0.0
            x[i][3] = (at[i] - apart[i]).toDouble(); x[i][4] = 0.0
            if (fresh) { x[i][2] = 0.0; x[i][5] = 0.0 }
        }
        val b = if (fresh) 0.09 else maxOf(p[2][2], p[5][5], 0.0025)
        for (r in p) r.fill(0.0)
        for (o in intArrayOf(0, 3)) { p[o][o] = if (o == 0) 1e-4 else 1e-2; p[o + 1][o + 1] = 1e-3; p[o + 2][o + 2] = b }
        for (a in pull) a.fill(0f)
        quiet.fill(0f)
        seen = 0
        strange = 0
        lastT = t
        report()
    }

    fun reset() {
        lastT = 0L
    }

    /** Viso visto all'istante [t]. [headAt] e [phoneAt] danno le accelerazioni di allora. */
    fun face(apart: FloatArray, t: Long, headAt: (Long, FloatArray) -> Unit, phoneAt: (Long, FloatArray) -> Unit) {
        if (lastT == 0L || t - lastT !in 1..500_000_000L) {
            // perso di vista: la testa resta dov'era
            start(head, apart, t)
            return
        }
        var at = lastT
        while (at < t) {
            val step = minOf(Motion.STEP, t - at)
            headAt(at, ah)
            phoneAt(at, ap)
            predict(step / 1e9)
            at += step
        }
        lastT = t
        var off = 0.0
        for (i in 0..2) { val e = apart[i] - (x[i][0] - x[i][3]); off += e * e }
        if (sqrt(off) > JUMP) {
            // un altro viso, o la camera si è sbagliata: se insiste si sposta il telefono, non gli schermi
            if (++strange >= 6) start(floatArrayOf(x[0][0].toFloat(), x[1][0].toFloat(), x[2][0].toFloat()), apart, t)
            return
        }
        strange = 0
        h.fill(0.0); h[0] = 1.0; h[3] = -1.0
        correct(CAMERA) { apart[it].toDouble() }

        pastT[seen % PAST] = t
        apart.copyInto(past[seen++ % PAST])
        if (seen >= PAST) {
            // tra viso e telefono non cambia niente: sono fermi tutti e due
            var d = 0f
            for (i in 0..2) {
                var a = 0f; var b = 0f
                for (k in 0 until EDGE) { a += past[(seen + k) % PAST][i]; b += past[(seen + PAST - 1 - k) % PAST][i] }
                d += (a - b) * (a - b)
            }
            val span = (t - pastT[seen % PAST]) / 1e9f * (PAST - EDGE) / (PAST - 1)
            val v = sqrt(d) / EDGE / span
            if (v < 0.03f) { rest(1, 0.02); rest(4, 0.02) }
        }
        if (quiet[0] > 0.35f) rest(1, 0.02)
        if (quiet[1] > 0.35f) rest(4, 0.02)
        // da seduti si resta attorno al centro
        h.fill(0.0); h[0] = 1.0
        correct(1.5) { 0.0 }
        // da seduti la testa non va più in là di così: il resto è errore, preso muovendo insieme testa e telefono. Il 2026-12-30 era arrivato a 86 cm, con gli
        // schermi storti e ingranditi
        val far = sqrt((0..2).sumOf { x[it][0] * x[it][0] })
        if (far > REACH) for (i in 0..2) {
            val back = x[i][0] * (1 - REACH / far)
            x[i][0] -= back; x[i][3] -= back
            x[i][1] *= 0.8; x[i][4] *= 0.8
        }
        report()
    }

    /** Ritorno lento al centro: gli schermi si spostano insieme al telefono, così la camera non se ne accorge. */
    fun shift(i: Int, by: Float) {
        x[i][0] += by.toDouble()
        x[i][3] += by.toDouble()
        report()
    }

    private fun report() {
        for (i in 0..2) { head[i] = x[i][0].toFloat(); phone[i] = x[i][3].toFloat() }
    }

    private fun rest(which: Int, sure: Double) {
        h.fill(0.0); h[which] = 1.0
        correct(sure) { 0.0 }
    }

    private fun predict(dt: Double) {
        val keep = kotlin.math.exp(-dt / 8.0)
        for (r in f) r.fill(0.0)
        for (o in intArrayOf(0, 3)) {
            val a = if (o == 0) ah else ap
            val w = o / 3
            var still = 0f
            for (i in 0..2) {
                val real = a[i] - x[i][o + 2]
                x[i][o] += x[i][o + 1] * dt + real * dt * dt / 2
                x[i][o + 1] = x[i][o + 1] * keep + real * dt
                pull[w][i] += ((real - pull[w][i]) * (dt / 0.1)).toFloat()
                still += pull[w][i] * pull[w][i]
            }
            quiet[w] = if (sqrt(still) < if (w == 0) 0.10f else 0.17f) quiet[w] + dt.toFloat() else 0f
            f[o][o] = 1.0; f[o][o + 1] = dt; f[o][o + 2] = -dt * dt / 2
            f[o + 1][o + 1] = keep; f[o + 1][o + 2] = -dt
            f[o + 2][o + 2] = 1.0
        }
        for (i in 0..5) for (j in 0..5) { var s = 0.0; for (m in 0..5) s += f[i][m] * p[m][j]; tmp[i][j] = s }
        for (i in 0..5) for (j in 0..5) { var s = 0.0; for (m in 0..5) s += tmp[i][m] * f[j][m]; p[i][j] = s }
        for (o in intArrayOf(0, 3)) {
            p[o][o] += 1e-7 * dt
            p[o + 1][o + 1] += 3.2e-5 * dt
            p[o + 2][o + 2] += 9e-4 * dt
        }
    }

    private inline fun correct(sure: Double, want: (Int) -> Double) {
        var s = sure * sure
        for (i in 0..5) { var g = 0.0; for (j in 0..5) g += p[i][j] * h[j]; gain[i] = g }
        for (i in 0..5) s += h[i] * gain[i]
        for (a in 0..2) {
            var e = want(a)
            for (i in 0..5) e -= h[i] * x[a][i]
            for (i in 0..5) x[a][i] += gain[i] / s * e
        }
        for (i in 0..5) for (j in 0..5) tmp[i][j] = p[i][j] - gain[i] * gain[j] / s
        for (i in 0..5) for (j in 0..5) p[i][j] = tmp[i][j]
    }

    private companion object {
        const val CAMERA = 0.008
        const val JUMP = 0.25
        const val REACH = 0.3
        const val PAST = 14
        const val EDGE = 5
    }
}
