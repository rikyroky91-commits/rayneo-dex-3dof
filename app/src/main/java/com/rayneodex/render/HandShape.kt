package com.rayneodex.render

import kotlin.math.floor
import kotlin.math.hypot

/**
 * Dai 21 punti di una mano a una sagoma gradevole: ogni dito è una curva continua che si assottiglia verso la punta, il palmo un
 * contorno arrotondato, il polso una direzione lungo cui sfumare. Solo conti, niente Android.
 */
internal class HandShape {
    /** 5 dita, 8 punti ciascuno: x, y, raggio. */
    val fingers = FloatArray(5 * STEPS * 3)
    val palm = FloatArray(16)
    /** Polso, e verso delle nocche diviso per la lunghezza al quadrato. */
    val axis = FloatArray(4)
    private val c = FloatArray(14)

    /** [h] = x e y dei 21 punti, in metri. */
    fun set(h: FloatArray) {
        for (f in 0 until 5) finger(h, f)
        val kx = (h[10] + h[34]) / 2 - h[0]
        val ky = (h[11] + h[35]) / 2 - h[1]
        val l = hypot(kx, ky).coerceAtLeast(0.01f)
        axis[0] = h[0]; axis[1] = h[1]; axis[2] = kx / (l * l); axis[3] = ky / (l * l)
        var nx = -ky / l
        var ny = kx / l
        // dalla parte del pollice, qualunque mano sia
        if ((h[10] - h[34]) * nx + (h[11] - h[35]) * ny < 0) { nx = -nx; ny = -ny }
        val bx = h[0] - kx * 0.22f
        val by = h[1] - ky * 0.22f
        palm[0] = bx + nx * WRIST; palm[1] = by + ny * WRIST
        between(h, 0, 1, 0.85f, 1)
        between(h, 1, 5, 0.55f, 2)
        between(h, 5, 0, 0.04f, 3)
        between(h, 9, 0, 0.02f, 4)
        between(h, 13, 0, 0.03f, 5)
        between(h, 17, 0, 0.06f, 6)
        palm[14] = bx - nx * WRIST; palm[15] = by - ny * WRIST
    }

    private fun between(h: FloatArray, a: Int, b: Int, t: Float, to: Int) {
        for (k in 0..1) palm[to * 2 + k] = h[a * 2 + k] + (h[b * 2 + k] - h[a * 2 + k]) * t
    }

    private fun finger(h: FloatArray, f: Int) {
        for (k in 0..1) {
            fun joint(i: Int) = h[(f * 4 + i) * 2 + k]
            // radice dentro al palmo, giunture smussate, un punto in più per parte per la curva
            c[2 + k] = h[k] + (joint(1) - h[k]) * if (f == 0) 0.55f else 0.72f
            c[4 + k] = joint(1)
            c[6 + k] = (joint(1) + 4 * joint(2) + joint(3)) / 6
            c[8 + k] = (joint(2) + 4 * joint(3) + joint(4)) / 6
            c[10 + k] = joint(4)
            c[k] = c[2 + k]
            c[12 + k] = 2 * c[10 + k] - c[8 + k]
        }
        for (i in 0 until STEPS) {
            val u = i / (STEPS - 1f) * 4
            val n = floor(u).toInt().coerceAtMost(3)
            val t = u - n
            val at = (f * STEPS + i) * 3
            for (k in 0..1) {
                val a = c[n * 2 + k]; val b = c[n * 2 + 2 + k]; val d = c[n * 2 + 4 + k]; val e = c[n * 2 + 6 + k]
                fingers[at + k] = 0.5f * (2 * b + (d - a) * t + (2 * a - 5 * b + 4 * d - e) * t * t + (3 * b - a - 3 * d + e) * t * t * t)
            }
            fingers[at + 2] = ROOT[f] + (TIP[f] - ROOT[f]) * i / (STEPS - 1f)
        }
    }

    private companion object {
        const val STEPS = 8
        const val WRIST = 0.0125f
        val ROOT = floatArrayOf(0.0122f, 0.0108f, 0.0110f, 0.0106f, 0.0096f)
        val TIP = floatArrayOf(0.0092f, 0.0082f, 0.0083f, 0.0081f, 0.0072f)
    }
}
