package com.rayneodex.hands

/** Immagine della camera (YUV 4:2:0) → ARGB già raddrizzata di [turn] gradi in senso orario. */
internal object Yuv {
    fun upright(
        y: ByteArray, u: ByteArray, v: ByteArray, w: Int, h: Int,
        rowY: Int, rowUv: Int, stepUv: Int, turn: Int, out: IntArray,
    ) {
        val sideways = turn % 180 != 0
        val ow = if (sideways) h else w
        // posizione in uscita del punto (0,0) e passi per x e y della camera
        val start: Int
        val dx: Int
        val dy: Int
        when (turn) {
            90 -> { start = ow - 1; dx = ow; dy = -1 }
            180 -> { start = w * h - 1; dx = -1; dy = -ow }
            270 -> { start = ow * (w - 1); dx = -ow; dy = 1 }
            else -> { start = 0; dx = 1; dy = ow }
        }
        for (j in 0 until h) {
            var o = start + dy * j
            val a = j * rowY
            val b = (j shr 1) * rowUv
            for (i in 0 until w) {
                val l = (y[a + i].toInt() and 255) shl 10
                val c = b + (i shr 1) * stepUv
                val cu = (u[c].toInt() and 255) - 128
                val cv = (v[c].toInt() and 255) - 128
                val r = (l + 1436 * cv) shr 10
                val g = (l - 352 * cu - 731 * cv) shr 10
                val bl = (l + 1815 * cu) shr 10
                out[o] = -0x1000000 or (clip(r) shl 16) or (clip(g) shl 8) or clip(bl)
                o += dx
            }
        }
    }

    private fun clip(v: Int) = if (v < 0) 0 else if (v > 255) 255 else v
}
