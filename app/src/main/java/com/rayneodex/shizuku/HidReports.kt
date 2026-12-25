package com.rayneodex.shizuku

import kotlin.math.roundToInt

private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

/** Tastiera: tutti i tasti insieme (una mappa di bit) più i tasti multimediali. Si parla in codici Linux (KEY_*). */
class HidKeyboard {
    private val keys = ByteArray(2 + MAP)
    private val media = LinkedHashSet<Int>()

    init {
        keys[0] = 1
    }

    /** Il rapporto da mandare, o null se quel tasto non esiste in HID. */
    fun key(code: Int, down: Boolean): ByteArray? {
        val u = USAGE[code]
        if (u != null) {
            val at = if (u >= 0xE0) 1 else 2 + u / 8
            val bit = 1 shl (if (u >= 0xE0) u - 0xE0 else u % 8)
            val old = keys[at].toInt()
            keys[at] = (if (down) old or bit else old and bit.inv()).toByte()
            return keys.copyOf()
        }
        val c = MEDIA[code] ?: return null
        if (down) media += c else media -= c
        val now = media.lastOrNull() ?: 0
        return bytes(2, now and 0xff, now shr 8)
    }

    fun knows(code: Int) = code in USAGE || code in MEDIA

    companion object {
        /** Usi 0x00..0xDF, un bit ciascuno. */
        private const val MAP = 28

        val DESCRIPTOR = bytes(
            0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, 0x01, // tastiera, rapporto 1
            0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02, // modificatori
            0x19, 0x00, 0x29, 0xDF, 0x96, 0xE0, 0x00, 0x81, 0x02, // tutti gli altri
            0x05, 0x08, 0x19, 0x01, 0x29, 0x05, 0x95, 0x05, 0x91, 0x02, 0x95, 0x01, 0x75, 0x03, 0x91, 0x01, // spie
            0xC0,
            0x05, 0x0C, 0x09, 0x01, 0xA1, 0x01, 0x85, 0x02, // tasti multimediali, rapporto 2
            0x19, 0x00, 0x2A, 0xFF, 0x03, 0x15, 0x00, 0x26, 0xFF, 0x03, 0x75, 0x10, 0x95, 0x01, 0x81, 0x00,
            0xC0,
        )

        /** Codice Linux → uso HID (pagina 7). */
        val USAGE: Map<Int, Int> = HashMap<Int, Int>().apply {
            fun run(usage: Int, vararg codes: Int) = codes.forEachIndexed { i, c -> put(c, usage + i) }
            run(0x04, 30, 48, 46, 32, 18, 33, 34, 35, 23, 36, 37, 38, 50, 49, 24, 25, 16, 19, 31, 20, 22, 47, 17, 45, 21, 44) // A..Z
            run(0x1E, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11) // 1..0
            run(0x28, 28, 1, 14, 15, 57, 12, 13, 26, 27, 43) // Invio Esc Canc Tab Spazio - = [ ] \
            run(0x33, 39, 40, 41, 51, 52, 53, 58) // ; ' ` , . / BlocMaiusc
            run(0x3A, 59, 60, 61, 62, 63, 64, 65, 66, 67, 68, 87, 88) // F1..F12
            run(0x46, 99, 70, 119, 110, 102, 104, 111, 107, 109, 106, 105, 108, 103) // Stamp BlocScorr Pausa Ins Home PgSu Canc Fine PgGiù → ← ↓ ↑
            run(0x53, 69, 98, 55, 74, 78, 96, 79, 80, 81, 75, 76, 77, 71, 72, 73, 82, 83) // tastierino
            run(0x64, 86, 127) // tasto in più europeo (< >), menu contestuale
            run(0x67, 117) // = del tastierino
            run(0x68, 183, 184, 185, 186, 187, 188, 189, 190, 191, 192, 193, 194) // F13..F24
            run(0x7F, 113, 115, 114) // muto, volume su e giù
            run(0x87, 89, 93, 124, 92, 94) // tasti giapponesi
            run(0x90, 122, 123) // coreani
            run(0xE0, 29, 42, 56, 125, 97, 54, 100, 126) // Ctrl Maiusc Alt Win, sinistra e destra
        }

        /** Codice Linux → tasto multimediale (pagina 12). */
        val MEDIA: Map<Int, Int> = mapOf(
            163 to 0xB5, 165 to 0xB6, 166 to 0xB7, 164 to 0xCD, // avanti, indietro, ferma, pausa
            207 to 0xB0, 201 to 0xB1, 208 to 0xB3, 168 to 0xB4,
            224 to 0x70, 225 to 0x6F, // luminosità
            217 to 0x221, 172 to 0x223, 158 to 0x224, 159 to 0x225, 173 to 0x227, 156 to 0x22A, // cerca, home, indietro, avanti, ricarica, preferiti
            140 to 0x192, 150 to 0x196, 155 to 0x18A, 226 to 0x183,
        )
    }
}

/** Mouse: movimento relativo a 16 bit, rotella nei due versi, cinque pulsanti. */
object HidMouse {
    val DESCRIPTOR = bytes(
        0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x09, 0x01, 0xA1, 0x00,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x05, 0x15, 0x00, 0x25, 0x01, 0x95, 0x05, 0x75, 0x01, 0x81, 0x02, // pulsanti
        0x95, 0x01, 0x75, 0x03, 0x81, 0x01,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x16, 0x01, 0x80, 0x26, 0xFF, 0x7F, 0x75, 0x10, 0x95, 0x02, 0x81, 0x06, // X, Y
        0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x01, 0x81, 0x06, // rotella
        0x05, 0x0C, 0x0A, 0x38, 0x02, 0x95, 0x01, 0x81, 0x06, // rotella orizzontale
        0xC0, 0xC0,
    )

    fun report(buttons: Int, dx: Int, dy: Int, wheel: Int, hWheel: Int): ByteArray {
        val x = dx.coerceIn(-32767, 32767)
        val y = dy.coerceIn(-32767, 32767)
        return bytes(buttons and 0x1f, x and 0xff, x shr 8, y and 0xff, y shr 8, wheel.coerceIn(-127, 127), hWheel.coerceIn(-127, 127))
    }

    /** Movimenti con la virgola in passi interi: il resto si tiene per la volta dopo, così quelli lenti non si perdono. */
    class Steps {
        private var rx = 0f
        private var ry = 0f
        var x = 0
            private set
        var y = 0
            private set

        fun add(dx: Float, dy: Float) {
            rx += dx
            ry += dy
            x = rx.roundToInt()
            y = ry.roundToInt()
            rx -= x
            ry -= y
        }
    }
}

/** Joypad con la disposizione di quello di Xbox: due levette, due grilletti, croce, undici pulsanti. */
object HidPad {
    const val A = 0
    const val B = 1
    const val X = 2
    const val Y = 3
    const val LB = 4
    const val RB = 5
    const val BACK = 6
    const val START = 7
    const val GUIDE = 8
    const val L3 = 9
    const val R3 = 10

    /** Marca e modello che Android e i giochi conoscono già, con questa disposizione. */
    val ID = HidId(0x03, 0x045E, 0x028E, "${PcDevice.OURS} Gamepad")

    val DESCRIPTOR = bytes(
        0x05, 0x01, 0x09, 0x05, 0xA1, 0x01,
        0x09, 0x30, 0x09, 0x31, 0x09, 0x33, 0x09, 0x34, // X, Y, Rx, Ry
        0x15, 0x00, 0x27, 0xFF, 0xFF, 0x00, 0x00, 0x75, 0x10, 0x95, 0x04, 0x81, 0x02,
        0x09, 0x32, 0x09, 0x35, // Z, Rz: grilletti
        0x15, 0x00, 0x26, 0xFF, 0x00, 0x75, 0x08, 0x95, 0x02, 0x81, 0x02,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x10, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x10, 0x81, 0x02, // 16 pulsanti
        0x05, 0x01, 0x09, 0x39, 0x15, 0x01, 0x25, 0x08, 0x75, 0x04, 0x95, 0x01, 0x81, 0x42, // croce
        0x75, 0x04, 0x95, 0x01, 0x81, 0x01,
        0xC0,
    )

    /**
     * Il kernel dà ai 16 pulsanti di un joypad HID i codici BTN_A, B, C, X, Y, Z, TL, TR, TL2, TR2, SELECT, START, MODE,
     * THUMBL, THUMBR: qui il posto di ognuno dei nostri.
     */
    private val SLOT = intArrayOf(0, 1, 3, 4, 6, 7, 10, 11, 12, 13, 14)

    /** Croce: 0 = ferma, poi da 1 (su) in senso orario. */
    fun hat(x: Int, y: Int) = when {
        y < 0 -> if (x < 0) 8 else if (x > 0) 2 else 1
        y > 0 -> if (x < 0) 6 else if (x > 0) 4 else 5
        else -> if (x < 0) 7 else if (x > 0) 3 else 0
    }

    /** Levette tra -1 e 1 (giù positivo), grilletti tra 0 e 1, [buttons] = un bit per pulsante. */
    fun report(lx: Float, ly: Float, rx: Float, ry: Float, lt: Float, rt: Float, buttons: Int, hatX: Int, hatY: Int): ByteArray {
        fun stick(v: Float) = ((v.coerceIn(-1f, 1f) + 1f) * 32767.5f).roundToInt().coerceIn(0, 65535)
        fun trigger(v: Float) = (v.coerceIn(0f, 1f) * 255f).roundToInt()
        var bits = 0
        for (i in SLOT.indices) if (buttons shr i and 1 == 1) bits = bits or (1 shl SLOT[i])
        val s = intArrayOf(stick(lx), stick(ly), stick(rx), stick(ry))
        return bytes(
            s[0] and 0xff, s[0] shr 8, s[1] and 0xff, s[1] shr 8, s[2] and 0xff, s[2] shr 8, s[3] and 0xff, s[3] shr 8,
            trigger(lt), trigger(rt), bits and 0xff, bits shr 8, hat(hatX, hatY),
        )
    }
}
