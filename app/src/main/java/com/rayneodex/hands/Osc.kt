package com.rayneodex.hands

import java.nio.ByteBuffer

/** Messaggi OSC (Open Sound Control), il formato con cui le app per orologio mandano i sensori in rete. Solo la parte che serve: indirizzo e numeri. */
object Osc {
    /** Chiama [out] per ogni messaggio del pacchetto. Quello che non si capisce si salta: arriva dalla rete, può essere qualsiasi cosa. */
    fun read(b: ByteArray, size: Int, out: (String, FloatArray) -> Unit) {
        try { part(ByteBuffer.wrap(b, 0, size.coerceIn(0, b.size)).slice(), 0, out) } catch (_: RuntimeException) {}
    }

    private fun part(b: ByteBuffer, depth: Int, out: (String, FloatArray) -> Unit) {
        val name = text(b)
        if (name == "#bundle") {
            if (depth > 3) return
            b.position(b.position() + 8) // l'ora di chi manda: non si usa
            while (b.remaining() >= 4) {
                val n = b.getInt()
                if (n <= 0 || n > b.remaining()) return
                val one = b.slice()
                one.limit(n)
                part(one.slice(), depth + 1, out)
                b.position(b.position() + n)
            }
            return
        }
        if (!name.startsWith("/")) return
        val types = text(b)
        if (!types.startsWith(",")) return
        val v = ArrayList<Float>()
        for (c in types.drop(1)) when (c) {
            'f' -> v += b.getFloat()
            'i' -> v += b.getInt().toFloat()
            'd' -> v += b.getDouble().toFloat()
            'h' -> v += b.getLong().toFloat()
            's' -> text(b)
            'T', 'F', 'N', 'I' -> {}
            else -> return
        }
        out(name, v.toFloatArray())
    }

    /** Testo chiuso da uno zero e allungato fino a un multiplo di 4. */
    private fun text(b: ByteBuffer): String {
        val from = b.position()
        while (b.get() != 0.toByte()) Unit
        val n = b.position() - from - 1
        val s = String(ByteArray(n) { b.get(from + it) }, Charsets.US_ASCII)
        b.position(minOf(from + (n / 4 + 1) * 4, b.limit()))
        return s
    }
}

/** Rimette insieme le misure dello stesso istante, che arrivano ognuna col suo messaggio. */
class WatchRows {
    private val row = FloatArray(SIZE) { Float.NaN }
    private var at = 0L
    /** Dove sta la corona, non di quanto si è mossa ([CrownZoom]). */
    private var crown = Float.NaN

    /** Ritorna la riga finita (ora d'arrivo in ms e valori) quando comincia quella dopo. Il battito e tutto il resto si buttano. */
    fun add(name: String, v: FloatArray, ms: Long): Pair<Long, FloatArray>? {
        if (v.isEmpty() || v.any { !it.isFinite() }) return null
        val p = name.split('/')
        if (p.size < 3 || p[1] != "watch") return null
        if (p[2] == "crown") { crown = v[0]; return null }
        val base = when (p[2]) { "motion" -> 0; "accel" -> 3; "gravity" -> 6; "rotation" -> 9; else -> return null }
        val first = when (p.getOrNull(3)) { null, "", "x", "pitch" -> 0; "y", "roll" -> 1; "z", "yaw" -> 2; else -> if (v.size >= 3) 0 else return null }
        var done: Pair<Long, FloatArray>? = null
        if (!row[base + first].isNaN()) {
            row[CROWN] = crown
            done = at to row.copyOf()
            row.fill(Float.NaN)
        }
        if (row.all { it.isNaN() }) at = ms
        for (i in 0 until minOf(v.size, 3 - first)) row[base + first + i] = v[i]
        return done
    }

    companion object {
        const val CROWN = 12
        const val SIZE = 13
        const val HEADER = "ms,pitch,roll,yaw,ax,ay,az,gx,gy,gz,rx,ry,rz,corona"
    }
}
