package com.rayneodex.desktop

import com.rayneodex.shizuku.HidPad
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Joypad sul telefono: dove stanno i comandi e cosa premono le dita. Con gli occhiali il telefono non si guarda, quindi le levette nascono
 * dove si appoggia il pollice e i pulsanti si prendono anche un po' fuori. Solo conti, niente Android.
 *
 * Misure col telefono di traverso: altezza = 1, larghezza = [w], y verso il basso.
 */
class TouchPad(val w: Float) {
    class Key(val name: String, val bit: Int, val x: Float, val y: Float, val r: Float)

    val faces = listOf(
        Key("A", HidPad.A, w - 0.36f, 0.70f, 0.095f), Key("B", HidPad.B, w - 0.18f, 0.52f, 0.095f),
        Key("X", HidPad.X, w - 0.54f, 0.52f, 0.095f), Key("Y", HidPad.Y, w - 0.36f, 0.34f, 0.095f),
    )
    val small = listOf(
        Key("‹", HidPad.BACK, w / 2 - 0.22f, 0.10f, 0.055f), Key("◎", HidPad.GUIDE, w / 2, 0.10f, 0.055f), Key("›", HidPad.START, w / 2 + 0.22f, 0.10f, 0.055f),
    )
    /** Sinistra, alto, destra, basso. */
    val lt = floatArrayOf(0f, 0f, 0.40f, 0.20f)
    val lb = floatArrayOf(0.42f, 0f, 0.74f, 0.20f)
    val rb = floatArrayOf(w - 0.74f, 0f, w - 0.42f, 0.20f)
    val rt = floatArrayOf(w - 0.40f, 0f, w, 0.20f)
    /** Croce. */
    val hatX = 0.72f
    val hatY = 0.80f
    /** Dove si disegnano le levette a riposo. */
    val restLeft = floatArrayOf(0.34f, 0.52f)
    val restRight = floatArrayOf(w - 0.76f, 0.80f)

    private enum class Kind { LEFT, RIGHT, FACE, HAT, KEY, LT, RT, NONE }
    private class Finger(val kind: Kind, var ox: Float, var oy: Float) { var x = ox; var y = oy; var bits = 0; var click = false }
    private val fingers = HashMap<Int, Finger>()
    private val freedAt = LongArray(2) { -1_000_000_000L }

    /** Levetta sinistra, destra (-1..1, giù positivo) e grilletti (0..1). */
    val sticks = FloatArray(6)
    var buttons = 0
        private set
    var crossX = 0
        private set
    var crossY = 0
        private set
    val busy get() = fingers.isNotEmpty()

    /** Origine e dito di una levetta tenuta, o null: per disegnarla. */
    fun stick(right: Boolean): FloatArray? = fingers.values.firstOrNull { it.kind == if (right) Kind.RIGHT else Kind.LEFT }?.let { floatArrayOf(it.ox, it.oy, it.x, it.y) }

    fun down(id: Int, x: Float, y: Float, ms: Long) {
        fun inside(b: FloatArray) = x >= b[0] - 0.01f && x <= b[2] + 0.01f && y <= b[3]
        val key = small.firstOrNull { hypot(x - it.x, y - it.y) < it.r * 1.4f }
        val f = when {
            key != null -> Finger(Kind.KEY, x, y).also { it.bits = 1 shl key.bit }
            inside(lt) -> Finger(Kind.LT, x, y)
            inside(rt) -> Finger(Kind.RT, x, y)
            inside(lb) -> Finger(Kind.KEY, x, y).also { it.bits = 1 shl HidPad.LB }
            inside(rb) -> Finger(Kind.KEY, x, y).also { it.bits = 1 shl HidPad.RB }
            faces.any { hypot(x - it.x, y - it.y) < it.r * 1.45f } -> Finger(Kind.FACE, x, y)
            hypot(x - hatX, y - hatY) < HAT -> Finger(Kind.HAT, x, y)
            y < 0.22f || abs(x - w / 2) < 0.12f -> Finger(Kind.NONE, x, y)
            else -> {
                val right = x > w / 2
                val kind = if (right) Kind.RIGHT else Kind.LEFT
                if (fingers.values.any { it.kind == kind }) Finger(Kind.NONE, x, y)
                // due tocchi di fila: la levetta premuta, finché il dito resta giù
                else Finger(kind, x, y).also { it.click = ms - freedAt[if (right) 1 else 0] < 250 }
            }
        }
        fingers[id] = f
        move(id, x, y)
    }

    fun move(id: Int, x: Float, y: Float) {
        val f = fingers[id] ?: return
        f.x = x; f.y = y
        when (f.kind) {
            Kind.LEFT, Kind.RIGHT -> {
                // oltre il bordo l'origine segue il dito: tornando indietro la levetta risponde subito
                val d = hypot(x - f.ox, y - f.oy)
                if (d > STICK) { f.ox = x - (x - f.ox) / d * STICK; f.oy = y - (y - f.oy) / d * STICK }
            }
            Kind.FACE -> {
                // tra due pulsanti si premono tutti e due, e il pollice può rotolare da uno all'altro
                val near = faces.minOf { hypot(x - it.x, y - it.y) }
                f.bits = 0
                for (k in faces) { val d = hypot(x - k.x, y - k.y); if (d < k.r * 1.6f && d < near + 0.035f) f.bits = f.bits or (1 shl k.bit) }
            }
            else -> {}
        }
        sum()
    }

    fun up(id: Int, ms: Long) {
        val f = fingers.remove(id) ?: return
        // conta solo un tocco vero, non la fine di una corsa
        if (f.kind == Kind.LEFT || f.kind == Kind.RIGHT) freedAt[if (f.kind == Kind.RIGHT) 1 else 0] = if (!f.click && hypot(f.x - f.ox, f.y - f.oy) < STICK * 0.35f) ms else -1_000_000_000L
        sum()
    }

    fun clear() {
        fingers.clear()
        sum()
    }

    private fun sum() {
        sticks.fill(0f)
        buttons = 0; crossX = 0; crossY = 0
        for (f in fingers.values) when (f.kind) {
            Kind.LEFT, Kind.RIGHT -> {
                val at = if (f.kind == Kind.RIGHT) 2 else 0
                sticks[at] = ((f.x - f.ox) / STICK).coerceIn(-1f, 1f)
                sticks[at + 1] = ((f.y - f.oy) / STICK).coerceIn(-1f, 1f)
                if (f.click) buttons = buttons or (1 shl if (f.kind == Kind.RIGHT) HidPad.R3 else HidPad.L3)
            }
            Kind.LT -> sticks[4] = 1f
            Kind.RT -> sticks[5] = 1f
            Kind.HAT -> {
                val dx = f.x - hatX
                val dy = f.y - hatY
                // otto direzioni; al centro niente
                if (hypot(dx, dy) > 0.03f) {
                    if (abs(dx) > abs(dy) * 0.45f) crossX = if (dx > 0) 1 else -1
                    if (abs(dy) > abs(dx) * 0.45f) crossY = if (dy > 0) 1 else -1
                }
            }
            Kind.KEY, Kind.FACE -> buttons = buttons or f.bits
            Kind.NONE -> {}
        }
    }

    /**
     * Girare il telefono muove la visuale: [yaw] e [pitch] in gradi al secondo (destra e su positivi) diventano levetta destra, sommata al
     * dito. I giochi ignorano le levette appena inclinate: si parte da subito oltre quella soglia, se no i movimenti piccoli andrebbero persi.
     */
    fun aimed(yaw: Float, pitch: Float, speed: Float, out: FloatArray) {
        sticks.copyInto(out)
        val v = hypot(yaw, pitch)
        if (v < STILL) return
        val k = (IGNORED + (v - STILL) * speed / FULL).coerceAtMost(1f) / v
        out[2] = (out[2] + yaw * k).coerceIn(-1f, 1f)
        out[3] = (out[3] - pitch * k).coerceIn(-1f, 1f)
    }

    companion object {
        /** Corsa delle levette: circa 1 cm. */
        const val STICK = 0.15f
        const val HAT = 0.19f
        private const val STILL = 1.5f
        private const val IGNORED = 0.14f
        /** Gradi al secondo che valgono la levetta tutta girata. */
        private const val FULL = 140f
    }
}
