package com.rayneodex.hands

import com.rayneodex.desktop.Place
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Dove punta un dito. Gli occhiali sono trasparenti: chi li porta vede la propria mano sopra agli schermi, quindi basta
 * prolungare la linea che va dall'occhio alla punta del dito. Occhio e dito li vede la camera del telefono appoggiato
 * davanti; la gravità e la direzione del telefono portano la linea negli assi degli schermi (X destra, Y alto, Z dietro).
 * Quello che resta storto (il telefono non è mai messo perfettamente dritto) lo toglie [calibrate].
 *
 * Solo conti, niente Android.
 */
class HandAim {
    private var heading = floatArrayOf(0f, 1f)
    private var ready = false
    /** Correzione in gradi: destra, su. */
    var yawOff = 0f
        private set
    var pitchOff = 0f
        private set

    /**
     * Angoli in gradi (destra e su positivi) della linea dall'occhio a [tip], in metri negli assi del telefono. [eye] null =
     * telefono addosso: gli occhi non si vedono, stanno sopra alla camera e un po' indietro.
     */
    fun angles(rot: FloatArray, eye: FloatArray?, tip: FloatArray, out: FloatArray, spot: Int = CameraSpot.FRONT): Boolean {
        if (!ready) {
            heading = PhoneTurn.forward(rot, spot) ?: return false
            ready = true
        }
        val a = tip[0] - (eye?.get(0) ?: 0f)
        val b = tip[1] - (eye?.get(1) ?: 0f)
        val c = tip[2] - (eye?.get(2) ?: 0f)
        val x = rot[0] * a + rot[1] * b + rot[2] * c
        val y = rot[3] * a + rot[4] * b + rot[5] * c
        var z = rot[6] * a + rot[7] * b + rot[8] * c
        val right = x * heading[1] - y * heading[0]
        var ahead = x * heading[0] + y * heading[1]
        if (eye == null) {
            z -= EYES_UP
            ahead += EYES_BACK
        }
        val far = right * right + ahead * ahead + z * z
        if (far < 0.0025f) return false // dito sul viso: la linea non significa niente
        out[0] = Math.toDegrees(atan2(right, ahead).toDouble()).toFloat() + yawOff
        out[1] = Math.toDegrees(asin((z / sqrt(far)).toDouble())).toFloat() + pitchOff
        return true
    }

    /** Chi punta sta guardando un punto noto: [seen] = angoli calcolati, [real] = angoli veri di quel punto. */
    fun calibrate(seen: FloatArray, real: FloatArray) {
        yawOff += real[0] - seen[0]
        pitchOff += real[1] - seen[1]
    }

    /** Corregge la mira di pochi gradi, senza rifare l'allineamento. */
    fun nudge(yaw: Float, pitch: Float) {
        yawOff += yaw
        pitchOff += pitch
    }

    /** Il ricentro gira gli assi degli schermi di [yaw] e [pitch] gradi: la correzione li segue. */
    fun recentered(yaw: Float, pitch: Float) {
        yawOff -= yaw
        pitchOff -= pitch
    }

    fun reset() {
        ready = false
        yawOff = 0f
        pitchOff = 0f
    }

    /** Punto su uno schermo: u da sinistra, v dall'alto, 0..1. */
    class Hit(val place: Place, val u: Float, val v: Float)

    /** Come sono disposti gli schermi (le stesse misure con cui li disegna il renderer). */
    class Wall(val places: List<Place>, val panelDeg: Float, val curved: Boolean, val aspect: Float)

    companion object {
        private const val D = 2f

        /** Dal taschino agli occhi, metri: una stima, quello che manca lo toglie l'allineamento. */
        private const val EYES_UP = 0.30f
        private const val EYES_BACK = 0.05f

        /** Direzione (gradi negli assi degli schermi) → punto 0..1 di un'immagine attaccata alla testa; null = fuori. */
        fun onView(yaw: Float, pitch: Float, head: FloatArray, hfovDeg: Float, aspect: Float, reach: Float, out: FloatArray): Boolean {
            val ry = Math.toRadians(yaw.toDouble())
            val rp = Math.toRadians(pitch.toDouble())
            val dx = sin(ry) * cos(rp)
            val dy = sin(rp)
            val dz = -cos(ry) * cos(rp)
            val ahead = -(head[2] * dx + head[5] * dy + head[8] * dz)
            if (ahead < 0.2) return false
            val half = tan(Math.toRadians(hfovDeg / 2.0))
            val u = (head[0] * dx + head[3] * dy + head[6] * dz) / ahead / half / 2 + 0.5
            val v = 0.5 - (head[1] * dx + head[4] * dy + head[7] * dz) / ahead / half * aspect / 2
            if (u < -reach || u > 1 + reach || v < -reach || v > 1 + reach) return false
            out[0] = u.coerceIn(0.0, 1.0).toFloat()
            out[1] = v.coerceIn(0.0, 1.0).toFloat()
            return true
        }

        /**
         * Distanza di una mano: quanto è grande nell'immagine rispetto a quanto è grande davvero. [world] = punti in metri
         * (x, y, z), [px] = gli stessi in pixel (x, y); si usano polso e nocche, che non si piegano.
         */
        fun depth(world: FloatArray, px: FloatArray, focal: Float): Float {
            var wx = 0f; var wy = 0f; var ix = 0f; var iy = 0f
            for (i in PALM) { wx += world[i * 3]; wy += world[i * 3 + 1]; ix += px[i * 2]; iy += px[i * 2 + 1] }
            val n = PALM.size
            wx /= n; wy /= n; ix /= n; iy /= n
            var w = 0f
            var p = 0f
            for (i in PALM) {
                w += sq(world[i * 3] - wx) + sq(world[i * 3 + 1] - wy)
                p += sq(px[i * 2] - ix) + sq(px[i * 2 + 1] - iy)
            }
            return if (p < 1f) 0f else focal * sqrt(w / p)
        }

        private val PALM = intArrayOf(0, 1, 5, 9, 13, 17)
        private fun sq(v: Float) = v * v

        /**
         * Lo schermo indicato. [eye] = spostamento degli occhi (6DoF), zero senza. Fuori dagli schermi ma vicino al bordo si
         * resta sul bordo; più lontano null.
         */
        fun hit(yaw: Float, pitch: Float, eye: FloatArray, wall: Wall, reach: Float = 0.12f): Hit? {
            val ry = Math.toRadians(yaw.toDouble())
            val rp = Math.toRadians(pitch.toDouble())
            val dx = (sin(ry) * cos(rp)).toFloat()
            val dy = sin(rp).toFloat()
            val dz = (-cos(ry) * cos(rp)).toFloat()
            var best: Hit? = null
            var bestOut = reach
            for (p in wall.places) {
                val o = local(p, wall, eye[0], eye[1], eye[2])
                val d = local(p, wall, dx, dy, dz)
                val theta = Math.toRadians(wall.panelDeg.toDouble()).toFloat()
                val width: Float
                val x: Float
                val y: Float
                if (wall.curved) {
                    // cilindro di raggio D attorno alla verticale
                    val a = d[0] * d[0] + d[2] * d[2]
                    val b = o[0] * d[0] + o[2] * d[2]
                    val disc = b * b - a * (o[0] * o[0] + o[2] * o[2] - D * D)
                    if (a < 1e-6f || disc < 0) continue
                    val t = (-b + sqrt(disc)) / a
                    width = D * theta
                    x = D * atan2(o[0] + d[0] * t, -(o[2] + d[2] * t))
                    y = o[1] + d[1] * t
                } else {
                    if (d[2] > -1e-3f) continue
                    val t = (-D - o[2]) / d[2]
                    width = 2 * D * tan(theta / 2)
                    x = o[0] + d[0] * t
                    y = o[1] + d[1] * t
                }
                val u = x / width + 0.5f
                val v = 0.5f - y / (width / wall.aspect)
                val out = maxOf(maxOf(-u, u - 1f), maxOf(-v, v - 1f)).coerceAtLeast(0f)
                if (out < bestOut) {
                    bestOut = out
                    best = Hit(p, u.coerceIn(0f, 1f), v.coerceIn(0f, 1f))
                    if (out == 0f) return best
                }
            }
            return best
        }

        /** Il contrario di [hit]: verso dove si guarda per vedere quel punto, in gradi. */
        fun toward(p: Place, u: Float, v: Float, eye: FloatArray, w: Wall, out: FloatArray) {
            val theta = Math.toRadians(w.panelDeg.toDouble())
            val width = if (w.curved) D * theta else 2 * D * tan(theta / 2)
            val turn = (u - 0.5) * theta
            val x0 = if (w.curved) D * sin(turn) else (u - 0.5) * width
            val z0 = if (w.curved) -D * cos(turn) else -D.toDouble()
            val y0 = (0.5 - v) * width / w.aspect
            val b = if (p.row == 0) 0.0 else Math.toRadians((-p.row * Place.stepY(w.panelDeg, w.curved, w.aspect)).toDouble())
            val z1 = -y0 * sin(b) + z0 * cos(b)
            val a = Math.toRadians((p.col * Place.stepX(w.panelDeg)).toDouble())
            val dx = x0 * cos(a) - z1 * sin(a) - eye[0]
            val dy = y0 * cos(b) + z0 * sin(b) - eye[1]
            val dz = x0 * sin(a) + z1 * cos(a) - eye[2]
            out[0] = Math.toDegrees(atan2(dx, -dz)).toFloat()
            out[1] = Math.toDegrees(atan2(dy, sqrt(dx * dx + dz * dz))).toFloat()
        }

        /** Inverso della posa di uno schermo nel renderer: prima attorno alla verticale, poi inclinato verso gli occhi. */
        private fun local(p: Place, w: Wall, x: Float, y: Float, z: Float): FloatArray {
            val a = Math.toRadians((p.col * Place.stepX(w.panelDeg)).toDouble())
            val x1 = (x * cos(a) + z * sin(a)).toFloat()
            val z1 = (-x * sin(a) + z * cos(a)).toFloat()
            if (p.row == 0) return floatArrayOf(x1, y, z1)
            val b = Math.toRadians((-p.row * Place.stepY(w.panelDeg, w.curved, w.aspect)).toDouble())
            return floatArrayOf(x1, (y * cos(b) - z1 * sin(b)).toFloat(), (y * sin(b) + z1 * cos(b)).toFloat())
        }
    }
}
