package com.rayneodex.render

import com.rayneodex.Prefs

/**
 * Colori adattati al pannello degli occhiali. Il telefono manda valori sRGB e nessuno li converte: SurfaceFlinger li passa come sono. Il pannello però ha primari molto
 * più carichi (dai dati che gli occhiali dichiarano: rosso 0,675/0,321, verde 0,240/0,716, blu 0,146/0,050), quindi rossi e arancioni uscivano troppo forti e
 * l'immagine sembrava calda (segnalato tre volte dall'utente, 2026-12-29 e 30). Bianco e grigi non cambiano. Confermato dal vivo il 2026-12-30: con [PANEL] i colori
 * «inizialmente erano giusti», passando per sbaglio in HDR «si sono sballati». Solo conti.
 */
object Gamut {
    /** Per colonne, in luce lineare: da sRGB ai primari del pannello, tenendo fermo il bianco. */
    val PANEL = floatArrayOf(0.7734f, 0.0301f, 0.0156f, 0.2229f, 0.9543f, 0.0758f, 0.0037f, 0.0156f, 0.9085f)
    /** Da sRGB a BT.2020, la gamma in cui gli occhiali leggono quando sono in HDR. */
    val WIDE = floatArrayOf(0.6274f, 0.0691f, 0.0164f, 0.3293f, 0.9195f, 0.0880f, 0.0433f, 0.0114f, 0.8956f)
    private val HDR = blend(WIDE, 0.7f) // un po' di colore in più resta, perché piaceva

    /** Quale conversione usare; null = nessuna. [lit] = gli occhiali sono tenuti in HDR ([HdrVeil]). */
    fun of(colors: Int, lit: Boolean): FloatArray? = when (colors) {
        Prefs.COLORS_HDR -> if (lit) HDR else PANEL
        0, Prefs.COLORS_VIVID -> PANEL
        else -> null
    }

    private fun blend(m: FloatArray, k: Float) = FloatArray(9) { m[it] * k + if (it % 4 == 0) 1 - k else 0f }
}
