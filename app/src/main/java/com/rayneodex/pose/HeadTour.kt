package com.rayneodex.pose

import com.rayneodex.math.Mat3
import com.rayneodex.math.Quat
import kotlin.math.PI
import kotlin.math.sin

/**
 * Una testa finta che guarda in giro, per registrare i video dimostrativi con gli occhiali sul tavolo. Tappe
 * «secondi:gradi a destra:gradi in alto» separate da virgole; fra una e l'altra il movimento parte e arriva piano, con un
 * filo di ondeggiamento come una testa vera. Parte solo da adb: `am broadcast -a com.rayneodex.RECORD --es giro 0:0:0,3:25:0`.
 */
class HeadTour(text: String, private val startNs: Long) {
    private val stops = text.split(',').map { s -> s.trim().split(':').map { it.toFloat() } }.sortedBy { it[0] }

    init {
        require(stops.isNotEmpty() && stops.all { it.size == 3 }) { "tappe non valide" }
    }

    /** False quando il giro è finito. */
    fun head(nowNs: Long, out: FloatArray): Boolean {
        val t = (nowNs - startNs) / 1e9f
        if (t > stops.last()[0]) return false
        val i = stops.indexOfLast { it[0] <= t }.coerceAtLeast(0)
        val a = stops[i]
        val b = stops.getOrElse(i + 1) { a }
        val u = if (b[0] > a[0]) ((t - a[0]) / (b[0] - a[0])).coerceIn(0f, 1f) else 0f
        val s = u * u * u * (u * (u * 6 - 15) + 10)
        val yaw = a[1] + (b[1] - a[1]) * s + 0.25f * sin(t * 0.9f)
        val pitch = a[2] + (b[2] - a[2]) * s + 0.18f * sin(t * 1.3f)
        val turn = FloatArray(9)
        val nod = FloatArray(9)
        Quat.fromRotationVector(0f, -yaw * RAD, 0f).toMatrix(turn)
        Quat.fromRotationVector(pitch * RAD, 0f, 0f).toMatrix(nod)
        Mat3.mul(turn, nod, out)
        return true
    }

    private companion object {
        const val RAD = (PI / 180).toFloat()
    }
}
