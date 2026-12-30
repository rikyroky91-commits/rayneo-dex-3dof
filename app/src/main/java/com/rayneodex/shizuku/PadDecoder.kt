package com.rayneodex.shizuku

import kotlin.math.abs

/** Pulsanti di un joypad coi nomi di Android: A è quello che nei giochi conferma, ovunque sia stampato. */
enum class PadKey { A, B, X, Y, L1, R1, L2, R2, SELECT, START, MODE, L3, R3, UP, DOWN, LEFT, RIGHT }

/** Un joypad vero, dall'uscita di `getevent -pi`: percorso e corsa di ogni asse (codice Linux → minimo e massimo). */
class PadDevice(val path: String, val name: String, val axes: Map<Int, IntRange>) {
    companion object {
        fun parse(getevent: String): List<PadDevice> = getevent.split("add device ").drop(1).mapNotNull { block ->
            fun hex(name: String) = Regex("""^\s+$name:?\s+([0-9a-f]{4})\s*$""", RegexOption.MULTILINE).find(block)?.groupValues?.get(1)?.toInt(16) ?: 0
            fun text(name: String) = Regex("""^\s+$name:\s+"(.*)"\s*$""", RegexOption.MULTILINE).find(block)?.groupValues?.get(1) ?: ""
            val path = block.lineSequence().first().substringAfter(": ", "").trim()
            val bus = hex("bus")
            // mai il joypad finto del telefono: lo si sta già tenendo in mano
            if (path.isEmpty() || (bus != PcDevice.USB && bus != PcDevice.BLUETOOTH) || text("location").startsWith(PcDevice.PORT)) return@mapNotNull null
            val keys = block.substringAfter("KEY (0001):", "").substringBefore("(00").split(Regex("""\s+""")).toHashSet()
            if ("0130" !in keys && "0131" !in keys) return@mapNotNull null
            val axes = Regex("""([0-9a-f]{4})\s+: value -?\d+, min (-?\d+), max (-?\d+)""").findAll(block.substringAfter("ABS (0003):", ""))
                .associate { m -> m.groupValues[1].toInt(16) to m.groupValues[2].toInt()..m.groupValues[3].toInt() }
            PadDevice(path, text("name"), axes)
        }

        /** Il file dei tasti che Android usa per [path], dall'uscita di `dumpsys input`. */
        fun layout(dumpsys: String, path: String): String? =
            dumpsys.substringAfter("Path: $path\n", "").substringBefore("Path: ").let { Regex("""KeyLayoutFile: (/\S+)""").find(it)?.groupValues?.get(1) }
    }
}

/**
 * Dai codici Linux ai pulsanti, con lo stesso file (.kl) che usa Android: ogni marca numera i tasti a modo suo, e così «A» è lo stesso «A» dei giochi.
 * I grilletti possono essere tasti, assi o tutti e due; la croce anche. Solo conti.
 */
class PadDecoder(layout: String, private val axes: Map<Int, IntRange>) {
    private val keys = HashMap<Int, PadKey>()
    private val names = HashMap<Int, String>()
    /** Chi tiene giù ogni pulsante: il tasto (1) o l'asse (2). */
    private val held = IntArray(PadKey.entries.size)
    /** Sinistra x e y, destra x e y. */
    val sticks = FloatArray(4)
    val idle get() = held.all { it == 0 }

    init {
        for (l in layout.lineSequence()) {
            val w = l.trim().split(Regex("""\s+"""))
            if (w.size < 3) continue
            val code = (if (w[1].startsWith("0x")) w[1].drop(2).toIntOrNull(16) else w[1].toIntOrNull()) ?: continue
            if (w[0] == "key") KEYS[w[2]]?.let { keys[code] = it } else if (w[0] == "axis") names[code] = w[2]
        }
        // senza un file suo vale quello generico: con quattro assi oltre alla levetta sinistra, Z e RZ sono i grilletti
        val real = names.filterKeys { it in axes }
        if (real.containsValue("RX") && real.containsValue("RY")) for ((c, n) in real) when (n) {
            "RX" -> names[c] = "Z"; "RY" -> names[c] = "RZ"; "Z" -> names[c] = "LTRIGGER"; "RZ" -> names[c] = "RTRIGGER"
        }
    }

    fun key(code: Int, down: Boolean, out: (PadKey, Boolean) -> Unit) { keys[code]?.let { set(it, 1, down, out) } }

    /** Vero = si è mossa una levetta. */
    fun axis(code: Int, value: Int, out: (PadKey, Boolean) -> Unit): Boolean {
        val r = axes[code] ?: return false
        val span = (r.last - r.first).coerceAtLeast(1)
        val part = (value - r.first).toFloat() / span
        val v = part * 2 - 1
        when (names[code]) {
            "X" -> sticks[0] = calm(v)
            "Y" -> sticks[1] = calm(v)
            "Z" -> sticks[2] = calm(v)
            "RZ" -> sticks[3] = calm(v)
            "LTRIGGER", "BRAKE" -> { trigger(PadKey.L2, part, out); return false }
            "RTRIGGER", "GAS" -> { trigger(PadKey.R2, part, out); return false }
            "HAT_X" -> { set(PadKey.LEFT, 2, v < -0.5f, out); set(PadKey.RIGHT, 2, v > 0.5f, out); return false }
            "HAT_Y" -> { set(PadKey.UP, 2, v < -0.5f, out); set(PadKey.DOWN, 2, v > 0.5f, out); return false }
            else -> return false
        }
        return true
    }

    private fun trigger(k: PadKey, part: Float, out: (PadKey, Boolean) -> Unit) = set(k, 2, part > if (held[k.ordinal] and 2 != 0) 0.35f else 0.6f, out)

    private fun set(k: PadKey, who: Int, down: Boolean, out: (PadKey, Boolean) -> Unit) {
        val was = held[k.ordinal]
        val now = if (down) was or who else was and who.inv()
        held[k.ordinal] = now
        if ((was == 0) != (now == 0)) out(k, now != 0)
    }

    /** Le levette non tornano mai proprio al centro. */
    private fun calm(v: Float) = if (abs(v) < DEAD) 0f else (v - DEAD * (if (v > 0) 1 else -1)) / (1 - DEAD)

    private companion object {
        const val DEAD = 0.16f
        val KEYS = mapOf(
            "BUTTON_A" to PadKey.A, "BUTTON_B" to PadKey.B, "BUTTON_X" to PadKey.X, "BUTTON_Y" to PadKey.Y,
            "BUTTON_L1" to PadKey.L1, "BUTTON_R1" to PadKey.R1, "BUTTON_L2" to PadKey.L2, "BUTTON_R2" to PadKey.R2,
            "BUTTON_SELECT" to PadKey.SELECT, "BACK" to PadKey.SELECT, "BUTTON_START" to PadKey.START, "BUTTON_MODE" to PadKey.MODE, "HOME" to PadKey.MODE,
            "BUTTON_THUMBL" to PadKey.L3, "BUTTON_THUMBR" to PadKey.R3,
            "DPAD_UP" to PadKey.UP, "DPAD_DOWN" to PadKey.DOWN, "DPAD_LEFT" to PadKey.LEFT, "DPAD_RIGHT" to PadKey.RIGHT,
        )
    }
}
