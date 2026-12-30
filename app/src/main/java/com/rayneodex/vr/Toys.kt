package com.rayneodex.vr

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Gli oggetti della stanza: si indicano, si prendono, si lanciano. Metri, occhi nell'origine a testa dritta, schermo verso -z.
 * Solo conti, niente Android. Chi disegna chiama [step], le mani tutto il resto, da un altro thread.
 */
class Toys(solids: List<FloatArray>, shapes: List<FloatArray>) {
    class Toy(val index: Int, val r: Float, val half: Float, val home: FloatArray, val turn: Float) {
        val pos = home.copyOf()
        val vel = FloatArray(3)
        /** Orientamento, 3x3 per righe. */
        val rot = yaw(turn)
        val spin = FloatArray(3)
        var holder: String? = null
        var glow = 0f
        var resting = true
        var away = 0f
        var back = -1f
        internal val from = FloatArray(3)
        internal var scored = false
        /** Palla: rimbalza e rotola. */
        val ball get() = index == BALL
    }

    private val boxes = solids.map { it.copyOf() }.toMutableList()
    private val screen = floatArrayOf(-1f, -1f, SCREEN - 0.05f, 1f, 1f, SCREEN + 0.02f)
    val toys = shapes.mapIndexed { i, s -> Toy(i, s[0], s[1], floatArrayOf(HOME[i][0], TABLE + HOME[i][2] + s[1] + 0.001f, HOME[i][1]), HOME[i][3]) }
    private val eye = FloatArray(3)
    private var clock = 0f

    /** Colpi appena successi: oggetto e forza 0..1; [BASKET] = canestro. */
    var onHit: ((Int, Float) -> Unit)? = null
    var score = 0
        private set

    private class Hold(val toy: Toy, var dist: Float, val z0: Float) {
        val goal = FloatArray(3)
        var want = 0.62f
        val t = LongArray(24)
        val p = FloatArray(24 * 3)
        /** Metri in avanti, lontano dal viso, letti dalla grandezza della mano. */
        val ahead = FloatArray(24)
        var n = 0

        /** Il tratto più veloce dell'ultimo quarto di secondo prima di [now], in m/s; in [v] la direzione. */
        fun fastest(now: Long, v: FloatArray): Float {
            var best = 0f
            val count = minOf(n, 24)
            for (i in 0 until count) for (j in 0 until count) {
                val dt = (t[j] - t[i]) / 1e9f
                if (dt !in 0.045f..0.12f || now - t[j] > 250_000_000L) continue
                val x = (p[j * 3] - p[i * 3]) / dt; val y = (p[j * 3 + 1] - p[i * 3 + 1]) / dt; val z = (p[j * 3 + 2] - p[i * 3 + 2]) / dt
                val s = sqrt(x * x + y * y + z * z)
                if (s > best) { best = s; v[0] = x; v[1] = y; v[2] = z }
            }
            return best
        }

        /** Spinta in avanti, m/s. La distanza letta balla di qualche centimetro: serve un tratto più lungo. */
        fun push(now: Long): Float {
            var best = 0f
            val count = minOf(n, 24)
            for (i in 0 until count) for (j in 0 until count) {
                val dt = (t[j] - t[i]) / 1e9f
                if (dt in 0.09f..0.22f && now - t[j] <= 250_000_000L) best = maxOf(best, (ahead[j] - ahead[i]) / dt)
            }
            return best
        }
    }

    private val holds = HashMap<String, Hold>()

    init {
        boxes += screen
    }

    @Synchronized
    /** Per le ombre: centro e raggio di ogni oggetto in [each] (4 numeri l'uno), e in [all] la sfera che le contiene tutte, col raggio al quadrato. */
    fun shadows(each: FloatArray, all: FloatArray) {
        each.fill(0f)
        val lo = floatArrayOf(1e9f, 1e9f, 1e9f); val hi = floatArrayOf(-1e9f, -1e9f, -1e9f)
        for ((i, o) in toys.withIndex()) {
            val w = maxOf(o.r, o.half) * 0.9f
            for (k in 0..2) {
                each[i * 4 + k] = o.pos[k]
                lo[k] = minOf(lo[k], o.pos[k] - w * SHADOW); hi[k] = maxOf(hi[k], o.pos[k] + w * SHADOW)
            }
            each[i * 4 + 3] = w
        }
        for (k in 0..2) all[k] = (lo[k] + hi[k]) / 2
        var far = 0f
        for (i in toys.indices) {
            val x = each[i * 4] - all[0]; val y = each[i * 4 + 1] - all[1]; val z = each[i * 4 + 2] - all[2]
            far = maxOf(far, kotlin.math.sqrt(x * x + y * y + z * z) + each[i * 4 + 3] * SHADOW)
        }
        all[3] = far * far
    }

    fun screen(halfW: Float, halfH: Float) {
        screen[0] = -halfW; screen[3] = halfW; screen[1] = -halfH; screen[4] = halfH
    }

    @Synchronized
    fun eye(x: Float, y: Float, z: Float) { eye[0] = x; eye[1] = y; eye[2] = z }

    @Synchronized
    fun holds(key: String) = holds.containsKey(key)

    /** Oggetto indicato, con un po' di aiuto; si illumina. Null = nessuno. */
    @Synchronized
    fun aim(yaw: Float, pitch: Float): Toy? {
        var best: Toy? = null
        var least = 2.4f
        for (o in toys) {
            if (o.holder != null || o.back >= 0f) continue
            val x = o.pos[0] - eye[0]; val y = o.pos[1] - eye[1]; val z = o.pos[2] - eye[2]
            val d = sqrt(x * x + y * y + z * z).coerceAtLeast(0.05f)
            if (z > -0.1f) continue
            val dy = deg(atan2(x, -z)) - yaw
            val dp = deg(asin((y / d).coerceIn(-1f, 1f))) - pitch
            val out = hypot(dy * cos(rad(pitch)), dp) - deg(maxOf(o.r, o.half) / d)
            if (out < least) { least = out; best = o }
        }
        best?.glow = 1f
        return best
    }

    @Synchronized
    fun grab(key: String, toy: Toy, z: Float, t: Long): Boolean {
        if (toy.holder != null || holds.containsKey(key)) return false
        val h = Hold(toy, dist(toy.pos, eye), z)
        toy.pos.copyInto(h.goal)
        toy.holder = key
        toy.resting = false
        toy.away = 0f
        toy.scored = false
        toy.vel.fill(0f); toy.spin.fill(0f)
        holds[key] = h
        return true
    }

    /** A quanto va la mano che tiene, m/s: chi lancia apre le dita correndo, e la camera le vede male. */
    @Synchronized
    fun speed(key: String, t: Long): Float = holds[key]?.let { maxOf(it.fastest(t, FloatArray(3)), it.push(t)) } ?: 0f

    /**
     * La mano si sposta con l'oggetto. [z] = distanza della mano dalla camera; [toward] = +1 se avvicinandosi al viso cresce. [farYaw] e [farPitch] = dove
     * sarebbe la mano senza il bordo della vista: l'oggetto si ferma lì, ma un lancio che ci arriva contro non deve sembrare fermo.
     */
    @Synchronized
    fun carry(key: String, yaw: Float, pitch: Float, z: Float, toward: Int, t: Long, farYaw: Float = yaw, farPitch: Float = pitch) {
        val h = holds[key] ?: return
        h.want = (0.62f - toward * (z - h.z0) * 1.2f).coerceIn(0.32f, 1.1f)
        val a = rad(yaw); val b = rad(pitch)
        h.goal[0] = sin(a) * cos(b); h.goal[1] = sin(b); h.goal[2] = -cos(a) * cos(b)
        val i = h.n++ % 24
        h.t[i] = t
        val fa = rad(farYaw); val fb = rad(farPitch)
        h.p[i * 3] = sin(fa) * cos(fb) * 0.62f; h.p[i * 3 + 1] = sin(fb) * 0.62f; h.p[i * 3 + 2] = -cos(fa) * cos(fb) * 0.62f
        h.ahead[i] = -toward * z
    }

    /** Aperta la mano: cade, o vola se la mano era in corsa. */
    @Synchronized
    fun release(key: String, t: Long, throwing: Boolean = true) {
        val h = holds.remove(key) ?: return
        val o = h.toy
        o.holder = null
        o.vel.fill(0f)
        if (!throwing) return
        // chi lancia frena prima di aprire le dita: vale il tratto più veloce dell'ultimo quarto di secondo
        val v = FloatArray(3)
        val best = h.fastest(t, v)
        val ahead = h.push(t).let { if (it < 0.9f) 0f else it }
        if (best < 0.35f && ahead == 0f) {
            for (i in 0..2) o.vel[i] = v[i] * 0.5f
            return
        }
        // la camera vede poco il «in avanti»: lo si ricava da dove punta la mano
        val push = maxOf(best * 1.7f, ahead * 1.6f).coerceAtMost(5.2f)
        val flat = hypot(h.goal[0], h.goal[2]).coerceAtLeast(0.01f)
        val down = v[1] < -0.7f * best // sbattuto giù: niente spinta in avanti
        o.vel[0] = v[0] * 0.9f + if (down) 0f else h.goal[0] / flat * push
        o.vel[1] = (v[1] * 0.9f + if (down) 0f else 0.35f * maxOf(best, ahead * 0.8f)).coerceIn(-4f, 4.5f)
        o.vel[2] = v[2] * 0.9f + if (down) 0f else h.goal[2] / flat * push
        help(o)
        o.spin[0] = -o.vel[2] * 2.2f; o.spin[1] = 1.5f; o.spin[2] = o.vel[0] * 2.2f
    }

    /** Lancio già quasi giusto: va nel cesto. */
    private fun help(o: Toy) {
        val dx = BIN_X - o.pos[0]; val dz = BIN_Z - o.pos[2]
        val d = hypot(dx, dz); val s = hypot(o.vel[0], o.vel[2])
        if (d < 0.3f || s < 0.4f) return
        if ((dx * o.vel[0] + dz * o.vel[2]) / (d * s) < 0.95f) return // 18 gradi
        val up = maxOf(o.vel[1], 1.6f)
        val fall = up * up + 2 * G * (o.pos[1] - BIN_TOP)
        if (fall < 0f) return
        val time = (up + sqrt(fall)) / G
        if (s * time !in d * 0.55f..d * 1.6f) return
        o.vel[0] = dx / time; o.vel[1] = up; o.vel[2] = dz / time
    }

    /** Rimette tutto sul tavolino. */
    @Synchronized
    fun tidy() { for (o in toys) if (o.holder == null) goHome(o) }

    private fun goHome(o: Toy) {
        if (o.back >= 0f) return
        o.back = 0f
        o.pos.copyInto(o.from)
        o.vel.fill(0f); o.spin.fill(0f)
    }

    /** Fa passare [seconds]. */
    @Synchronized
    fun step(seconds: Float) {
        val dt = seconds.coerceIn(0f, 0.05f)
        clock += dt
        for (o in toys) {
            o.glow = if (o.holder != null) 0.35f else (o.glow - dt * 5f).coerceAtLeast(0f)
            val h = o.holder?.let { holds[it] }
            if (h != null) {
                h.dist += (h.want - h.dist) * (1 - exp(-dt / 0.09f))
                val k = 1 - exp(-dt / 0.035f)
                for (i in 0..2) o.pos[i] += (eye[i] + h.goal[i] * h.dist - o.pos[i]) * k
                upright(o, 1 - exp(-dt / 0.15f))
                continue
            }
            if (o.back >= 0f) {
                o.back += dt / 0.7f
                val s = o.back.coerceAtMost(1f).let { it * it * (3 - 2 * it) }
                for (i in 0..2) o.pos[i] = o.from[i] + (o.home[i] - o.from[i]) * s
                o.pos[1] += 0.35f * 4 * s * (1 - s)
                upright(o, 0.2f)
                o.glow = maxOf(o.glow, 4 * s * (1 - s))
                if (o.back >= 1f) { o.back = -1f; o.resting = true; o.away = 0f; o.scored = false; o.home.copyInto(o.pos); yaw(o.turn).copyInto(o.rot) }
                continue
            }
            if (!o.resting) {
                var left = dt
                while (left > 1e-5f) { val s = minOf(left, 1f / 240); left -= s; move(o, s) }
            }
            // finito lontano: dopo un po' torna dov'era
            val far = hypot(o.pos[0], o.pos[2] + 1.3f) > 0.9f || o.pos[1] < TABLE - 0.1f
            if (o.resting && far) { o.away += dt; if (o.away > if (o.scored) 2.5f else 7f) goHome(o) }
            if (o.pos[1] < -4f || o.pos.any { !it.isFinite() }) { o.home.copyInto(o.pos); o.vel.fill(0f); o.resting = true }
        }
        bump()
    }

    private fun move(o: Toy, dt: Float) {
        o.vel[1] -= G * dt
        for (i in 0..2) o.pos[i] += o.vel[i] * dt
        turn(o.rot, o.spin, dt)
        val bounce = BOUNCE[o.index]
        var ground = false
        for (b in boxes) {
            val hx = o.r; val hy = if (o.ball) o.r else o.half
            var axis = -1
            var least = Float.MAX_VALUE
            var sign = 1f
            for (i in 0..2) {
                val h = if (i == 1) hy else hx
                val lo = o.pos[i] - (b[i] - h)
                val hi = b[i + 3] + h - o.pos[i]
                if (lo <= 0f || hi <= 0f) { axis = -2; break }
                if (lo < least) { least = lo; axis = i; sign = -1f }
                if (hi < least) { least = hi; axis = i; sign = 1f }
            }
            if (axis < 0) continue
            o.pos[axis] += sign * least
            val into = -o.vel[axis] * sign
            if (into > 0f) {
                if (into > 0.35f) onHit?.invoke(o.index, (into / 4f).coerceAtMost(1f))
                o.vel[axis] = if (into > 0.35f) sign * into * bounce else 0f
                if (axis != 1) o.spin.indices.forEach { o.spin[it] *= 0.6f }
            }
            if (axis == 1 && sign > 0f) ground = true
        }
        ground = basket(o) || ground
        if (!ground) return
        val keep = exp(-dt / if (o.ball) 1.1f else 0.10f)
        o.vel[0] *= keep; o.vel[2] *= keep
        if (o.ball) {
            o.spin[0] = o.vel[2] / o.r; o.spin[1] *= keep; o.spin[2] = -o.vel[0] / o.r
        } else {
            for (i in 0..2) o.spin[i] *= exp(-dt / 0.06f)
            upright(o, 1 - exp(-dt / 0.08f))
        }
        if (abs(o.vel[1]) < 0.12f && hypot(o.vel[0], o.vel[2]) < 0.03f && (o.ball || o.rot[4] > 0.9995f)) {
            o.resting = true
            o.vel.fill(0f); o.spin.fill(0f)
        }
    }

    /** Il cesto è aperto sopra: si entra dall'alto, i lati respingono. Vero = appoggiato sul fondo. */
    private fun basket(o: Toy): Boolean {
        val dx = o.pos[0] - BIN_X; val dz = o.pos[2] - BIN_Z
        val d = hypot(dx, dz).coerceAtLeast(1e-4f)
        val low = o.pos[1] - if (o.ball) o.r else o.half
        if (low > BIN_TOP || d > BIN_R + o.r) return false
        val nx = dx / d; val nz = dz / d
        if (d > BIN_R) {
            // fuori: contro il bordo o la parete
            val out = o.vel[0] * nx + o.vel[2] * nz
            o.pos[0] = BIN_X + nx * (BIN_R + o.r); o.pos[2] = BIN_Z + nz * (BIN_R + o.r)
            if (out < 0f) { if (out < -0.35f) onHit?.invoke(o.index, (-out / 4f).coerceAtMost(1f)); o.vel[0] -= nx * out * 1.4f; o.vel[2] -= nz * out * 1.4f }
            return false
        }
        val room = BIN_R - 0.012f - o.r * 0.95f
        if (d > room) {
            val out = o.vel[0] * nx + o.vel[2] * nz
            o.pos[0] = BIN_X + nx * room; o.pos[2] = BIN_Z + nz * room
            if (out > 0f) { o.vel[0] -= nx * out * 1.3f; o.vel[2] -= nz * out * 1.3f }
        }
        if (!o.scored && low < BIN_TOP - 0.06f && o.vel[1] < 0f) {
            o.scored = true
            score++
            onHit?.invoke(BASKET, 1f)
        }
        val floor = FLOOR + 0.035f
        if (low < floor) {
            o.pos[1] += floor - low
            if (o.vel[1] < 0f) o.vel[1] = if (o.vel[1] < -0.5f) -o.vel[1] * 0.25f else 0f
            return true
        }
        return false
    }

    /** Oggetti che si toccano. */
    private fun bump() {
        for (i in toys.indices) for (j in i + 1 until toys.size) {
            val a = toys[i]; val b = toys[j]
            if (a.back >= 0f || b.back >= 0f || (a.resting && b.resting)) continue
            if (abs(a.pos[1] - b.pos[1]) > a.half + b.half) continue
            val dx = b.pos[0] - a.pos[0]; val dz = b.pos[2] - a.pos[2]
            val d = hypot(dx, dz).coerceAtLeast(1e-4f)
            val over = a.r + b.r - d
            if (over <= 0f) continue
            val nx = dx / d; val nz = dz / d
            val held = a.holder != null || b.holder != null
            for ((o, s) in listOf(a to -1f, b to 1f)) {
                if (o.holder != null) continue
                val k = if (held) 1f else 0.5f
                o.pos[0] += nx * over * k * s; o.pos[2] += nz * over * k * s
            }
            val rel = (b.vel[0] - a.vel[0]) * nx + (b.vel[2] - a.vel[2]) * nz
            val push = if (held) 0.5f else if (rel < 0f) -rel * 0.7f else 0f
            if (push > 0.3f) onHit?.invoke(if (a.resting) b.index else a.index, (push / 3f).coerceAtMost(1f))
            for ((o, s) in listOf(a to -1f, b to 1f)) if (o.holder == null) {
                o.vel[0] += nx * push * s; o.vel[2] += nz * push * s
                o.resting = false
            }
        }
    }

    private fun upright(o: Toy, k: Float) {
        // asse su dell'oggetto (seconda colonna) verso l'alto
        val ax = -o.rot[7]; val az = o.rot[1] // su x (0,1,0)
        val s = hypot(ax, az)
        if (s < 1e-5f) { if (o.rot[4] < 0f) turn(o.rot, floatArrayOf(1f, 0f, 0f), 0.05f); return }
        val angle = atan2(s, o.rot[4])
        turn(o.rot, floatArrayOf(ax / s * angle, 0f, az / s * angle), k)
    }

    companion object {
        /** Fin dove arriva l'ombra di un oggetto, in raggi: come il 30 (al quadrato) di stanza.frag. */
        const val SHADOW = 5.4773f
        const val CAN = 0
        const val MUG = 1
        const val DONUT = 2
        const val BALL = 3
        const val CUBE = 4
        const val BASKET = 5
        /** Metri della stanza per ogni unità del mondo in cui stanno gli schermi (a 2 unità): lo schermo è a 3,2 m. */
        const val UNIT = 1.6f
        const val SCREEN = -3.2f
        private const val G = 9.81f
        private const val FLOOR = -1.15f
        const val TABLE = 0.4275f - 1.15f
        private const val BIN_X = 1.42f
        private const val BIN_Z = -2.62f
        private const val BIN_R = 0.17f
        private const val BIN_TOP = 0.36f - 1.15f
        private val BOUNCE = floatArrayOf(0.22f, 0.12f, 0.08f, 0.72f, 0.3f)
        /** Posto sul tavolino: x, z, altezza in più (vassoio), giro. */
        private val HOME = arrayOf(
            floatArrayOf(0.37f, -1.36f, 0.004f, 2.3f), floatArrayOf(-0.20f, -1.17f, 0f, -0.7f), floatArrayOf(0.10f, -1.20f, 0f, 0f),
            floatArrayOf(-0.44f, -1.36f, 0f, 0.4f), floatArrayOf(0.50f, -1.42f, 0.004f, 0.6f),
        )

        private fun rad(d: Float) = Math.toRadians(d.toDouble()).toFloat()
        private fun deg(r: Float) = Math.toDegrees(r.toDouble()).toFloat()
        private fun dist(a: FloatArray, b: FloatArray) = sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]))
        private fun yaw(a: Float) = floatArrayOf(cos(a), 0f, sin(a), 0f, 1f, 0f, -sin(a), 0f, cos(a))

        /** Gira [m] attorno a [w] (radianti al secondo, assi della stanza) per [dt]. */
        internal fun turn(m: FloatArray, w: FloatArray, dt: Float) {
            val s = sqrt(w[0] * w[0] + w[1] * w[1] + w[2] * w[2])
            val a = s * dt
            if (a < 1e-6f) return
            val x = w[0] / s; val y = w[1] / s; val z = w[2] / s
            val c = cos(a); val n = sin(a); val k = 1 - c
            val r = floatArrayOf(c + x * x * k, x * y * k - z * n, x * z * k + y * n, y * x * k + z * n, c + y * y * k, y * z * k - x * n, z * x * k - y * n, z * y * k + x * n, c + z * z * k)
            val o = FloatArray(9)
            for (i in 0..2) for (j in 0..2) o[i * 3 + j] = r[i * 3] * m[j] + r[i * 3 + 1] * m[3 + j] + r[i * 3 + 2] * m[6 + j]
            // resta una rotazione anche dopo migliaia di passi: colonne di lunghezza uno e perpendicolari
            fun col(j: Int) = floatArrayOf(o[j], o[3 + j], o[6 + j])
            fun unit(v: FloatArray): FloatArray { val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); return floatArrayOf(v[0] / l, v[1] / l, v[2] / l) }
            val u = unit(col(1)); val q = col(0); val d = q[0] * u[0] + q[1] * u[1] + q[2] * u[2]
            val e = unit(floatArrayOf(q[0] - d * u[0], q[1] - d * u[1], q[2] - d * u[2]))
            val f = floatArrayOf(e[1] * u[2] - e[2] * u[1], e[2] * u[0] - e[0] * u[2], e[0] * u[1] - e[1] * u[0])
            for (i in 0..2) { m[i * 3] = e[i]; m[i * 3 + 1] = u[i]; m[i * 3 + 2] = f[i] }
        }
    }
}
