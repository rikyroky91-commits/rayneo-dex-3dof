package com.rayneodex.usb

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

/**
 * Sensore degli XREAL Air, Air 2 e Air 2 Pro. Protocollo da ar-drivers-rs di Alex Badics (MIT), a sua volta da nrealAirLinuxDriver.
 * Comandi: AA, CRC-32 dal campo lunghezza in poi, lunghezza (dati + 3), codice, dati; sempre 64 byte.
 * Campioni: 01 02, temperatura, ora in ns (8 byte), poi giroscopio e accelerometro, ognuno con moltiplicatore, divisore e tre interi
 * a 24 bit. In uscita gli stessi assi e unità dei RayNeo: X destra, Y alto, Z dietro; m/s² e gradi/s.
 * **Mai provato su occhiali veri**: solo con pacchetti costruiti nei test.
 */
object XrealImu {
    const val SIZE = 64
    const val STREAM: Byte = 0x19
    const val CONFIG_LENGTH: Byte = 0x14
    const val CONFIG_PART: Byte = 0x15
    private const val HEAD = 0xAA.toByte()
    private const val HEADER = 8
    /** La taratura vera è di qualche decina di KB. */
    const val CONFIG_MAX = 256 * 1024

    class Sample {
        val acc = FloatArray(3)
        val gyro = FloatArray(3)
        /** Ora degli occhiali in microsecondi: solo i 32 bit bassi, come li vuole DeviceClock. */
        var micros = 0L
    }

    fun command(id: Byte, vararg data: Byte): ByteArray {
        val out = ByteArray(SIZE)
        val b = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        out[0] = HEAD
        b.putShort(5, (data.size + 3).toShort())
        out[7] = id
        data.copyInto(out, HEADER)
        b.putInt(1, CRC32().apply { update(out, 5, data.size + 3) }.value.toInt())
        return out
    }

    /** Dati della risposta al comando [id], o null se il pacchetto è altro. */
    fun reply(p: ByteArray, size: Int, id: Byte): ByteArray? {
        if (size < HEADER || p[0] != HEAD || p[7] != id) return null
        val n = (ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN).getShort(5).toInt() and 0xFFFF) - 3
        return if (n < 0 || HEADER + n > size) null else p.copyOfRange(HEADER, HEADER + n)
    }

    /** [bias] = errore di fabbrica del giroscopio in gradi/s, già negli assi in uscita e da sommare. */
    fun parse(p: ByteBuffer, bias: FloatArray, out: Sample): Boolean {
        if (p.limit() < 42 || p.get(0) != 1.toByte() || p.get(1) != 2.toByte()) return false
        val gd = p.getInt(14)
        val ad = p.getInt(29)
        if (gd == 0 || ad == 0) return false
        val g = (p.getShort(12).toInt() and 0xFFFF).toFloat() / gd
        val a = (p.getShort(27).toInt() and 0xFFFF).toFloat() / ad * 9.81f
        out.gyro[0] = -int24(p, 18) * g + bias[0]
        out.gyro[1] = int24(p, 24) * g + bias[1]
        out.gyro[2] = int24(p, 21) * g + bias[2]
        out.acc[0] = -int24(p, 33) * a
        out.acc[1] = int24(p, 39) * a
        out.acc[2] = int24(p, 36) * a
        out.micros = (p.getLong(4) / 1000) and 0xFFFFFFFFL
        return true
    }

    private fun int24(p: ByteBuffer, at: Int): Int =
        (p.get(at).toInt() and 0xFF) or ((p.get(at + 1).toInt() and 0xFF) shl 8) or (p.get(at + 2).toInt() shl 16)

    /**
     * Errore di fabbrica del giroscopio dalla taratura (JSON, in rad/s) agli assi di [parse]. Zero se non si legge: tanto
     * l'app lo misura da sé, ci mette solo di più. Si cerca nel testo perché la taratura può avere altro in coda.
     */
    fun bias(config: String): FloatArray {
        val m = Regex("\"gyro_bias\"\\s*:\\s*\\[([^\\]]*)]").find(config, config.indexOf("\"device_1\"").coerceAtLeast(0))
        val v = m?.groupValues?.get(1)?.split(',')?.mapNotNull { it.trim().toDoubleOrNull() }
        if (v == null || v.size != 3 || v.any { !(Math.abs(it) < 0.5) }) return FloatArray(3)
        val d = v.map { Math.toDegrees(it).toFloat() }
        return floatArrayOf(-d[0], d[1], d[2])
    }

    /**
     * Ferma i dati, legge la taratura e li fa ripartire. [write] manda un comando, [read] riempie il buffer e ritorna i byte letti.
     * Ritorna l'errore del giroscopio, zero se la taratura non arriva.
     */
    fun begin(write: (ByteArray) -> Boolean, read: (ByteArray) -> Int): FloatArray {
        val p = ByteArray(SIZE)
        fun ask(id: Byte, vararg data: Byte): ByteArray? {
            if (!write(command(id, *data))) return null
            // prima della risposta possono esserci campioni già in viaggio
            repeat(64) {
                val n = read(p)
                if (n <= 0) return null
                reply(p, n, id)?.let { return it }
            }
            return null
        }
        var bias = FloatArray(3)
        ask(STREAM, 0)
        val head = ask(CONFIG_LENGTH)
        val length = if (head != null && head.size >= 4) ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN).getInt(0) else 0
        if (length in 1..CONFIG_MAX) {
            val text = java.io.ByteArrayOutputStream(length)
            while (text.size() < length) {
                val part = ask(CONFIG_PART) ?: break
                if (part.isEmpty()) break
                text.write(part)
            }
            bias = bias(text.toString("UTF-8"))
        }
        write(command(STREAM, 1))
        return bias
    }
}
