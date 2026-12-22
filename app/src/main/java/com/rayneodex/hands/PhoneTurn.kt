package com.rayneodex.hands

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Dove sta il telefono quando la sua camera guarda le mani o il viso. */
object CameraSpot {
    /** Davanti a chi lo usa, con lo schermo verso di lui. */
    const val FRONT = 0
    /** Davanti, ma girato: guarda la camera posteriore, più nitida. */
    const val REAR = 1
    /** Addosso (taschino, collo): la camera posteriore vede quello che vede lui. Il viso non c'è. */
    const val BODY = 2
}

/**
 * Telefono in verticale, in orizzontale o capovolto, camera davanti o dietro: tutto riportato agli assi del telefono
 * (X verso destra guardando lo schermo, Y verso il lato alto, Z fuori dallo schermo). Lo decide la gravità, non la
 * rotazione dello schermo, che col telefono nero resta bloccata. Solo conti, niente Android.
 */
object PhoneTurn {
    /**
     * Quarti di giro (0, 90, 180, 270 in senso orario) da aggiungere all'immagine già dritta per il telefono in verticale,
     * perché l'alto dell'immagine sia l'alto vero. Vicino ai 45° resta [previous]: le mani non devono saltare.
     */
    fun quarter(rot: FloatArray, front: Boolean, previous: Int): Int {
        val ux = rot[6]
        val uy = rot[7]
        if (sqrt(ux * ux + uy * uy) < 0.35f) return previous // quasi piatto: la gravità non dice niente
        val leaning = Math.toDegrees(atan2(if (front) -ux else ux, uy).toDouble())
        val need = ((-leaning % 360) + 360) % 360
        val off = abs((need - previous + 540) % 360 - 180)
        return if (off < 58) previous else (Math.round(need / 90).toInt() * 90) % 360
    }

    /** Punto dell'immagine girata di [turn] (x a destra, y in giù, in frazioni della distanza) → direzione, distanza [z]. */
    fun toDevice(x: Float, y: Float, z: Float, turn: Int, front: Boolean, out: FloatArray) {
        val a = Math.toRadians(turn.toDouble())
        val ix = (x * cos(a) + y * sin(a)).toFloat()
        val iy = (-x * sin(a) + y * cos(a)).toFloat()
        out[0] = (if (front) -ix else ix) * z
        out[1] = -iy * z
        out[2] = if (front) z else -z
    }

    /**
     * Direzione orizzontale in cui guarda chi usa il telefono: attraverso lo schermo se lo ha davanti, fuori dallo schermo se
     * è girato, come il dorso se lo ha addosso. Quasi piatto conta il lato che sta più in alto.
     */
    fun forward(r: FloatArray, spot: Int): FloatArray? {
        val x: Float
        val y: Float
        if (r[2] * r[2] + r[5] * r[5] > 0.25f) {
            val s = if (spot == CameraSpot.REAR) 1f else -1f
            x = r[2] * s; y = r[5] * s
        } else if (abs(r[6]) > 0.15f && abs(r[6]) > abs(r[7])) {
            val s = if (r[6] < 0) -1f else 1f
            x = r[0] * s; y = r[3] * s
        } else {
            val s = if (r[7] < -0.15f) -1f else 1f
            x = r[1] * s; y = r[4] * s
        }
        val l = sqrt(x * x + y * y)
        return if (l < 0.05f) null else floatArrayOf(x / l, y / l)
    }
}
