package com.rayneodex.render

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Senza rotazione il video lo mette al suo posto lo schermo da sé (così l'HDR resta intero), ma solo a pixel interi, e arrotonda ogni
 * bordo per conto suo: a testa quasi ferma il video tremava e si allargava e stringeva di un pixel. Qui i pixel interi li si
 * sceglie prima: un bordo si sposta solo quando ne è uscito davvero, e la misura cambia raramente. Con una rotazione l'immagine
 * passa dalla scheda grafica, che sfuma tra un pixel e l'altro: non si tocca niente.
 */
class PixelSnap {
    private val at = IntArray(4)
    private var on = false

    fun reset() { on = false }

    /** [m] = a, b, c, d, tx, ty come in [FlatPose]; [w]x[h] = misure del video. */
    fun apply(m: FloatArray, w: Int, h: Int) {
        if (m[1] != 0f || m[2] != 0f) { on = false; return }
        val size = floatArrayOf(m[0] * w, m[3] * h)
        for (i in 0..1) {
            if (!on || abs(size[i] - at[i]) > SIZE) at[i] = size[i].roundToInt()
            // il centro resta giusto anche se la misura è trattenuta
            val from = m[4 + i] + (size[i] - at[i]) / 2
            if (!on || abs(from - at[2 + i]) > MOVE) at[2 + i] = from.roundToInt()
        }
        on = true
        m[0] = at[0].toFloat() / w
        m[3] = at[1].toFloat() / h
        m[4] = at[2].toFloat()
        m[5] = at[3].toFloat()
    }

    private companion object {
        const val MOVE = 0.7f
        const val SIZE = 1.5f
    }
}
