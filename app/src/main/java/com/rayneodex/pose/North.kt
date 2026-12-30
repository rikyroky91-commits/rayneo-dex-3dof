package com.rayneodex.pose

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Bussola degli occhiali come riferimento fisso dell'imbardata: quello che la gravità fa per su e giù, il campo terrestre lo fa per destra e sinistra.
 * Dalla prima registrazione a occhiali indossati (2026-12-30): negli assi del giroscopio il campo è (y, -x, z) della bussola meno un ferro fisso degli occhiali;
 * tolto quello restano 49,9 ± 0,5 µT inclinati di 59 ± 0,8 gradi, cioè il campo terrestre. Quel giorno il giroscopio partiva con 0,9 °/s di errore attorno alla
 * verticale, che la gravità non vede: 38 gradi in 43 secondi. Ripassando la registrazione, con questo riferimento lo scarto resta sotto ai 4.
 *
 * Il ferro si impara girando la testa ([learn]): girandosi, il campo letto deve ruotare al contrario del giroscopio. Si usa solo se i conti tornano ([fit]) e se il campo
 * è grande e inclinato come al solito; vicino a una calamita, o su occhiali con gli assi diversi, non fa niente e tutto resta come senza.
 *
 * Solo conti. Radianti e radianti al secondo, µT, tempi in ns; assi del giroscopio; il mondo è quello di [OrientationFilter] (Z in alto).
 */
class North {
    /** Ferro imparato l'altra volta, da cui ripartire. */
    @Volatile var saved: FloatArray? = null
        set(v) { field = v; prior = v ?: GUESS; h = prior.copyOf() }
    /** Ferro da ricordare: null finché non lo si conosce bene. */
    @Volatile var learned: FloatArray? = null
        private set
    /** Sta tenendo ferma l'imbardata. */
    @Volatile var on = false
        private set
    /** Scarto dell'imbardata dal riferimento, gradi (diario). */
    @Volatile var offDeg = 0f
        private set
    /** Quanto girare l'imbardata adesso, rad/s. */
    var turn = 0f
        private set
    /** Testa che si sposta per casa: il campo cambia da un punto all'altro, quindi si corregge più piano. */
    @Volatile var loose = false
    /** Ogni blocco finito, per il diario: velocità (gradi/s), campo com'è letto, accelerometro. */
    var log: ((Long, FloatArray, FloatArray, FloatArray) -> Unit)? = null

    private var h = GUESS.copyOf()
    private val n = Array(3) { DoubleArray(3) }
    private val v = DoubleArray(3)
    /** Seconda serie di equazioni: la parte verticale del campo è sempre la stessa (quarta incognita). Girandosi di lato il ferro lungo la verticale non si vede. */
    private val up4 = Array(4) { DoubleArray(4) }
    private val v4 = DoubleArray(4)
    /** Quanto conta il ferro da cui si parte. */
    private var weight = 0.01
    private var yy = 0.0
    private var moved = 0
    private var fit = 0.0
    private var trusted = false
    private var first = true
    /** Ferro da cui si è partiti: [saved] o [GUESS]. */
    private var prior = GUESS
    /** Blocchi di fila in cui, con un ferro noto, il campo è quello terrestre; e quanti ne servono. */
    private var likely = 0
    private var need = SURE
    /** L'ultimo campo letto era quello solito: vicino a una calamita non si impara. */
    private var fine = true

    // blocco in corso
    private var count = 0
    private var fields = 0
    private var from = 0L
    private val sw = DoubleArray(3)
    private val sa = DoubleArray(3)
    private val sm = DoubleArray(3)
    private val sr = DoubleArray(9)
    private val srm = DoubleArray(3)
    // blocco prima
    private var pt = 0L
    private var pw: FloatArray? = null
    private var pm = FloatArray(3)

    /** Di quanto pende la verticale di [OrientationFilter] rispetto alla gravità misurata, mediata su [LEAN_S]: un errore del giroscopio la inclina, e col campo a 59 gradi 2,7 gradi di pendenza ne fanno 4,5 di nord falso. */
    private var leanX = 0f
    private var leanY = 0f

    private var anchor = Float.NaN
    private var size = 0f
    private var dip = 0f
    private var lastSize = 0f
    private var lastDip = 0f
    private var goodT = 0L
    private var steady = 0

    /** Buco nei dati o partenza: il ferro e il riferimento restano buoni, il blocco a metà no. */
    fun gap() {
        clear(); pw = null; turn = 0f
    }

    /** Si riparte da un'orientazione qualsiasi: anche il riferimento è da rifare. */
    fun reset() {
        gap(); first = true; likely = 0; need = SURE; fine = true; anchor = Float.NaN; size = 0f; on = false; steady = 0; leanX = 0f; leanY = 0f
    }

    private fun clear() {
        count = 0; fields = 0
        sw.fill(0.0); sa.fill(0.0); sm.fill(0.0); sr.fill(0.0); srm.fill(0.0)
    }

    /**
     * Ogni campione: [w] giroscopio corretto, [a] accelerometro, [m] campo se è arrivato adesso, [r] orientazione (corpo → mondo, per righe).
     * Ritorna quanto errore del giroscopio attorno alla verticale si è scoperto (rad/s, da aggiungere al bias), di solito 0.
     */
    fun add(t: Long, w: FloatArray, a: FloatArray, m: FloatArray?, r: FloatArray): Float {
        if (count == 0) from = t
        count++
        for (i in 0..2) { sw[i] += w[i].toDouble(); sa[i] += a[i].toDouble() }
        if (m != null) {
            fields++
            for (i in 0..2) {
                sm[i] += m[i].toDouble()
                srm[i] += (r[3 * i] * m[0] + r[3 * i + 1] * m[1] + r[3 * i + 2] * m[2]).toDouble()
            }
            for (i in 0..8) sr[i] += r[i].toDouble()
        }
        if (t - from < BLOCK_NS) return 0f
        if (fields == 0) { clear(); pw = null; turn = 0f; if (t - goodT > LOST_NS) on = false; return 0f }
        val bw = FloatArray(3) { (sw[it] / count).toFloat() }
        val bm = FloatArray(3) { (sm[it] / fields).toFloat() }
        log?.invoke(t, FloatArray(3) { Math.toDegrees(bw[it].toDouble()).toFloat() }, floatArrayOf(-bm[1], bm[0], bm[2]), FloatArray(3) { (sa[it] / count).toFloat() })
        val rm = FloatArray(3) { (srm[it] / fields).toFloat() }
        val rr = FloatArray(9) { (sr[it] / fields).toFloat() }
        val g = FloatArray(3) { i -> (0..2).sumOf { rr[3 * i + it] * sa[it] }.toFloat() }
        clear()
        val old = pw
        val dt = (t - pt) / 1e9f
        val l = len(g)
        if (old != null && dt < 0.3f && l > 0f) { leanX += (g[0] / l - leanX) * dt / LEAN_S; leanY += (g[1] / l - leanY) * dt / LEAN_S }
        if (len(bm) > ABSURD) {
            // calamita vicinissima (la custodia, un altoparlante): quello che si è letto fin qui può esserne già sporcato
            if (trusted) { prior = h.copyOf(); weight = 0.2 }
            forget()
            pt = t; pw = null; pm = bm; first = false; likely = 0
            return judge(t, 0.125f, len(bw), rm, rr)
        }
        if (!trusted) early(rm, rr)
        if (old != null && dt < 0.3f && (!trusted || fine)) learn(FloatArray(3) { (old[it] + bw[it]) / 2 * dt }, bm, rm, rr)
        pt = t; pw = bw; pm = bm
        return judge(t, if (old == null || dt > 0.3f) 0.125f else dt, len(bw), rm, rr)
    }

    /**
     * Se con un ferro già noto il campo è quello terrestre ci si fida subito: imparando da capo passavano 20 secondi, e 16 gradi. [learn] intanto controlla.
     * Si riprova finché non ci si fida: il 2026-12-30 gli occhiali sono partiti accanto a una calamita, l'unica prova è fallita, e il ferro imparato lì
     * ha portato via l'immagine di 8 gradi tre minuti dopo.
     */
    private fun early(rm: FloatArray, rr: FloatArray) {
        val own = saved
        val guess = known(rm, rr, GUESS)
        val best = when {
            own != null && len(floatArrayOf(own[0] - GUESS[0], own[1] - GUESS[1], own[2] - GUESS[2])) < 10f -> if (known(rm, rr, own)) own else if (guess) GUESS else null
            guess -> GUESS
            own != null && len(world(rm, rr, own)) in 22f..68f && first -> own
            else -> null
        }
        val now = first
        first = false
        likely = if (best == null) 0 else likely + 1
        if (now && best == null) weight = 1e-5
        if (best == null || !now && likely < need) return
        if (!now) { forget(); need *= 4 }
        prior = best
        h = best.copyOf()
        weight = if (best === own) 0.2 else 0.01
        anchor = Float.NaN; size = 0f
        trusted = true
    }

    private fun known(rm: FloatArray, rr: FloatArray, k: FloatArray): Boolean { val b = world(rm, rr, k); return len(b) in 46f..54f && tilt(b) in 0.96f..1.1f }

    /** Le equazioni messe insieme fin qui non valgono più. */
    private fun forget() {
        for (r in n) r.fill(0.0)
        for (r in up4) r.fill(0.0)
        v.fill(0.0); v4.fill(0.0)
        yy = 0.0; change = 0.0; moved = 0; fit = 0.0
    }

    /** Campo nel mondo, tolto il ferro [k] e raddrizzato sulla gravità misurata. */
    private fun world(rm: FloatArray, rr: FloatArray, k: FloatArray): FloatArray {
        val b = FloatArray(3) { rm[it] - rr[3 * it] * k[0] - rr[3 * it + 1] * k[1] - rr[3 * it + 2] * k[2] }
        return floatArrayOf(b[0] - leanX * b[2], b[1] - leanY * b[2], b[2] + leanX * b[0] + leanY * b[1])
    }

    /** [q] = di quanto si è girati dal blocco prima. Campo che cambia = -q × (campo - ferro): tre equazioni in tre incognite, sommate nel tempo. */
    private fun learn(q: FloatArray, bm: FloatArray, rm: FloatArray, rr: FloatArray) {
        val row = floatArrayOf(rr[6], rr[7], rr[8], 1f)
        for (i in 0..3) {
            v4[i] = v4[i] * KEEP + 0.002 * row[i] * rm[2]
            for (j in 0..3) up4[i][j] = up4[i][j] * KEEP + 0.002 * row[i] * row[j]
        }
        val d = FloatArray(3) { bm[it] - pm[it] }
        if (len(q) !in LEAST..MOST || len(d) > 12f) return
        val mid = FloatArray(3) { (bm[it] + pm[it]) / 2 }
        val y = floatArrayOf(d[0] + q[1] * mid[2] - q[2] * mid[1], d[1] + q[2] * mid[0] - q[0] * mid[2], d[2] + q[0] * mid[1] - q[1] * mid[0])
        val x = arrayOf(floatArrayOf(0f, -q[2], q[1]), floatArrayOf(q[2], 0f, -q[0]), floatArrayOf(-q[1], q[0], 0f))
        for (i in 0..2) { for (j in 0..2) n[i][j] *= KEEP; v[i] *= KEEP }
        yy = yy * KEEP + y.sumOf { (it * it).toDouble() }
        change = change * KEEP + d.sumOf { (it * it).toDouble() }
        for (k in 0..2) for (i in 0..2) {
            v[i] += (x[k][i] * y[k]).toDouble()
            for (j in 0..2) n[i][j] += (x[k][i] * x[k][j]).toDouble()
        }
        if (++moved % 8 != 0) return
        val next = solve(
            Array(4) { i -> DoubleArray(4) { j -> up4[i][j] + (if (i < 3 && j < 3) n[i][j] else 0.0) + if (i != j) 0.0 else if (i < 3) weight else 1e-9 } },
            DoubleArray(4) { v4[it] + if (it < 3) v[it] + weight * prior[it] else 0.0 },
        ) ?: return
        var left = yy
        for (i in 0..2) { left -= 2 * next[i] * v[i]; for (j in 0..2) left += next[i] * n[i][j] * next[j] }
        fit = 1 - left / change.coerceAtLeast(1e-6)
        val info = (n[0][0] + n[1][1] + n[2][2]) / 2
        // cambiando il ferro cambia anche la direzione letta: l'immagine non deve accorgersene
        val before = world(rm, rr, h)
        for (i in 0..2) h[i] = next[i].toFloat()
        val after = world(rm, rr, h)
        if (!anchor.isNaN()) anchor = wrap(anchor + atan2(after[1], after[0]) - atan2(before[1], before[0]))
        if (size > 0f) { size += len(after) - len(before); dip += tilt(after) - tilt(before) }
        // con un ferro mai visto serve più movimento: a testa quasi ferma anche assi a specchio sembrano tornare, e poi una girata ampia portava via l'immagine di 20 gradi
        val now = info > (if (trusted) 0.03 else 0.2) && fit > (if (trusted) 0.5 else 0.75) || trusted && info < 0.12 && fit > 0
        if (now && !trusted) anchor = Float.NaN
        trusted = now
        // nella registrazione vera ci si arriva in 45 s, e da lì alla fine il ferro è cambiato di mezzo µT
        if (trusted && info > 0.25 && fit > 0.8 && len(after) in 22f..68f) learned = h.copyOf()
    }
    private var change = 0.0

    private fun judge(t: Long, dt: Float, speed: Float, rm: FloatArray, rr: FloatArray): Float {
        turn = 0f
        if (!trusted) { on = false; return 0f }
        val b = world(rm, rr, h)
        val s = len(b)
        val d = tilt(b)
        if (anchor.isNaN() || size == 0f) { if (s in 20f..75f) { size = s; dip = d; anchor = atan2(b[1], b[0]); goodT = t }; return 0f }
        if (abs(s - size) > 0.06f * size || abs(d - dip) > DIP) {
            // campo cambiato e poi di nuovo fermo per un po': ci si è spostati, si riparte da qui senza girare niente
            fine = false
            steady = if (s in 20f..75f && abs(s - lastSize) < 1.5f && abs(d - lastDip) < 0.03f) steady + 1 else 0
            lastSize = s; lastDip = d
            if (steady > 40) { size = s; dip = d; anchor = atan2(b[1], b[0]); steady = 0 }
            if (t - goodT > LOST_NS) on = false
            return 0f
        }
        steady = 0
        fine = true
        goodT = t
        on = true
        size += 0.02f * (s - size)
        dip += 0.02f * (d - dip)
        if (speed > FAST || hypot(b[0], b[1]) < 8f) return 0f // campo quasi verticale: da lì non si legge dov'è il nord
        val e = wrap(atan2(b[1], b[0]) - anchor)
        offDeg = Math.toDegrees(e.toDouble()).toFloat()
        val k = if (loose) 0.15f else 0.35f
        turn = (-2 * k * e).coerceIn(-SLEW, SLEW)
        return if (abs(e) < 0.09f) k * k * e * dt else 0f
    }

    private fun tilt(b: FloatArray) = asin((b[2] / len(b).coerceAtLeast(1e-3f)).coerceIn(-1f, 1f))
    private fun len(a: FloatArray) = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])
    private fun wrap(x: Float): Float {
        val p = (2 * PI).toFloat()
        return x - p * Math.floor(((x + PI) / p)).toFloat()
    }

    /** Eliminazione di Gauss; rovina [m] e [y]. */
    private fun solve(m: Array<DoubleArray>, y: DoubleArray): DoubleArray? {
        for (i in y.indices) {
            val p = (i until y.size).maxByOrNull { abs(m[it][i]) }!!
            if (abs(m[p][i]) < 1e-12) return null
            val a = m[p]; m[p] = m[i]; m[i] = a
            val b = y[p]; y[p] = y[i]; y[i] = b
            for (r in y.indices) if (r != i) {
                val k = m[r][i] / m[i][i]
                for (c in i until y.size) m[r][c] -= k * m[i][c]
                y[r] -= k * y[i]
            }
        }
        return DoubleArray(y.size) { y[it] / m[it][it] }
    }

    companion object {
        /** Ferro letto sul primo paio di occhiali: su altri si impara da capo in qualche secondo di movimento. */
        private val GUESS = floatArrayOf(22.7f, 66.1f, -32.5f)
        /** Per fidarsi di un ferro noto a cose avviate: un secondo di campo giusto, poi sempre di più se si è rivelato sbagliato. */
        private const val SURE = 8
        /** Ferro degli occhiali (77 µT) più campo terrestre non arrivano a 150. */
        private const val ABSURD = 170f
        private const val BLOCK_NS = 125_000_000L
        private const val LOST_NS = 2_000_000_000L
        /** Quanto ci si deve girare in un blocco perché serva a imparare: da 1,2 a 12 gradi. */
        private const val LEAST = 0.021f
        private const val MOST = 0.21f
        private const val KEEP = 0.999
        private const val LEAN_S = 2f
        private const val DIP = 0.07f // 4 gradi
        private const val FAST = 1.6f
        private const val SLEW = 0.07f // 4 gradi al secondo
    }
}
