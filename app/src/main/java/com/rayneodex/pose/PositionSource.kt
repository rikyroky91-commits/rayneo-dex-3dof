package com.rayneodex.pose

import com.rayneodex.Prefs

/**
 * Dove si trovano gli occhi, in metri, negli assi del riferimento (X destra, Y alto, Z dietro) e rispetto a dov'erano
 * al ricentro. La rotazione resta sempre dei sensori degli occhiali: da qui arriva solo lo spostamento, quindi una
 * camera o il PC si potranno aggiungere senza toccare il resto.
 */
interface PositionSource {
    /** [head] = orientamento della testa (3x3 a righe, come PoseSource). Falso se la posizione non si sa. */
    fun position(head: FloatArray, nowNanos: Long, out: FloatArray): Boolean
}

/**
 * Modello del collo: girando la testa gli occhi non ruotano sul posto, descrivono un arco attorno alla base del collo.
 * Si ricava dalla sola rotazione, quindi non aggiunge deriva né ritardo. Non sa niente degli spostamenti del corpo.
 */
class NeckModel(private val scale: () -> Float) : PositionSource {
    override fun position(head: FloatArray, nowNanos: Long, out: FloatArray): Boolean {
        val k = scale()
        // R·o - o, con o = occhi rispetto al collo = (0, UP, -FORWARD)
        out[0] = k * (head[1] * UP - head[2] * FORWARD)
        out[1] = k * (head[4] * UP - head[5] * FORWARD - UP)
        out[2] = k * (head[7] * UP - head[8] * FORWARD + FORWARD)
        return true
    }

    private companion object {
        const val FORWARD = 0.10f
        const val UP = 0.11f
    }
}

/** Sceglie la fonte della posizione e la tiene in limiti sicuri: lo schermo è a 2 m, non ci si deve finire dentro. */
object EyePosition {
    private const val MAX = 0.6f
    private val neck = NeckModel { if (Prefs.neckLevel >= 2) 2f else 1f }

    fun compute(head: FloatArray, nowNanos: Long, out: FloatArray) {
        // con «Segui la testa» lo schermo non è fermo nello spazio: lo spostamento non ha senso
        val source: PositionSource? = if (Prefs.neckLevel > 0 && !Prefs.smoothFollow) neck else null
        if (source == null || !source.position(head, nowNanos, out)) {
            out.fill(0f)
            return
        }
        for (i in 0..2) out[i] = if (out[i].isFinite()) out[i].coerceIn(-MAX, MAX) else 0f
    }
}
