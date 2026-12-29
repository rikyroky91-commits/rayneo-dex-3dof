package com.rayneodex.hands

import kotlin.math.hypot
import kotlin.math.max

/**
 * Scarta le mani fantasma: con la mano vicina alla camera la rete prende le sole dita per un'altra mano, piccola la metà e nello stesso punto. Nella prova
 * guidata del 2026-12-29 succedeva di continuo, e mentre comandava lei un pizzico andava perso. Una seconda mano vera è grande quasi come la prima, o sta altrove.
 *
 * Solo conti, sui punti in pixel (x, y per 21).
 */
class GhostHands {
    private var real: List<FloatArray> = emptyList()
    private var at = 0L

    /** Quali di [hands] sono vere, nello stesso ordine. */
    fun real(hands: List<FloatArray>, t: Long): List<Boolean> {
        val refs = ArrayList<FloatArray>()
        if (t - at < KEEP_NS) refs += real
        val ok = BooleanArray(hands.size)
        val kept = ArrayList<FloatArray>()
        for (i in hands.indices.sortedByDescending { size(hands[it]) }) {
            if (refs.any { inside(hands[i], it) }) continue
            ok[i] = true
            refs += hands[i]
            kept += hands[i]
        }
        if (kept.isNotEmpty()) { real = kept; at = t }
        return ok.toList()
    }

    private fun size(p: FloatArray) = max(far(p, 0, 9), far(p, 5, 17))

    private fun far(p: FloatArray, a: Int, b: Int) = hypot(p[a * 2] - p[b * 2], p[a * 2 + 1] - p[b * 2 + 1])

    /** [p] è molto più piccola di [big] e sta dentro al suo riquadro. */
    private fun inside(p: FloatArray, big: FloatArray): Boolean {
        val s = size(big)
        if (size(p) >= s * SMALL) return false
        val room = s * 0.15f
        for (axis in 0..1) {
            var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE; var mid = 0f
            for (k in 0 until 21) { val v = big[k * 2 + axis]; lo = minOf(lo, v); hi = maxOf(hi, v); mid += p[k * 2 + axis] / 21 }
            if (mid < lo - room || mid > hi + room) return false
        }
        return true
    }

    private companion object {
        const val SMALL = 0.62f
        /** Se la mano vera non si vede più da tanto, quella piccola vale. */
        const val KEEP_NS = 300_000_000L
    }
}
