package com.rayneodex.pose

import com.rayneodex.math.Quat
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Filtro complementare a 6 assi (stile Mahony): integra il giroscopio e corregge
 * beccheggio e rollio con la gravità misurata dall'accelerometro.
 * L'imbardata non ha riferimento assoluto (niente magnetometro): si corregge col ricentraggio.
 */
class OrientationFilter {
    val q = Quat()
    var kp = 1.2f
    var ki = 0.02f

    private val integral = FloatArray(3)
    private val r = FloatArray(9)
    private var rejectedSec = 0f
    private val gateCos = cos(Math.toRadians(12.0)).toFloat()

    fun reset(upBody: FloatArray) {
        q.set(Quat.fromTwoVectors(upBody, floatArrayOf(0f, 0f, 1f)))
        integral.fill(0f)
        rejectedSec = 0f
    }

    /** Giroscopio in rad/s (già senza bias), accelerometro in m/s², dt in secondi. */
    fun update(gx: Float, gy: Float, gz: Float, ax: Float, ay: Float, az: Float, dt: Float) {
        var wx = gx
        var wy = gy
        var wz = gz
        val an = sqrt(ax * ax + ay * ay + az * az)
        if (an in 9.0f..10.6f) {
            val nx = ax / an; val ny = ay / an; val nz = az / an
            q.toMatrix(r)
            // "su" del mondo visto dal corpo = terza riga di R
            val vx = r[6]; val vy = r[7]; val vz = r[8]
            val dot = nx * vx + ny * vy + nz * vz
            // Accetta la gravità solo se vicina alla stima, salvo un errore persistente (recupero dopo 1,5 s).
            val accept = dot > gateCos || rejectedSec >= RECOVER_SEC
            if (accept) {
                val boost = if (dot > gateCos) 1f else 4f
                val ex = ny * vz - nz * vy
                val ey = nz * vx - nx * vz
                val ez = nx * vy - ny * vx
                if (dot > gateCos) {
                    integral[0] = (integral[0] + ki * ex * dt).coerceIn(-MAX_INTEGRAL, MAX_INTEGRAL)
                    integral[1] = (integral[1] + ki * ey * dt).coerceIn(-MAX_INTEGRAL, MAX_INTEGRAL)
                    integral[2] = (integral[2] + ki * ez * dt).coerceIn(-MAX_INTEGRAL, MAX_INTEGRAL)
                    rejectedSec = 0f
                }
                wx += kp * boost * ex + integral[0]
                wy += kp * boost * ey + integral[1]
                wz += kp * boost * ez + integral[2]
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
        private const val MAX_INTEGRAL = 0.06981317f // ±4°/s in rad/s, evita wind-up dell'integrale
    }
}
