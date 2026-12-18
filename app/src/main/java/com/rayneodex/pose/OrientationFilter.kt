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
    private var rejected = 0
    private val gateCos = cos(Math.toRadians(12.0)).toFloat()

    fun reset(upBody: FloatArray) {
        q.set(Quat.fromTwoVectors(upBody, floatArrayOf(0f, 0f, 1f)))
        integral.fill(0f)
        rejected = 0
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
            // Accetta la gravità solo se vicina alla stima, salvo un errore persistente (recupero).
            val accept = dot > gateCos || rejected > 240
            if (accept) {
                val boost = if (dot > gateCos) 1f else 4f
                val ex = ny * vz - nz * vy
                val ey = nz * vx - nx * vz
                val ez = nx * vy - ny * vx
                integral[0] += ki * ex * dt
                integral[1] += ki * ey * dt
                integral[2] += ki * ez * dt
                wx += kp * boost * ex + integral[0]
                wy += kp * boost * ey + integral[1]
                wz += kp * boost * ez + integral[2]
                if (dot > gateCos) rejected = 0
            } else {
                rejected++
            }
        }
        q.set(q * Quat.fromRotationVector(wx * dt, wy * dt, wz * dt)).normalize()
    }
}
