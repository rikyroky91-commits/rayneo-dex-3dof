package com.rayneodex.render

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.tan

/**
 * Dove va disegnato uno schermo piatto fermo nello spazio quando lo strato si può solo spostare, scalare, ruotare e
 * inclinare (niente prospettiva: SurfaceFlinger la scarta). Il punto del video che si sta guardando va **esattamente** dove deve
 * stare; attorno si cerca la trasformazione più vicina a quella vera, pesando di più i punti vicini. Prima anche quel punto era una
 * media: girando la testa di 5-10° il video scivolava di 4-5 pixel proprio dove si guardava, cosa che sul desktop non succede
 * («deriva solo nel Cinema», 2026-12-23). Ai bordi resta l'errore della prospettiva mancante (fino a ~35 pixel a 10°).
 */
object FlatPose {
    private const val N = 6
    private const val MIN_DEPTH = 0.15f
    /** Quanto contano i punti lontani dal centro della vista. */
    private const val NEAR = 0.06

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
        fun depth(px: Double, py: Double) = -(head[2] * px + head[5] * py + head[8] * pz)
        // vista = head^T · punto (z verso dietro)
        fun sx(px: Double, py: Double, depth: Double) = focal * (head[0] * px + head[3] * py + head[6] * pz) / depth
        fun sy(px: Double, py: Double, depth: Double) = -focal * (head[1] * px + head[4] * py + head[7] * pz) / depth

        // il punto dello schermo sotto allo sguardo (il più vicino, se si guarda fuori): sguardo = head · (0, 0, -1)
        val gz = -head[8].toDouble()
        if (gz > -0.05) return false
        val u0 = ((ex + -head[2] * (pz / gz)) / (k * w / 2)).let { if (it.isFinite()) it.coerceIn(-1.0, 1.0) else 0.0 }
        val v0 = (-(ey + -head[5] * (pz / gz)) / (k * h / 2)).let { if (it.isFinite()) it.coerceIn(-1.0, 1.0) else 0.0 }
        val px0 = u0 * w / 2 * k - ex
        val py0 = -v0 * h / 2 * k - ey
        val d0 = depth(px0, py0)
        if (d0 < MIN_DEPTH) return false
        val x0 = sx(px0, py0, d0)
        val y0 = sy(px0, py0, d0)

        // minimi quadrati pesati delle differenze da quel punto, in pixel
        var suu = 0.0; var suv = 0.0; var svv = 0.0
        var xu = 0.0; var xv = 0.0; var yu = 0.0; var yv = 0.0
        var visible = false
        for (i in 0..N) for (j in 0..N) {
            val u = i * 2.0 / N - 1
            val v = j * 2.0 / N - 1
            val px = u * w / 2 * k - ex
            val py = -v * h / 2 * k - ey
            val d = depth(px, py)
            if (d < MIN_DEPTH) continue
            val x = sx(px, py, d)
            val y = sy(px, py, d)
            if (abs(x) < w * 0.6 && abs(y) < h * 0.6) visible = true
            val p = exp(-((x * x + y * y) / (w * w * NEAR)).coerceAtMost(30.0)) + 1e-9
            val du = (u - u0) * w / 2
            val dv = (v - v0) * h / 2
            suu += p * du * du; suv += p * du * dv; svv += p * dv * dv
            xu += p * (x - x0) * du; xv += p * (x - x0) * dv
            yu += p * (y - y0) * du; yv += p * (y - y0) * dv
        }
        if (!visible) return false
        val a: Double; val b: Double; val c: Double; val d: Double
        if (straight) {
            if (suu < 1e-9 || svv < 1e-9) return false
            a = xu / suu; b = 0.0; c = 0.0; d = yv / svv
        } else {
            val det = suu * svv - suv * suv
            if (abs(det) < 1e-9) return false
            a = (xu * svv - xv * suv) / det; b = (xv * suu - xu * suv) / det
            c = (yu * svv - yv * suv) / det; d = (yv * suu - yu * suv) / det
        }
        val atX = (u0 + 1) * w / 2
        val atY = (v0 + 1) * h / 2
        out[0] = a.toFloat(); out[1] = b.toFloat(); out[2] = c.toFloat(); out[3] = d.toFloat()
        out[4] = (x0 + w / 2.0 - a * atX - b * atY).toFloat()
        out[5] = (y0 + h / 2.0 - c * atX - d * atY).toFloat()
        return true
    }
}
