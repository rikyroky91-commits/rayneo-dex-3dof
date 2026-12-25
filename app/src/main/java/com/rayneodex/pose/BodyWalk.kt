package com.rayneodex.pose

import com.rayneodex.hands.CameraSpot
import com.rayneodex.hands.PhoneTurn
import kotlin.math.abs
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
 * - Da che parte guarda il petto non è esattamente da che parte guarda la testa: si impara camminando ([SeatAngle]), senza spostare niente.
 * - Se ARCore si perde (buio, mano davanti) gli schermi restano dov'erano, e quando si ritrova ci si torna piano.
 * - Allontanandosi troppo gli schermi vengono dietro ([Zone]): non ci si finisce dentro e non si lasciano nell'altra stanza.
 *
 * Solo conti, niente Android. In uscita gli assi di [PositionSource] (X destra, Y alto, Z dietro), in metri.
 */
class BodyWalk {
    /** Quanto ci si può spostare prima che gli schermi vengano dietro: verso di loro e di lato, all'indietro, in su e in giù. */
    class Zone(val reach: Float, val back: Float, val tall: Float)

    private var has = false
    private var want = true
    private var lastT = 0L
    private var zeroUntil = 0L
    private var zero = false

    /** Dal telefono alla base del collo, negli assi del telefono. */
    private val lever = FloatArray(3)
    /** Avanti degli schermi nel mondo di ARCore. */
    private var heading = floatArrayOf(0f, 1f)
    /** Nel mondo di ARCore il collo in [from] vale [base] negli assi degli schermi. */
    private val from = FloatArray(3)
    private val base = FloatArray(3)
    private val world = FloatArray(3)

    private val at = FloatArray(3)
    private val vel = FloatArray(3)
    private val still = FloatArray(3)
    private val fade = FloatArray(3)
    private val shown = FloatArray(3)
    private var lastOut = 0L
    private var dead = 0f

    private val glide = HeadGlide(HeadGlide.SIDE)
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

    @Synchronized
    fun reset() {
        has = false; want = true; lastT = 0L; lastOut = 0L; zeroUntil = 0L; zero = false
        base.fill(0f); at.fill(0f); vel.fill(0f); still.fill(0f); fade.fill(0f); shown.fill(0f)
        glide.reset(); angle.reset()
        jumps = 0; learnedDeg = 0f
    }

    /**
     * Si riparte da qui. [yaw] = dove guardava la testa, in gradi verso destra, negli assi di prima: se si è già capito com'è girato il petto
     * basta quello, altrimenti si suppone che testa e petto guardino dalla stessa parte.
     */
    @Synchronized
    fun recenter(yaw: Float? = null) {
        if (has && yaw != null && angle.known) {
            heading = spin(heading, Math.toRadians(yaw.toDouble()).toFloat())
            angle.cut()
        } else {
            want = true
            angle.reset()
        }
        zero = true
        base.fill(0f); fade.fill(0f); still.fill(0f); vel.fill(0f); shown.fill(0f)
        glide.reset()
    }

    /**
     * Telefono in [pos] all'istante [t], girato di [rot] (telefono → mondo, 3x3 a righe); mondo con Z verso l'alto, in metri. [neck] =
     * spostamento degli occhi già spiegato dalla rotazione della testa in quell'istante, [m] = accelerazioni degli occhiali, se ci sono.
     */
    @Synchronized
    fun sample(rot: FloatArray, pos: FloatArray, t: Long, neck: FloatArray, m: Motion?, zone: Zone) {
        if (lastT != 0L && t <= lastT) return
        val again = lastT == 0L || t - lastT > LOST_NS
        val dt = if (lastT == 0L) 0.033f else ((t - lastT) / 1e9f).coerceIn(0.004f, 0.2f)
        lastT = t
        motion = m
        if (zero) {
            // le prime immagini sono ancora di prima del ricentro
            zero = false
            zeroUntil = t + SETTLE_NS
        }
        val fresh = !has || want || t < zeroUntil
        if (fresh) {
            if (!has || want) {
                heading = PhoneTurn.forward(rot, CameraSpot.BODY) ?: return
                want = false
            }
            // la base del collo sta sopra al telefono e un po' indietro; da qui in poi si muove col petto
            val x = -heading[0] * BACK; val y = -heading[1] * BACK
            for (c in 0..2) lever[c] = rot[c] * x + rot[3 + c] * y + rot[6 + c] * UP
        }
        for (r in 0..2) world[r] = pos[r] + rot[3 * r] * lever[0] + rot[3 * r + 1] * lever[1] + rot[3 * r + 2] * lever[2]
        if (fresh) {
            has = true
            world.copyInto(from)
            base.fill(0f); at.fill(0f); vel.fill(0f); still.fill(0f); fade.fill(0f)
            glide.reset(); angle.cut()
            return
        }
        val x0 = at[0]; val y0 = at[1]; val z0 = at[2]
        axes()
        val off = sqrt(sq(at[0] - x0 - vel[0] * dt) + sq(at[1] - y0 - vel[1] * dt) + sq(at[2] - z0 - vel[2] * dt))
        if (again || off > JUMP) {
            jumps++
            // la mappa si è corretta, o ci si era persi: la differenza si recupera piano, se è tanta si riparte da dove si è
            fade[0] = (if (again) shown[0] else x0 + fade[0]) - at[0]
            fade[1] = (if (again) shown[1] else y0 + fade[1]) - at[1]
            fade[2] = (if (again) shown[2] else z0 + fade[2]) - at[2]
            if (sqrt(sq(fade[0]) + sq(fade[1]) + sq(fade[2])) > LOST_M) {
                for (i in 0..2) { base[i] += fade[i]; at[i] += fade[i] }
                fade.fill(0f)
            }
            at.copyInto(still)
            vel.fill(0f)
            glide.reset(); angle.cut()
        } else {
            val k = (dt / 0.08f).coerceAtMost(1f)
            vel[0] += k * ((at[0] - x0) / dt - vel[0])
            vel[1] += k * ((at[1] - y0) / dt - vel[1])
            vel[2] += k * ((at[2] - z0) / dt - vel[2])
        }
        for (i in 0..2) whole[i] = at[i] + neck[i]
        neck.copyInto(neckSeen)
        at.copyInto(out3)
        if (m != null) {
            learn(t, m)
            if (angle.fits) {
                if (glide.ready) glide.seen(whole, t, m) else glide.start(whole, t)
                for (i in 0..2) out3[i] = glide.pos(i) - neck[i]
            } else glide.reset()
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

    /** [world] → [at]. */
    private fun axes() {
        val x = world[0] - from[0]; val y = world[1] - from[1]
        at[0] = x * heading[1] - y * heading[0] + base[0]
        at[1] = world[2] - from[2] + base[1]
        at[2] = -(x * heading[0] + y * heading[1]) + base[2]
    }

    /** Testa e petto raccontano gli stessi passi: se le direzioni non tornano si girano gli assi, attorno a dove ci si trova. */
    private fun learn(t: Long, m: Motion) {
        angle.seen(whole[0], whole[2], t, m)
        val by = angle.angle
        if (abs(by) < TURN_FROM) return
        world.copyInto(from)
        at.copyInto(base)
        heading = spin(heading, by)
        learnedDeg += Math.toDegrees(by.toDouble()).toFloat()
        val c = cos(by); val s = sin(by)
        val x = vel[0]
        vel[0] = x * c + vel[2] * s
        vel[2] = vel[2] * c - x * s
        angle.turned(by)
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
        if (now - lastT < LOST_NS) {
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
                shown[i] += k * (still[i] + fade[i] + go.coerceIn(-MAX_LEAD, MAX_LEAD) - shown[i])
            }
        }
        shown.copyInto(out)
        return true
    }

    /** ARCore sa dov'è il telefono. */
    fun live(now: Long) = has && now - lastT < LOST_NS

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

        private const val UP = 0.21f
        private const val BACK = 0.14f
        private const val LOST_NS = 200_000_000L
        private const val SETTLE_NS = 200_000_000L
        /** Metri tra un'immagine e l'altra oltre a quelli attesi: non è un passo, è la mappa che si corregge. */
        private const val JUMP = 0.07f
        private const val LOST_M = 1f
        private const val FADE_S = 0.8f
        private const val DEAD = 0.002f
        private const val DEAD_CALM = 0.008f
        private const val SMOOTH = 0.02f
        private const val MAX_LEAD = 0.35f
        private const val TURN_FROM = 0.05f // 3°
    }
}

/**
 * Si parte col telefono in mano, poi lo si infila nel taschino: il centro va messo quando è al suo posto. Dice quando: telefono in piedi e
 * fermo per un po'. Se nel primo minuto lo si riprende in mano (torna inclinato) si aspetta di nuovo.
 */
class Worn {
    private var armed = true
    private var since = 0L
    private var first = 0L
    private val at = FloatArray(3)

    fun reset() { armed = true; since = 0L; first = 0L }

    /** Vero una volta sola, appena è a posto. */
    fun settled(rot: FloatArray, pos: FloatArray, t: Long): Boolean {
        if (first == 0L) first = t
        val lying = abs(rot[8])
        if (lying > 0.6f && t - first < 60_000_000_000L) armed = true
        val moved = hypot(hypot(pos[0] - at[0], pos[1] - at[1]), pos[2] - at[2]) > 0.05f
        if (!armed || lying > 0.45f || moved || since == 0L) {
            pos.copyInto(at)
            since = t
            return false
        }
        if (t - since < 1_300_000_000L) return false
        armed = false
        return true
    }
}
