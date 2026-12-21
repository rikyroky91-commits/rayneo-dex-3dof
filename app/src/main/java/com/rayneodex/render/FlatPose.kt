package com.rayneodex.render

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.tan

/**
 * Dove va disegnato uno schermo piatto fermo nello spazio quando lo strato si può solo spostare, scalare, ruotare e
 * inclinare (niente prospettiva: SurfaceFlinger la scarta). Si cerca la trasformazione che si avvicina di più a quella
 * vera, pesando di più i punti vicini al centro della vista, dove si guarda.
 */
object FlatPose {
    private const val N = 6
    private const val MIN_DEPTH = 0.15f

    /**
     * [head] = orientamento della testa (3x3 a righe, come PoseSource). Scrive in [out] a, b, c, d, tx, ty in pixel:
     * x' = a·x + b·y + tx, y' = c·x + d·y + ty. Falso se lo schermo è dietro o fuori dalla vista.
     * [straight]: solo spostamento e scala, che lo schermo sa fare da sé; con una rotazione, anche minima, lo strato
     * passa dalla GPU. [eye] = spostamento degli occhi, in multipli della distanza dello schermo.
     */
    fun compute(head: FloatArray, w: Int, h: Int, hfovDeg: Float, panelDeg: Float, out: FloatArray, straight: Boolean = false,
                eye: FloatArray? = null): Boolean {
        val ex = eye?.get(0) ?: 0f
        val ey = eye?.get(1) ?: 0f
        val pz = -1.0 - (eye?.get(2) ?: 0f)
        val focal = w / 2.0 / tan(Math.toRadians(hfovDeg / 2.0))
        val half = tan(Math.toRadians(panelDeg.coerceAtMost(150f) / 2.0))
        val k = half / (w / 2.0) // pixel del video -> spazio, a distanza 1
        // somme dei minimi quadrati pesati, con coordinate centrate (u, v) tra -1 e 1
        var s = 0.0; var su = 0.0; var sv = 0.0; var suu = 0.0; var suv = 0.0; var svv = 0.0
        var x0 = 0.0; var xu = 0.0; var xv = 0.0; var y0 = 0.0; var yu = 0.0; var yv = 0.0
        var visible = false
        for (i in 0..N) for (j in 0..N) {
            val u = i * 2.0 / N - 1
            val v = j * 2.0 / N - 1
            val px = u * w / 2 * k - ex
            val py = -v * h / 2 * k - ey
            // vista = head^T · punto (z verso dietro)
            val vx = head[0] * px + head[3] * py + head[6] * pz
            val vy = head[1] * px + head[4] * py + head[7] * pz
            val depth = -(head[2] * px + head[5] * py + head[8] * pz)
            if (depth < MIN_DEPTH) continue
            val sx = focal * vx / depth
            val sy = -focal * vy / depth
            if (abs(sx) < w * 0.6 && abs(sy) < h * 0.6) visible = true
            val r2 = (sx * sx + sy * sy) / (w * w * 0.09)
            val p = exp(-r2.coerceAtMost(30.0)) + 1e-9
            s += p; su += p * u; sv += p * v; suu += p * u * u; suv += p * u * v; svv += p * v * v
            x0 += p * sx; xu += p * sx * u; xv += p * sx * v
            y0 += p * sy; yu += p * sy * u; yv += p * sy * v
        }
        if (!visible) return false
        // soluzione 3x3 simmetrica (Cramer)
        val c00 = suu * svv - suv * suv
        val c01 = suv * sv - su * svv
        val c02 = su * suv - suu * sv
        val det = s * c00 + su * c01 + sv * c02
        if (abs(det) < 1e-15) return false
        val c11 = s * svv - sv * sv
        val c12 = su * sv - s * suv
        val c22 = s * suu - su * su
        fun solve(r0: Double, r1: Double, r2: Double, at: Int) = when (at) {
            0 -> (c00 * r0 + c01 * r1 + c02 * r2) / det
            1 -> (c01 * r0 + c11 * r1 + c12 * r2) / det
            else -> (c02 * r0 + c12 * r1 + c22 * r2) / det
        }
        val a = solve(x0, xu, xv, 1) / (w / 2.0)
        val b = solve(x0, xu, xv, 2) / (h / 2.0)
        val c = solve(y0, yu, yv, 1) / (w / 2.0)
        val d = solve(y0, yu, yv, 2) / (h / 2.0)
        val sb = if (straight) 0.0 else b
        val sc = if (straight) 0.0 else c
        out[0] = a.toFloat(); out[1] = sb.toFloat(); out[2] = sc.toFloat(); out[3] = d.toFloat()
        out[4] = (solve(x0, xu, xv, 0) + w / 2.0 - a * w / 2 - sb * h / 2).toFloat()
        out[5] = (solve(y0, yu, yv, 0) + h / 2.0 - sc * w / 2 - d * h / 2).toFloat()
        return true
    }
}
