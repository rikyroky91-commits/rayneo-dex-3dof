package com.rayneodex.vr

import java.nio.ByteBuffer

/** Il file della stanza scritto da tools/stanza: forme, materiali, ingombri. */
class RoomMesh private constructor(
    /** Otto numeri per materiale: colore e tipo; ruvidità, riflesso, trama, ripetizione. */
    val materials: FloatArray,
    /** Primo indice e quanti: 0 = la stanza, poi un oggetto per volta. */
    val groups: List<IntArray>,
    /** Raggio e mezza altezza di ogni oggetto, metri. */
    val shapes: List<FloatArray>,
    /** Scatole contro cui si rimbalza: minimo e massimo. */
    val solids: List<FloatArray>,
    val vertices: Int,
    val indices: Int,
    /** Da qui i vertici ([STRIDE] byte l'uno), poi gli indici a 32 bit. */
    val data: Int,
) {
    companion object {
        const val STRIDE = 20
        private const val MAGIC = 0x315A5453

        /** [b] in ordine little endian. */
        fun read(b: ByteBuffer): RoomMesh {
            b.position(0)
            require(b.int == MAGIC) { "file della stanza non valido" }
            val m = b.int; val g = b.int; val v = b.int; val i = b.int; val s = b.int
            val mats = FloatArray(m * 8) { b.float }
            val groups = ArrayList<IntArray>()
            val shapes = ArrayList<FloatArray>()
            repeat(g) { k ->
                groups += intArrayOf(b.int, b.int)
                val shape = floatArrayOf(b.float, b.float)
                if (k > 0) shapes += shape
            }
            val solids = List(s) { FloatArray(6) { b.float } }
            require(b.remaining() == v * STRIDE + i * 4) { "file della stanza incompleto" }
            return RoomMesh(mats, groups, shapes, solids, v, i, b.position())
        }
    }
}
