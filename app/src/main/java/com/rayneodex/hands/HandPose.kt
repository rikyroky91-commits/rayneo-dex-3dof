package com.rayneodex.hands

import kotlin.math.sqrt

/**
 * Cosa sta facendo una mano, dai suoi 21 punti in metri (MediaPipe): pizzico, dito che punta, palmo aperto.
 * Soglie diverse per iniziare e finire il pizzico, così al limite non tremola. Solo conti, niente Android.
 */
class HandPose {
    var pinched = false
        private set
    /** Indice disteso, o pizzico in corso: la mano sta comandando il puntatore. */
    var pointing = false
        private set
    /** Palmo tenuto aperto e alto: vero una sola volta per gesto. */
    var palm = false
        private set

    private var openFrames = 0
    private var palmSince = 0L
    private var palmDone = false

    fun update(w: FloatArray, t: Long) {
        val hand = dist(w, 0, 9).coerceAtLeast(0.03f)
        val gap = dist(w, 4, 8) / hand
        if (!pinched && gap < CLOSE) {
            pinched = true
            openFrames = 0
        } else if (pinched) {
            // un fotogramma sbagliato non deve lasciare la presa a metà trascinamento
            openFrames = if (gap > OPEN) openFrames + 1 else 0
            if (openFrames >= 2) pinched = false
        }
        val index = extended(w, 6, 8)
        pointing = pinched || index
        val open = !pinched && index && extended(w, 10, 12) && extended(w, 14, 16) && extended(w, 18, 20) && gap > 0.6f &&
            w[12 * 3 + 1] < w[1] - 0.06f // dita verso l'alto (Y dell'immagine cresce verso il basso)
        palm = false
        if (!open) {
            palmSince = 0L
            palmDone = false
        } else {
            if (palmSince == 0L) palmSince = t
            if (!palmDone && t - palmSince > PALM_NS) {
                palmDone = true
                palm = true
            }
        }
    }

    /** Il palmo aperto non deve muovere il puntatore mentre si aspetta il menu. */
    val waving get() = palmSince != 0L

    private fun extended(w: FloatArray, joint: Int, tip: Int) = dist(w, 0, tip) > dist(w, 0, joint) * 1.12f

    private fun dist(w: FloatArray, a: Int, b: Int): Float {
        val x = w[a * 3] - w[b * 3]
        val y = w[a * 3 + 1] - w[b * 3 + 1]
        val z = w[a * 3 + 2] - w[b * 3 + 2]
        return sqrt(x * x + y * y + z * z)
    }

    companion object {
        const val CLOSE = 0.27f
        const val OPEN = 0.42f
        const val PALM_NS = 700_000_000L
    }
}
