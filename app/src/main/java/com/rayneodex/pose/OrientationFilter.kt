package com.rayneodex.pose

import com.rayneodex.math.Quat
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Filtro complementare a 6 assi (Mahony senza parte integrale): integra il giroscopio e corregge piano piano
 * beccheggio e rollio con la gravità misurata dall'accelerometro.
 * Niente integrale: durante i movimenti si caricava e, siccome l'imbardata non ha riferimento, restava lì a far
 * ruotare lo schermo anche da fermi (12 °/min misurati il 2026-12-21). Il bias lo stima HeadPose, solo da fermi.
 * L'imbardata non ha riferimento assoluto (niente magnetometro): si corregge col ricentraggio.
 */
class OrientationFilter {
    val q = Quat()
    var kp = 0.3f

    private val r = FloatArray(9)
    private var rejectedSec = 0f

    /** Quanto la gravità dissente dall'ultima stima (prodotto vettoriale); vale solo se [tiltValid]. Lo usa [WornBias]. */
    val tiltError = FloatArray(3)
    var tiltValid = false
        private set
    private val gateCos = cos(Math.toRadians(12.0)).toFloat()

    /**
     * Assestamento: dopo un buco nei dati (~0,7 s quando il telefono cambia modalità dello schermo) l'inclinazione può
     * essere sbagliata di 10° e con kp normale servono più di 3 s per rientrare. Finché dura, a testa quasi ferma, la
     * correzione è più forte. Non va lasciata sempre attiva: nei movimenti darebbe scatti (20-37 °/s sui dati veri).
     */
    var settling = false
        private set
    private var settleSec = 0f
    private var goodSec = 0f

    fun settle() {
        settling = true
        settleSec = 0f
        goodSec = 0f
    }

    /** Toglie dall'imbardata (rotazione attorno alla verticale) quanto l'errore [w] (rad/s) ha aggiunto in [sec] secondi. */
    fun turnBack(w: FloatArray, sec: Float) {
        q.toMatrix(r)
        val a = -(w[0] * r[6] + w[1] * r[7] + w[2] * r[8]) * sec
        q.set(Quat.fromRotationVector(0f, 0f, a) * q).normalize()
    }

    /** Quanto di [w] (giroscopio, qualsiasi unità) è rotazione attorno alla verticale. */
    fun aroundUp(wx: Float, wy: Float, wz: Float): Float {
        q.toMatrix(r)
        return wx * r[6] + wy * r[7] + wz * r[8]
    }

    /** Gira l'imbardata di [a] radianti. */
    fun turn(a: Float) {
        q.set(Quat.fromRotationVector(0f, 0f, a) * q).normalize()
    }

    fun reset(upBody: FloatArray) {
        q.set(Quat.fromTwoVectors(upBody, floatArrayOf(0f, 0f, 1f)))
        rejectedSec = 0f
    }

    /** Giroscopio in rad/s (già senza bias), accelerometro in m/s², dt in secondi. */
    fun update(gx: Float, gy: Float, gz: Float, ax: Float, ay: Float, az: Float, dt: Float) {
        var wx = gx
        var wy = gy
        var wz = gz
        tiltValid = false
        val an = sqrt(ax * ax + ay * ay + az * az)
        val slow = gx * gx + gy * gy + gz * gz < 0.25f // meno di ~30 °/s
        if (settling) {
            settleSec += dt
            if (settleSec > 4f) settling = false
        }
        if (an in 9.3f..10.4f) {
            val nx = ax / an; val ny = ay / an; val nz = az / an
            q.toMatrix(r)
            // "su" del mondo visto dal corpo = terza riga di R
            val vx = r[6]; val vy = r[7]; val vz = r[8]
            val dot = nx * vx + ny * vy + nz * vz
            // Accetta la gravità solo se vicina alla stima, salvo un errore persistente (recupero dopo 1,5 s).
            val fast = settling && slow
            val accept = fast || dot > gateCos || rejectedSec >= RECOVER_SEC
            if (accept) {
                val boost = if (fast) 20f else if (dot > gateCos) 1f else 12f
                val ex = ny * vz - nz * vy
                val ey = nz * vx - nx * vz
                val ez = nx * vy - ny * vx
                if (dot > gateCos) rejectedSec = 0f
                if (boost == 1f) {
                    tiltError[0] = ex; tiltError[1] = ey; tiltError[2] = ez
                    tiltValid = true
                }
                if (fast) {
                    goodSec = if (dot > SETTLED_COS) goodSec + dt else 0f
                    if (goodSec > 0.15f) settling = false
                }
                wx += kp * boost * ex
                wy += kp * boost * ey
                wz += kp * boost * ez
            } else {
                rejectedSec += dt
            }
        } else {
            rejectedSec = 0f
        }
        q.set(q * Quat.fromRotationVector(wx * dt, wy * dt, wz * dt)).normalize()
    }

    companion object {
        private const val RECOVER_SEC = 1.5f
        private const val SETTLED_COS = 0.99985f // 1°
    }
}
