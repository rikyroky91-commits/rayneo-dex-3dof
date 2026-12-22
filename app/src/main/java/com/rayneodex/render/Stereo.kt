package com.rayneodex.render

/**
 * Modalità 3D degli occhiali: l'immagine diventa 3840x1080, metà per occhio. Si accende dagli occhiali; qui la si riconosce
 * dalle misure e si disegna una vista per occhio.
 */
object Stereo {
    /** Distanza tra gli occhi, metri. */
    const val IPD = 0.063f
    /** Distanza a cui le lenti mettono l'immagine: un punto a questa distanza coincide nei due occhi. */
    const val OPTICS = 6f

    const val FLAT = 0
    const val HALF_SBS = 1
    const val FULL_SBS = 2
    const val TOP_BOTTOM = 3
    val LABELS = listOf("no", "affiancato", "affiancato largo (32:9)", "sopra/sotto")

    fun isSideBySide(width: Int, height: Int) = height > 0 && width >= height * 3

    /** Parte dell'immagine per l'occhio [eye] (0 = sinistro): u0, v0, larghezza, altezza; v cresce verso l'alto. */
    fun crop(format: Int, eye: Int, out: FloatArray) {
        when (format) {
            HALF_SBS -> set(out, 0.5f * eye, 0f, 0.5f, 1f)
            // in uno schermo 16:9 un video 32:9 occupa metà altezza, al centro
            FULL_SBS -> set(out, 0.5f * eye, 0.25f, 0.5f, 0.5f)
            TOP_BOTTOM -> set(out, 0f, 0.5f * (1 - eye), 1f, 0.5f)
            else -> set(out, 0f, 0f, 1f, 1f)
        }
    }

    private fun set(o: FloatArray, a: Float, b: Float, c: Float, d: Float) {
        o[0] = a; o[1] = b; o[2] = c; o[3] = d
    }

    /** Da prospettiva e vista «al centro» a quelle di un occhio (matrici OpenGL a colonne). [metres] = metri per unità. */
    fun shift(proj: FloatArray, view: FloatArray, eye: Int, metres: Float = 1f) {
        val side = if (eye == 0) 1f else -1f // l'occhio sinistro vede tutto spostato a destra
        view[12] += side * IPD / 2 / metres
        proj[8] += side * proj[0] * IPD / (2 * OPTICS)
    }
}
