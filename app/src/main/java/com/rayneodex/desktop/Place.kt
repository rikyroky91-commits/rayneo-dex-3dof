package com.rayneodex.desktop

import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.tan

/** Posto di uno schermo attorno a quello centrale: [col] verso destra, [row] verso l'alto. */
enum class Place(val col: Int, val row: Int, val arrow: String, val label: String) {
    CENTER(0, 0, "", "Centro"),
    RIGHT(1, 0, "→", "Destra"),
    LEFT(-1, 0, "←", "Sinistra"),
    UP(0, 1, "↑", "Sopra"),
    DOWN(0, -1, "↓", "Sotto"),
    ;

    companion object {
        /** I posti in cui si può aggiungere uno schermo, nell'ordine usato quando non si sceglie. */
        val EXTRA = listOf(RIGHT, LEFT, UP, DOWN)

        /** Giro del pulsante freccia nella barra del titolo. */
        val TOUR = listOf(LEFT, CENTER, RIGHT, UP, DOWN)

        fun parse(text: String): List<Place> =
            text.split(',').mapNotNull { n -> EXTRA.firstOrNull { it.name == n } }.distinct()

        /** Spazio tra uno schermo e l'altro, in frazione della larghezza. */
        const val GAP = 0.04f

        /** Gradi tra il centro di uno schermo e quello accanto, in orizzontale. */
        fun stepX(panelDeg: Float) = panelDeg * (1f + GAP)

        /**
         * Gradi tra uno schermo e quello sopra: si inclina verso gli occhi, come un monitor su un braccio.
         * Da curvo gli angoli sono più vicini del centro e si toccherebbero per primi: conta la loro altezza.
         */
        fun stepY(panelDeg: Float, curved: Boolean, aspect: Float): Float {
            val half = Math.toRadians(panelDeg / 2.0)
            val halfHeight = if (curved) half / aspect / cos(half) else tan(half) / aspect
            return Math.toDegrees(2 * atan(halfHeight)).toFloat() + panelDeg * GAP
        }
    }
}
