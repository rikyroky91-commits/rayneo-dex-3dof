package com.rayneodex.hands

/** Tastiera dentro gli occhiali: disposizione e tasto sotto a un punto. Solo conti, niente Android. */
object HoloKeys {
    const val W = 1200f
    const val H = 440f
    private const val SIDE = 22f
    private const val TOP = 18f
    private const val GAP = 9f

    enum class Kind { TEXT, SHIFT, LAYER, DELETE, ENTER, LEFT, RIGHT, TAB, HIDE }

    /** [to] = strato aperto da un tasto [Kind.LAYER]. */
    class Key(val label: String, val kind: Kind = Kind.TEXT, val units: Float = 1f, val to: Int = 0) {
        /** Tenuto premuto si ripete. */
        val repeats get() = kind == Kind.DELETE || kind == Kind.LEFT || kind == Kind.RIGHT
    }

    class Box(val key: Key, val l: Float, val t: Float, val r: Float, val b: Float)

    const val LETTERS = 0
    const val NUMBERS = 1
    const val ACCENTS = 2

    fun layout(layer: Int, shift: Boolean): List<Box> {
        fun row(s: String) = s.map { Key(if (shift && layer != NUMBERS) it.uppercase() else it.toString()) }
        val delete = Key("⌫", Kind.DELETE, 1.4f)
        val enter = Key("↵", Kind.ENTER, 1.6f)
        val up = Key("⇧", Kind.SHIFT, 1.4f)
        val rows = when (layer) {
            NUMBERS -> listOf(row("1234567890") + delete, row("-/:;()€&@") + Key("\"") + enter, row("+=*%#_!?,."))
            ACCENTS -> listOf(row("àèéìòù") + delete, row("áíóúñç") + enter, listOf(up) + row("âêîôûäöü"))
            else -> listOf(row("qwertyuiop") + delete, row("asdfghjkl'") + enter, listOf(up) + row("zxcvbnm,.?"))
        }
        val first = if (layer == LETTERS) Key("123", Kind.LAYER, 1.5f, NUMBERS) else Key("abc", Kind.LAYER, 1.5f, LETTERS)
        val second = if (layer == ACCENTS) Key("123", Kind.LAYER, 1.5f, NUMBERS) else Key("àè", Kind.LAYER, 1.5f, ACCENTS)
        val last = listOf(first, second, Key("⇥", Kind.TAB), Key(" ", units = 4.5f), Key("←", Kind.LEFT), Key("→", Kind.RIGHT), Key("✕", Kind.HIDE, 1.3f))
        val h = (H - 2 * TOP - 3 * GAP) / 4
        return (rows + listOf(last)).flatMapIndexed { i, keys ->
            val unit = (W - 2 * SIDE - (keys.size - 1) * GAP) / keys.sumOf { it.units.toDouble() }.toFloat()
            var x = SIDE
            keys.map { k ->
                val w = k.units * unit
                val y = TOP + i * (h + GAP)
                Box(k, x, y, x + w, y + h).also { x += w + GAP }
            }
        }
    }

    /** Tasto più vicino, entro mezzo spazio tra i tasti: negli spiragli non si perde il colpo. */
    fun at(keys: List<Box>, x: Float, y: Float): Int =
        keys.indexOfFirst { x >= it.l - GAP / 2 && x < it.r + GAP / 2 && y >= it.t - GAP / 2 && y < it.b + GAP / 2 }
}
