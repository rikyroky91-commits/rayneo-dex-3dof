package com.rayneodex.pose

import com.rayneodex.hands.CameraSpot
import com.rayneodex.hands.PhoneTurn
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 6DoF camminando: il telefono sta addosso, la sua camera posteriore guarda la stanza e [ArBody] dice dove si trova. Da lì si risale alla
 * base del collo, che si muove insieme al petto; dal collo agli occhi ci pensa la rotazione degli occhiali ([NeckModel]). Così gli
 * schermi restano fermi nella stanza anche facendo dei passi, cosa che la camera davanti al viso non può sapere.
 *
 * - La camera arriva con qualche decina di ms di ritardo: l'ultimo tratto lo mettono l'accelerometro degli occhiali ([HeadGlide]) e la velocità.
 * - Da che parte guarda il petto non è esattamente da che parte guarda la testa: si impara camminando ([SeatAngle]).
 * - Quanto il telefono sta sotto al collo pure ([Lever]): appeso a un laccio oscilla, e senza saperlo gli schermi oscillerebbero con lui.
 * - Quello che si impara cambia i conti dall'inizio, non da lì in poi (se no gli errori si sommerebbero); sullo schermo arriva piano.
 * - Se ARCore si perde (buio, mano davanti) gli schermi restano dov'erano, e quando si ritrova ci si torna piano. Se deve ripartire da capo
 *   ([again]) riprende da dove si era; se non torna, dopo un po' gli schermi si rimettono alla distanza di sempre.
 * - Allontanandosi troppo gli schermi vengono dietro ([Zone]): non ci si finisce dentro e non si lasciano nell'altra stanza.
 *
 * Solo conti, niente Android. In uscita gli assi di [PositionSource] (X destra, Y alto, Z dietro), in metri.
 */
class BodyWalk {
    /** Quanto ci si può spostare prima che gli schermi vengano dietro: verso di loro e di lato, all'indietro, in su e in giù. */
    class Zone(val reach: Float, val back: Float, val tall: Float)

    private var has = false
    private var want = true
    private var reborn = false
    private var lastT = 0L
    private var zeroUntil = 0L
    private var zero = false

    private val lever = Lever()
    /** Avanti degli schermi nel mondo di ARCore. */
    private var heading = floatArrayOf(0f, 1f)
    /** Da che parte guarda il telefono rispetto agli schermi, radianti verso destra. */
    private var chest = 0f
    /** Il telefono al momento del ricentro: lì il collo vale [base] negli assi degli schermi. */
    private val pos0 = FloatArray(3)
    private val rot0 = FloatArray(9)
    private val base = FloatArray(3)
    private val pos1 = FloatArray(3)
    private val rot1 = FloatArray(9)

    private val at = FloatArray(3)
    private val old = FloatArray(3)
    private val vel = FloatArray(3)
    private val still = FloatArray(3)
    /** Differenze da recuperare piano: [fade] dopo che ARCore si era perso, [slide] per quello che si è imparato. */
    private val fade = FloatArray(3)
    private val slide = FloatArray(3)
    private val shown = FloatArray(3)
    private var lastOut = 0L
    private var dead = 0f

    private val glide = HeadGlide(HeadGlide.SIDE, LIVE_NS)
    private val angle = SeatAngle()
    private var motion: Motion? = null
    private val whole = FloatArray(3)
    private val neckSeen = FloatArray(3)
    private val lead = FloatArray(3)
    private val out3 = FloatArray(3)
    private var leadK = 0f

    /** Testa ferma ([StillHold]): non si muove niente. */
    @Volatile var calm = false
    /** Correzioni dall'avvio: volte che ARCore si è perso o ha fatto un salto, e gradi imparati tra petto e testa. */
    @Volatile var jumps = 0
        private set
    @Volatile var learnedDeg = 0f
        private set
    /** Quanto sta sotto al collo il telefono, in cm, secondo quello che si è imparato. */
    val dropCm get() = lever.length * 100

    @Synchronized
    fun reset() {
        has = false; want = true; reborn = false; lastT = 0L; lastOut = 0L; zeroUntil = 0L; zero = false
        base.fill(0f); at.fill(0f); vel.fill(0f); still.fill(0f); fade.fill(0f); slide.fill(0f); shown.fill(0f)
        glide.reset(); angle.reset(); lever.reset()
        jumps = 0; learnedDeg = 0f
    }

    /** ARCore riparte da capo, con un mondo tutto nuovo (mani accese o spente, telefonata, errore): si riprende da dove si era. */
    @Synchronized
    fun again() {
        if (has) reborn = true
    }

    /**
     * Si riparte da qui. [yaw] = dove guardava la testa, in gradi verso destra, negli assi di prima: se si è già capito com'è girato il petto
     * basta quello, altrimenti si suppone che testa e petto guardino dalla stessa parte.
     */
    @Synchronized
    fun recenter(yaw: Float? = null) {
        if (has && yaw != null && angle.known && !reborn) {
            heading = spin(heading, Math.toRadians(yaw.toDouble()).toFloat())
            angle.cut()
        } else {
            want = true
            angle.reset()
        }
        zero = true
        base.fill(0f); fade.fill(0f); slide.fill(0f); still.fill(0f); vel.fill(0f); shown.fill(0f)
        glide.reset()
    }

    /**
     * Telefono in [pos] all'istante [t], girato di [rot] (telefono → mondo, 3x3 a righe); mondo con Z verso l'alto, in metri. [neck] =
     * spostamento degli occhi già spiegato dalla rotazione della testa in quell'istante, [m] = accelerazioni degli occhiali, se ci sono.
     */
    @Synchronized
    fun sample(rot: FloatArray, pos: FloatArray, t: Long, neck: FloatArray, m: Motion?, zone: Zone) {
        if (lastT != 0L && t <= lastT) return
        val again = lastT == 0L || t - lastT > GAP_NS
        val dt = if (lastT == 0L) 0.033f else ((t - lastT) / 1e9f).coerceIn(0.004f, 0.25f)
        lastT = t
        motion = m
        pos.copyInto(pos1)
        rot.copyInto(rot1)
        if (zero) {
            // le prime immagini sono ancora di prima del ricentro
            zero = false
            zeroUntil = t + SETTLE_NS
        }
        val ahead = PhoneTurn.forward(rot, CameraSpot.BODY)
        if (reborn && !want) {
            // mondo nuovo: il petto guarda ancora dalla parte di prima, e ci si trova dove si vedeva
            heading = spin(ahead ?: return, -chest)
            reborn = false
            start()
            shown.copyInto(base); shown.copyInto(at); shown.copyInto(still)
            angle.reset()
            return
        }
        if (!has || want || t < zeroUntil) {
            if (!has || want) {
                heading = ahead ?: return
                want = false
                reborn = false
            }
            lever.guess(rot, heading)
            has = true
            start()
            return
        }
        if (ahead != null) chest = atan2(ahead[0] * heading[1] - ahead[1] * heading[0], ahead[0] * heading[0] + ahead[1] * heading[1])
        at.copyInto(old)
        place(at)
        val off = sqrt(sq(at[0] - old[0] - vel[0] * dt) + sq(at[1] - old[1] - vel[1] * dt) + sq(at[2] - old[2] - vel[2] * dt))
        if (again || off > JUMP + 1.5f * dt * dt) {
            jumps++
            // la mappa si è corretta, o ci si era persi: la differenza si recupera piano, se è tanta si riparte da dove si è
            for (i in 0..2) fade[i] = (if (again) shown[i] - slide[i] else old[i] + fade[i]) - at[i]
            if (sqrt(sq(fade[0]) + sq(fade[1]) + sq(fade[2])) > LOST_M) {
                for (i in 0..2) { base[i] += fade[i]; at[i] += fade[i] }
                fade.fill(0f)
            }
            at.copyInto(still)
            vel.fill(0f)
            glide.reset(); angle.cut(); lever.cut()
        } else {
            val k = (dt / 0.08f).coerceAtMost(1f)
            for (i in 0..2) vel[i] += k * ((at[i] - old[i]) / dt - vel[i])
        }
        for (i in 0..2) whole[i] = at[i] + neck[i]
        neck.copyInto(neckSeen)
        if (m != null) learn(t, m, neck)
        at.copyInto(out3)
        if (m != null && angle.fits) {
            if (glide.ready) glide.seen(whole, t, m) else glide.start(whole, t)
            for (i in 0..2) out3[i] = glide.pos(i) - neck[i]
        } else glide.reset()
        // da fermi le misure tremano di un paio di mm; in movimento niente soglia
        val slow = sqrt(sq(vel[0]) + sq(vel[1]) + sq(vel[2])) < 0.06f
        dead += ((if (calm) DEAD_CALM else if (slow) DEAD else 0f) - dead) * (dt / 0.4f).coerceAtMost(1f)
        for (i in 0..2) {
            val d = out3[i] - still[i]
            if (abs(d) > dead) still[i] = out3[i] - if (d > 0) dead else -dead
        }
        leash(zone)
    }

    private fun start() {
        pos1.copyInto(pos0); rot1.copyInto(rot0)
        base.fill(0f); at.fill(0f); vel.fill(0f); still.fill(0f); fade.fill(0f); slide.fill(0f)
        glide.reset(); angle.cut(); lever.cut()
    }

    /** Il collo adesso, negli assi degli schermi: tutto dal punto di partenza, con quello che si sa ora. */
    private fun place(out: FloatArray) {
        val l = lever.at
        fun d(r: Int) = pos1[r] - pos0[r] + (rot1[3 * r] - rot0[3 * r]) * l[0] + (rot1[3 * r + 1] - rot0[3 * r + 1]) * l[1] + (rot1[3 * r + 2] - rot0[3 * r + 2]) * l[2]
        val x = d(0); val y = d(1)
        out[0] = x * heading[1] - y * heading[0] + base[0]
        out[1] = d(2) + base[1]
        out[2] = -(x * heading[0] + y * heading[1]) + base[2]
    }

    /** Testa e petto raccontano gli stessi passi: dove non tornano si corregge la direzione, poi quanto il telefono sta sotto al collo. */
    private fun learn(t: Long, m: Motion, neck: FloatArray) {
        angle.seen(whole[0], whole[2], t, m)
        val by = angle.angle
        val turned = abs(by) >= angle.doubt
        if (turned) {
            heading = spin(heading, by)
            learnedDeg += Math.toDegrees(by.toDouble()).toFloat()
            turn(base, by); turn(vel, by)
            glide.turn(by)
            angle.turned(by)
            lever.cut()
        } else if (!lever.seen(rot1, pos1, t, neck, heading, m, glide)) return
        at.copyInto(old)
        place(at)
        for (i in 0..2) {
            val d = at[i] - old[i]
            slide[i] -= d
            whole[i] += d
            if (!turned) { still[i] += d; glide.shift(i, -d) }
        }
        if (turned) {
            // girando gli assi cambia tutto insieme: si riparte dalla posizione nuova
            for (i in 0..2) still[i] += at[i] - old[i]
            glide.place(whole)
        }
    }

    private fun turn(v: FloatArray, by: Float) {
        val c = cos(by); val s = sin(by)
        val x = v[0]
        v[0] = x * c + v[2] * s
        v[2] = v[2] * c - x * s
    }

    private fun leash(z: Zone) {
        val ahead = min(still[2], 0f)
        val r = hypot(still[0], ahead)
        val k = if (r > z.reach) 1 - z.reach / r else 0f
        pull(0, still[0] * k)
        pull(2, if (still[2] > z.back) still[2] - z.back else ahead * k)
        pull(1, if (still[1] > z.tall) still[1] - z.tall else if (still[1] < -z.tall) still[1] + z.tall else 0f)
    }

    private fun pull(i: Int, by: Float) {
        if (by == 0f) return
        base[i] -= by; at[i] -= by; still[i] -= by
        glide.shift(i, by)
    }

    /**
     * Spostamento del collo all'istante [now], più [more] secondi di anticipo. [neck] = spostamento degli occhi attorno al collo adesso.
     * Falso finché non si sa niente.
     */
    @Synchronized
    fun offset(now: Long, out: FloatArray, neck: FloatArray, more: Float): Boolean {
        val dt = if (lastOut == 0L) 0f else ((now - lastOut) / 1e9f).coerceIn(0f, 0.1f)
        lastOut = now
        if (!has) return false
        if (now - lastT < LIVE_NS && !reborn) {
            val m = motion
            val ahead = ((now - lastT) / 1e9f).coerceIn(0f, 0.15f) + more + SMOOTH
            // girando in fretta la testa il sensore, che non sta in mezzo agli occhi, sente soprattutto il giro: allora basta la velocità
            val able = m != null && glide.ready
            val want = if (able) 1f - ((m!!.spin - 60f) / 80f).coerceIn(0f, 1f) else 0f
            leadK += (dt / 0.08f).coerceAtMost(1f) * (want - leadK)
            if (able) glide.ahead(now, more + SMOOTH, m!!, lead) else lead.fill(0f)
            val k = 1 - exp(-dt / SMOOTH)
            for (i in 0..2) {
                val plain = vel[i] * ahead
                val go = if (calm) 0f else plain + (if (able) leadK * (lead[i] - (neck[i] - neckSeen[i]) - plain) else 0f)
                fade[i] *= exp(-dt / FADE_S)
                slide[i] *= exp(-dt / SLIDE_S)
                shown[i] += k * (still[i] + fade[i] + slide[i] + go.coerceIn(-MAX_LEAD, MAX_LEAD) - shown[i])
            }
        } else if (now - lastT > AWAY_NS) for (i in 0..2) shown[i] *= exp(-dt / HOME_S)
        shown.copyInto(out)
        return true
    }

    /** ARCore sa dov'è il telefono. */
    fun live(now: Long) = has && !reborn && now - lastT < LIVE_NS

    /** Spostamento in cm, per il registro. */
    @Synchronized
    fun text() = still.joinToString(" ") { "%.0f".format(it * 100) }

    private fun spin(h: FloatArray, by: Float): FloatArray {
        val c = cos(by); val s = sin(by)
        return floatArrayOf(h[0] * c + h[1] * s, h[1] * c - h[0] * s)
    }

    private fun sq(v: Float) = v * v

    companion object {
        /** Schermi a 2 m, a misura vera: si arriva a 60 cm da loro. */
        val DESK = Zone(1.4f, 2f, 0.5f)
        /** Nel salotto lo schermo è a 3,2 m e dietro c'è il divano. */
        val ROOM = Zone(2.2f, 1.3f, 0.6f)
        /** Il video del Cinema non ha prospettiva: da troppo di lato si vedrebbe sbagliato. */
        val CINEMA = Zone(0.9f, 1.5f, 0.35f)
        val CINEMA_ROOM = Zone(1.4f, 1.3f, 0.5f)
        /** Nel diario c'è il posto in questo elenco: aggiungere solo in fondo. */
        val ZONES = listOf(DESK, ROOM, CINEMA, CINEMA_ROOM)

        /** Tra un'immagine e l'altra, oltre ci si era persi. Col telefono caldo ne arrivano anche solo 7 al secondo. */
        private const val GAP_NS = 480_000_000L
        /** Dall'ultima immagine ad adesso, ritardo compreso: una mano che passa davanti alla camera la coprono gli accelerometri. */
        private const val LIVE_NS = 600_000_000L
        private const val SETTLE_NS = 200_000_000L
        /** Metri tra un'immagine e l'altra oltre a quelli attesi: non è un passo, è la mappa che si corregge. */
        private const val JUMP = 0.07f
        private const val LOST_M = 1f
        private const val FADE_S = 0.8f
        private const val SLIDE_S = 2.5f
        /** Perso da tanto: gli schermi tornano piano alla distanza di sempre. */
        private const val AWAY_NS = 8_000_000_000L
        private const val HOME_S = 1.5f
        private const val DEAD = 0.002f
        private const val DEAD_CALM = 0.008f
        private const val SMOOTH = 0.02f
        private const val MAX_LEAD = 0.6f
    }
}

/**
 * Dal telefono alla base del collo, negli assi del telefono. In un taschino sono una ventina di centimetri, con un laccio anche cinquanta, e il
 * telefono oscilla attorno al collo: sbagliando la lunghezza, a ogni oscillazione gli schermi si spostano. Si impara (Kalman) da
 * quello che gli occhiali sentono: la testa non ha oscillato, quindi ciò che resta è rotazione per lunghezza.
 */
internal class Lever {
    val at = FloatArray(3)
    private val p = DoubleArray(9)
    private var known = false

    private val ts = LongArray(SIZE)
    private val rs = Array(SIZE) { FloatArray(9) }
    private val ps = Array(SIZE) { FloatArray(6) } // telefono, e quello che spiega la rotazione della testa
    private var n = 0
    private var skip = 0
    private val a = FloatArray(3)
    private val mid = FloatArray(15)
    private val first = FloatArray(15)
    private val h = DoubleArray(3)
    private val k = DoubleArray(3)

    val length get() = sqrt(at[0] * at[0] + at[1] * at[1] + at[2] * at[2])

    fun reset() { known = false; n = 0 }

    fun cut() { n = 0 }

    /** Finché non si è imparato niente: 21 cm sopra e 14 dietro, con molta incertezza in su e poca di lato. */
    fun guess(rot: FloatArray, heading: FloatArray) {
        if (known) return
        val axes = arrayOf(floatArrayOf(0f, 0f, 1f), floatArrayOf(-heading[0], -heading[1], 0f), floatArrayOf(heading[1], -heading[0], 0f))
        val far = floatArrayOf(UP, BACK, 0f)
        at.fill(0f)
        p.fill(0.0)
        for ((i, w) in axes.withIndex()) {
            val v = FloatArray(3) { c -> rot[c] * w[0] + rot[3 + c] * w[1] + rot[6 + c] * w[2] }
            for (c in 0..2) {
                at[c] += v[c] * far[i]
                for (d in 0..2) p[3 * c + d] += (v[c] * v[d]).toDouble() * WIDE[i] * WIDE[i]
            }
        }
    }

    /** Vero se la lunghezza è cambiata. */
    fun seen(rot: FloatArray, pos: FloatArray, t: Long, neck: FloatArray, heading: FloatArray, m: Motion, glide: HeadGlide): Boolean {
        if (n > 0 && t - ts[(n - 1) % SIZE] !in 1..120_000_000L) n = 0
        val i = n++ % SIZE
        ts[i] = t
        rot.copyInto(rs[i])
        pos.copyInto(ps[i])
        neck.copyInto(ps[i], 3)
        if (++skip % 3 != 0 || m.spin > 40f || !glide.ready) return false
        if (!find(t - SPAN, mid) || !find(t - 2 * SPAN, first)) return false
        val s = DoubleArray(3)
        val sec = Motion.STEP / 1e9
        var at0 = t - 2 * SPAN
        while (at0 < t) {
            if (!m.at(at0, a)) return false
            val w = (SPAN - abs(at0 + Motion.STEP / 2 - (t - SPAN))) / 1e9
            if (w > 0) for (c in 0..2) s[c] += (a[c] - glide.lean(c)) * w * sec
            at0 += Motion.STEP
        }
        // quanto si è mosso il collo secondo gli occhiali, nel mondo di ARCore
        for (c in 0..2) s[c] -= (ps[i][3 + c] - 2 * mid[12 + c] + first[12 + c]).toDouble()
        val world = doubleArrayOf(s[0] * heading[1] - s[2] * heading[0], -s[0] * heading[0] - s[2] * heading[1], s[1])
        var swing = 0.0
        for (r in 0..2) {
            for (c in 0..2) {
                h[c] = (rot[3 * r + c] - 2 * mid[3 * r + c] + first[3 * r + c]).toDouble()
                swing += h[c] * h[c]
            }
            val y = world[r] - (pos[r] - 2 * mid[9 + r] + first[9 + r])
            update(y)
        }
        known = true
        for (c in 0..2) p[4 * c] += WANDER
        return swing > 1e-5
    }

    private fun update(y: Double) {
        for (r in 0..2) k[r] = p[3 * r] * h[0] + p[3 * r + 1] * h[1] + p[3 * r + 2] * h[2]
        val s = h[0] * k[0] + h[1] * k[1] + h[2] * k[2] + NOISE * NOISE
        val e = (y - h[0] * at[0] - h[1] * at[1] - h[2] * at[2]).coerceIn(-3 * sqrt(s), 3 * sqrt(s))
        for (r in 0..2) at[r] += (k[r] * e / s).toFloat()
        val q = k.copyOf()
        for (r in 0..2) for (c in 0..2) p[3 * r + c] -= q[r] * q[c] / s
        val l = length
        if (l > LONGEST) for (r in 0..2) at[r] *= LONGEST / l
    }

    private fun find(t: Long, out: FloatArray): Boolean {
        var a = -1
        var b = -1
        for (k in 0 until min(n, SIZE)) {
            if (ts[k] <= t && (a < 0 || ts[k] > ts[a])) a = k
            if (ts[k] >= t && (b < 0 || ts[k] < ts[b])) b = k
        }
        if (a < 0 || b < 0 || ts[b] - ts[a] > 120_000_000L) return false
        val f = if (ts[b] == ts[a]) 0f else (t - ts[a]).toFloat() / (ts[b] - ts[a])
        for (c in 0..8) out[c] = rs[a][c] + f * (rs[b][c] - rs[a][c])
        for (c in 0..5) out[9 + c] = ps[a][c] + f * (ps[b][c] - ps[a][c])
        return true
    }

    private companion object {
        const val SIZE = 40
        const val SPAN = 200_000_000L
        const val UP = 0.21f
        const val BACK = 0.14f
        val WIDE = doubleArrayOf(0.15, 0.06, 0.04)
        /** Metri: quanto possono non tornare i due racconti anche con la lunghezza giusta. */
        const val NOISE = 0.012
        const val WANDER = 2e-7
        const val LONGEST = 0.75f
    }
}

/**
 * Si parte col telefono in mano, poi lo si infila nel taschino: il centro va messo quando è al suo posto. Dice quando: telefono in piedi e
 * fermo per un po'. Se nel primo minuto lo si riprende in mano (torna inclinato) si aspetta di nuovo.
 */
class Worn {
    private var armed = true
    /** Anche storto, ma una volta sola e aspettando di più. */
    private var loose = true
    private var since = 0L
    private var first = 0L
    private val at = FloatArray(3)

    /** Il centro è stato preso almeno una volta. */
    @Volatile var done = false
        private set

    fun reset() { armed = true; loose = true; done = false; since = 0L; first = 0L }

    /** Vero appena è a posto: di solito una volta sola. */
    fun settled(rot: FloatArray, pos: FloatArray, t: Long): Boolean {
        if (first == 0L) first = t
        val lying = abs(rot[8])
        if (lying > 0.6f && t - first < 60_000_000_000L) armed = true
        val moved = hypot(hypot(pos[0] - at[0], pos[1] - at[1]), pos[2] - at[2]) > 0.05f
        if (moved || since == 0L || lying > 0.8f) {
            pos.copyInto(at)
            since = t
            return false
        }
        val straight = armed && lying <= 0.45f && t - since >= 1_300_000_000L
        // su certi petti il telefono sta inclinato di 30-50 gradi: se resta fermo così a lungo, va bene lo stesso
        val tilted = armed && loose && lying > 0.45f && t - since >= 5_000_000_000L
        if (!straight && !tilted) return false
        if (straight) armed = false
        loose = false
        done = true
        return true
    }
}
