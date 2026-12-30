package com.rayneodex.vr

import com.rayneodex.hands.HandAim
import com.rayneodex.hands.PhoneTurn
import com.rayneodex.math.OneEuro
import com.rayneodex.math.Quat
import com.rayneodex.math.Vec3
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Le mani come due controller di movimento, per i siti XR: posizione, direzione, giro del polso, grilletto (pizzico) e presa (pugno). Negli assi degli
 * schermi: destra, alto, dietro, in metri.
 *
 * Quanto la mano si sposta lo dice la camera; dove sta il telefono rispetto agli occhi non si sa, quindi la prima mano parte da dove starebbe un controller
 * tenuto comodo e da lì si muove con lei. Il raggio va dalla spalla alla mano, come nei visori: la direzione delle dita, viste di punta, balla di decine di
 * gradi. Con una mano sola va invece dove sta il puntatore, che è già fermo. Solo conti, niente Android.
 */
class XrHands {
    class Side(private val sign: Int) {
        var seenAt = 0L; internal set
        val pos = FloatArray(3)
        internal val speed = FloatArray(3)
        internal val filters = Array(3) { OneEuro(minCutoff = 2.5f, beta = 6f) }
        internal val up = floatArrayOf(0f, 1f, 0f)
        internal val along = floatArrayOf(0f, 0f, -1f)
        internal val usual = floatArrayOf(0f, 0f, -1f)
        var trigger = false; internal set
        var squeeze = false; internal set
        internal var key = ""
        internal var raw = FloatArray(3)
        /** Deciso con tutte e due le mani in vista. */
        internal var sure = false
        /** Verso del raggio e dell'impugnatura, a fine [aim]. */
        var ray = Quat(); private set
        var grip = Quat(); private set
        val at = FloatArray(3)
        private var rayed = 0L

        fun tracked(now: Long) = seenAt != 0L && now - seenAt < HOLD_NS

        /** Dove sta adesso: fra lo scatto e lo schermo passa quasi un decimo di secondo, e in un gioco di ritmo si sente. [spot] = punto mirato, o null. */
        fun aim(now: Long, head: FloatArray, facing: FloatArray, spot: FloatArray?) {
            val ahead = ((now - seenAt) / 1e9f).coerceIn(0f, 0.09f)
            for (i in 0..2) at[i] = pos[i] + (speed[i] * ahead).coerceIn(-0.12f, 0.12f)
            val d = if (spot != null) floatArrayOf(spot[0] - at[0], spot[1] - at[1], spot[2] - at[2]) else {
                val s = 0.17f * sign
                floatArrayOf(at[0] - head[0] - facing[2] * s, at[1] - head[1] - REST[1], at[2] - head[2] + facing[0] * s)
            }
            val want = look(d, up)
            ray = if (rayed == 0L || now - rayed > 500_000_000L) want else Quat.slerp(ray, want, 1 - exp(-(now - rayed) / 35e6f))
            rayed = now
            // piegando molto il polso l'impugnatura si inclina (una spada); i piccoli movimenti no, farebbero ballare la mira
            val c = Vec3.dot(Vec3.normalized(usual), Vec3.normalized(along)).coerceIn(-1f, 1f)
            val a = acos(c)
            grip = if (a < BEND) ray else {
                val x = Vec3.normalized(Vec3.cross(usual, along))
                val k = (a - BEND).coerceAtMost(1.6f)
                (Quat.fromRotationVector(x[0] * k, x[1] * k, x[2] * k) * ray).normalize()
            }
        }
    }

    val right = Side(1)
    val left = Side(-1)
    private val sides get() = arrayOf(right, left)
    private var heading: FloatArray? = null
    private var offset: FloatArray? = null
    /** MediaPipe chiama le mani come se l'immagine fosse a specchio, e la nostra non lo è. Con due mani in vista si controlla. */
    private var mirrored = true

    fun reset() {
        heading = null; offset = null
        for (s in sides) { s.seenAt = 0L; s.key = ""; s.trigger = false; s.squeeze = false; s.sure = false }
        twoUntil = 0L
    }

    private var twoUntil = 0L

    /** Si gioca con due mani: anche se una esce un attimo dalla vista l'altra non cambia modo di puntare. */
    fun two(now: Long): Boolean {
        if (right.tracked(now) && left.tracked(now)) twoUntil = now + 3_000_000_000L
        return now < twoUntil
    }

    /**
     * Una mano appena letta. [world] = 21 punti in metri, [px] = gli stessi nell'immagine raddrizzata; [rot] = telefono verso il mondo; [head] = occhi,
     * [facing] = verso «dietro» di chi guarda, in orizzontale.
     */
    fun see(key: String, label: String, world: FloatArray, px: FloatArray, focal: Float, turn: Int, front: Boolean, rot: FloatArray, spot: Int,
            pinched: Boolean, curl: Float, t: Long, head: FloatArray, facing: FloatArray) {
        val h = heading ?: PhoneTurn.forward(rot, spot)?.also { heading = it } ?: return
        val z = HandAim.depth(world, px, focal)
        if (z !in 0.08f..1.2f) return
        var mean = 0f
        for (i in PALM) mean += world[i * 3 + 2] / PALM.size
        val d = FloatArray(3)
        fun point(i: Int): FloatArray {
            PhoneTurn.toDevice(px[i * 2] / focal, px[i * 2 + 1] / focal, z + world[i * 3 + 2] - mean, turn, front, d)
            val x = rot[0] * d[0] + rot[1] * d[1] + rot[2] * d[2]
            val y = rot[3] * d[0] + rot[4] * d[1] + rot[5] * d[2]
            return floatArrayOf(x * h[1] - y * h[0], rot[6] * d[0] + rot[7] * d[1] + rot[8] * d[2], -(x * h[0] + y * h[1]))
        }
        val wrist = point(0)
        val index = point(5); val middle = point(9); val ring = point(13); val little = point(17)
        val palm = FloatArray(3) { (wrist[it] + index[it] + middle[it] + ring[it] + little[it]) / 5 }
        val s = side(key, label, palm, t, head, facing)
        val gap = if (s.seenAt == 0L) 9f else (t - s.seenAt) / 1e9f
        val fresh = gap > 0.5f || s.key != key
        s.key = key
        s.raw = palm

        val rest = if (s === right) 0.17f else -0.17f
        val from = offset ?: FloatArray(3) { palm[it] * GAIN - (head[it] + REST[it] + (if (it == 0) facing[2] * rest else if (it == 2) -facing[0] * rest else 0f)
            - facing[it] * REACH) }.also { offset = it }
        val p = FloatArray(3) { palm[it] * GAIN - from[it] }
        // oltre il braccio non si va: si sposta il punto di partenza, come un mouse contro il bordo
        val away = FloatArray(3) { p[it] - head[it] }
        val far = sqrt(Vec3.dot(away, away)).coerceAtLeast(0.01f)
        val ok = far.coerceIn(0.2f, 0.85f)
        if (ok != far) for (i in 0..2) { val fix = away[i] * (ok / far - 1); p[i] += fix; from[i] -= fix }

        val dt = if (fresh) 0f else gap.coerceIn(0.004f, 0.2f)
        for (i in 0..2) {
            if (fresh) s.filters[i].reset()
            val was = s.pos[i]
            s.pos[i] = s.filters[i].filter(p[i], dt)
            s.speed[i] = if (fresh) 0f else s.speed[i] + ((s.pos[i] - was) / dt - s.speed[i]) * (1 - exp(-dt / 0.05f))
        }
        // «su» del controller va dal mignolo all'indice, come impugnandone uno
        val up = Vec3.normalized(FloatArray(3) { index[it] - little[it] })
        val along = Vec3.normalized(FloatArray(3) { (index[it] + middle[it] + ring[it] + little[it]) / 4 - wrist[it] })
        ease(s.up, up, if (fresh) 1f else 1 - exp(-dt / 0.08f))
        ease(s.along, along, if (fresh) 1f else 1 - exp(-dt / 0.06f))
        ease(s.usual, along, if (fresh) 1f else 1 - exp(-dt / 3f))
        s.squeeze = curl < if (s.squeeze) 1.35f else 1.2f
        s.trigger = pinched && !s.squeeze
        s.seenAt = t
    }

    /** Di chi è la mano. Deciso quando compare, e poi non cambia: giocando le mani si incrociano. */
    private fun side(key: String, label: String, palm: FloatArray, t: Long, head: FloatArray, facing: FloatArray): Side {
        val mine = sides.firstOrNull { it.key == key }
        val other = sides.firstOrNull { it.key.isNotEmpty() && it.key != key && it !== mine && abs(t - it.seenAt) < 250_000_000L }
        if (mine != null) return mine
        val named = if (label.startsWith("Right") != mirrored) right else left
        if (other == null) {
            // persa e ritrovata lì vicino: è la stessa, comunque la chiami MediaPipe
            fun far(s: Side) = sqrt((0..2).map { (s.raw[it] - palm[it]) * (s.raw[it] - palm[it]) }.sum())
            val last = sides.filter { it.key.isNotEmpty() && t - it.seenAt < 2_000_000_000L }.minByOrNull { far(it) }
            return if (last != null && far(last) < 0.08f) last else named
        }
        if (other.sure) return if (other === right) left else right
        val apart = palm[0] - other.raw[0]
        val s = if (abs(apart) < 0.05f) (if (other === right) left else right) else if (apart > 0) right else left
        if (abs(apart) >= 0.05f && (label.startsWith("Right") || label.startsWith("Left"))) mirrored = label.startsWith("Right") != (s === right)
        if (abs(apart) >= 0.05f) { left.sure = true; right.sure = true }
        if (s === other) {
            // la prima era stata presa per l'altra, e messa dal lato sbagliato: si scambia, e si riparte con le due mani ai lati di chi guarda
            val from = FloatArray(3) { (palm[it] + s.raw[it]) / 2 * GAIN - (head[it] + REST[it] - facing[it] * REACH) }.also { offset = it }
            val to = if (s === right) left else right
            to.key = s.key; to.raw = s.raw; to.seenAt = s.seenAt; to.trigger = s.trigger; to.squeeze = s.squeeze
            for (i in 0..2) { to.pos[i] = s.raw[i] * GAIN - from[i]; to.speed[i] = 0f; to.up[i] = s.up[i]; to.along[i] = s.along[i]; to.usual[i] = s.usual[i]; to.filters[i].reset() }
            s.key = ""; s.seenAt = 0L
        }
        return s
    }

    companion object {
        private const val HOLD_NS = 400_000_000L
        /** Davanti alla camera lo spazio è poco: la mano vale un po' di più. */
        private const val GAIN = 1.5f
        private const val REACH = 0.42f
        private const val BEND = 0.44f
        private val REST = floatArrayOf(0f, -0.25f, 0f)
        private val PALM = intArrayOf(0, 1, 5, 9, 13, 17)

        private fun ease(a: FloatArray, to: FloatArray, k: Float) { for (i in 0..2) a[i] += (to[i] - a[i]) * k }

        /** Rotazione con -z verso [d] e l'alto più vicino possibile a [up]. */
        fun look(d: FloatArray, up: FloatArray): Quat {
            val z = Vec3.normalized(floatArrayOf(-d[0], -d[1], -d[2]))
            var x = Vec3.cross(up, z)
            if (Vec3.dot(x, x) < 0.02f) x = Vec3.cross(floatArrayOf(0f, 1f, 0f), z)
            if (Vec3.dot(x, x) < 1e-4f) x = floatArrayOf(1f, 0f, 0f)
            x = Vec3.normalized(x)
            val y = Vec3.cross(z, x)
            return Quat.fromMatrix(floatArrayOf(x[0], y[0], z[0], x[1], y[1], z[1], x[2], y[2], z[2]))
        }
    }
}
