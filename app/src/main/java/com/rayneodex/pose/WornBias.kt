package com.rayneodex.pose

import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Errore costante del giroscopio con gli occhiali **addosso**. Gli occhiali si tarano da soli e ogni tanto l'errore cambia
 * di colpo di 2-3 °/s, anche a metà uso (2026-12-21: un minuto di deriva nel Cinema prima di accorgersene): lo schermo
 * scivola e si inclina. Tre controlli su blocchi da 1/8 di secondo:
 * - **testa quieta**: gravità costante e giroscopio regolare per 2 s, che segna comunque la stessa rotazione;
 * - **conferma della gravità**: se anche l'inclinazione stimata è tirata via dalla stessa parte, un movimento vero non può
 *   essere (la gravità lo seguirebbe), quindi bastano pause di 1,25 s e un po' meno quiete;
 * Un errore grande si corregge solo alla seconda prova, qualche secondo dopo la prima e senza smentite in mezzo ([sure]): girarsi
 * piano somiglia a un errore, e in 8 minuti dal vivo ne ha «corretti» 13, girando lo schermo e tornando indietro (2026-12-22).
 * - **ritocchi lenti**: sotto 0,7 °/s possono essere i piccoli movimenti della testa, e si impara piano ([LEARN] al
 *   secondo). Le oscillazioni si annullano nel tempo, l'errore no. Conta solo il secondo in mezzo a tre quieti, così le
 *   code dei movimenti non entrano (sulle registrazioni vere creavano deriva).
 */
class WornBias {
    /** [error] = quanto aggiungere al bias (rad/s); [seenSec] = da quanto si vedeva, 0 per i ritocchi lenti. */
    class Correction(val error: FloatArray, val seenSec: Float)

    private class Block(val start: Long) {
        var n = 0
        val w = DoubleArray(3)
        val w2 = DoubleArray(3)
        val a = DoubleArray(3)
        val tilt = DoubleArray(3)
        var tilts = 0
    }

    private class Window(val mean: FloatArray, val sdDeg: Double, val tiltDeg: Double, val up: DoubleArray)

    private val blocks = ArrayDeque<Block>()
    private var current: Block? = null
    private var count = 0
    private val steady = ArrayDeque<FloatArray>()
    private val pulled = ArrayDeque<FloatArray>()
    private val quiet = ArrayDeque<FloatArray>()
    /** Primo indizio di un errore grande, in attesa di conferma. */
    private var first: FloatArray? = null
    private var firstAt = 0L
    private var firstSeen = 0f
    /** Quanto è stato corretto in tutto con l'apprendimento lento, °/s (per la diagnostica). */
    @Volatile var learnedDeg = 0f
        private set

    fun reset() {
        clear()
        first = null
        learnedDeg = 0f
    }

    /** Il bias è cambiato da fuori: quello misurato finora non vale più. */
    fun forget() { clear(); first = null }

    private fun clear() {
        blocks.clear(); steady.clear(); pulled.clear(); quiet.clear()
        current = null
        count = 0
    }

    /**
     * Giroscopio già senza bias (rad/s), accelerometro, t in ns. [tilt] = dissenso della gravità nel filtro, se [tiltValid];
     * [kp] = guadagno con cui il filtro lo corregge.
     */
    fun add(
        wx: Float, wy: Float, wz: Float, ax: Float, ay: Float, az: Float, t: Long,
        tilt: FloatArray? = null, tiltValid: Boolean = false, kp: Float = 0f,
        expected: FloatArray? = null,
    ): Correction? {
        val b = current ?: Block(t).also { current = it }
        b.n++
        b.w[0] += wx.toDouble(); b.w[1] += wy.toDouble(); b.w[2] += wz.toDouble()
        b.w2[0] += wx.toDouble() * wx; b.w2[1] += wy.toDouble() * wy; b.w2[2] += wz.toDouble() * wz
        b.a[0] += ax.toDouble(); b.a[1] += ay.toDouble(); b.a[2] += az.toDouble()
        if (tilt != null && tiltValid) {
            b.tilts++
            for (i in 0..2) b.tilt[i] += tilt[i].toDouble()
        }
        if (t - b.start < BLOCK_NS) return null
        blocks.addLast(b)
        if (blocks.size > SECOND) blocks.removeFirst()
        current = null
        count++
        val big = if (count % 2 == 0) big(kp) else null
        if (big != null) {
            clear()
            // già visto: è tornato com'era prima dell'ultimo salto ([BiasCheck]), una prova basta
            if (expected != null && normDeg(expected) > MIN_ERROR_DEG && normDeg(FloatArray(3) { big.error[it] - expected[it] }) < 0.5) { first = null; return big }
            return sure(big, t)
        }
        return if (count % SECOND == 0) small() else null
    }

    /** Vero errore = si rivede uguale dopo un po'. Un movimento della testa no. */
    private fun sure(c: Correction, t: Long): Correction? {
        val f = first
        val e = c.error
        if (f == null || t - firstAt > 40_000_000_000L || normDeg(FloatArray(3) { e[it] - f[it] }) > 0.8) {
            first = e; firstAt = t; firstSeen = c.seenSec
            return null
        }
        if (t - firstAt < if (normDeg(f) < 1.5) 6_000_000_000L else 2_000_000_000L) return null
        first = null
        return Correction(FloatArray(3) { (e[it] + f[it]) / 2 }, (firstSeen + (t - firstAt) / 1e9f).coerceAtMost(15f))
    }

    private fun big(kp: Float): Correction? {
        val w = window(SECOND)
        // testa ferma e giroscopio quasi a zero: l'errore sospettato non c'è
        first?.let { if (w != null && w.sdDeg < 1.0 && w.tiltDeg < 0.5 && normDeg(w.mean) < 0.5 * normDeg(it)) first = null }
        if (w != null && w.sdDeg < 1.0 && w.tiltDeg < 0.5 && normDeg(w.mean) in MIN_ERROR_DEG..MAX_ERROR_DEG) {
            agreed(steady, w.mean, 5, 0.5)?.let { return Correction(it, 2f) }
        } else {
            steady.clear()
        }
        val s = window(SHORT)
        if (s != null && s.sdDeg < 2.0 && s.tiltDeg < 1.0 && normDeg(s.mean) in MIN_ERROR_DEG..MAX_ERROR_DEG && gravityAgrees(s, kp)) {
            agreed(pulled, s.mean, 3, 0.8)?.let { return Correction(it, 1.25f) }
        } else {
            pulled.clear()
        }
        return null
    }

    /** Il filtro sta riportando su l'inclinazione proprio contro la rotazione orizzontale che segna il giroscopio? */
    private fun gravityAgrees(w: Window, kp: Float): Boolean {
        val n = blocks.sumOf { it.tilts }
        if (blocks.size < SECOND || n < 200) return false
        val pull = FloatArray(3) { i -> (-kp * blocks.sumOf { it.tilt[i] } / n).toFloat() }
        val l = sqrt(w.up.sumOf { it * it })
        val along = (0..2).sumOf { w.mean[it] * w.up[it] / l }
        val flat = FloatArray(3) { (w.mean[it] - along * w.up[it] / l).toFloat() }
        val p = normDeg(pull)
        val f = normDeg(flat)
        if (p < 0.5 || f < 1e-3 || f > 3 * p + 0.5) return false
        val dot = Math.toDegrees(Math.toDegrees((0..2).sumOf { pull[it].toDouble() * flat[it] }))
        return dot > 0.8 * p * f
    }

    private fun small(): Correction? {
        val w = window(SECOND)
        if (w == null || w.sdDeg >= 1.0 || w.tiltDeg >= 0.5 || normDeg(w.mean) >= MIN_ERROR_DEG) {
            quiet.clear()
            return null
        }
        quiet.addLast(w.mean)
        if (quiet.size > 3) quiet.removeFirst()
        if (quiet.size < 3) return null
        val e = FloatArray(3) { quiet[1][it] * LEARN }
        // le finestre in attesa erano misurate col bias di prima
        for (q in quiet) for (i in 0..2) q[i] -= e[i]
        learnedDeg += normDeg(e).toFloat()
        return Correction(e, 0f)
    }

    /** Media delle ultime [need] finestre, se dicono tutte la stessa cosa. */
    private fun agreed(list: ArrayDeque<FloatArray>, mean: FloatArray, need: Int, maxDeg: Double): FloatArray? {
        list.addLast(mean)
        if (list.size > need) list.removeFirst()
        if (list.size < need) return null
        for (a in list) for (b in list) {
            if (normDeg(FloatArray(3) { a[it] - b[it] }) > maxDeg) return null
        }
        return FloatArray(3) { i -> (list.sumOf { it[i].toDouble() } / need).toFloat() }
    }

    /** Gli ultimi [size] blocchi insieme. */
    private fun window(size: Int): Window? {
        if (blocks.size < size) return null
        val from = blocks.size - size
        var n = 0
        val s = DoubleArray(3); val s2 = DoubleArray(3); val a1 = DoubleArray(3); val a2 = DoubleArray(3)
        for (k in from until blocks.size) {
            val b = blocks[k]
            n += b.n
            val half = if (k - from < size / 2) a1 else a2
            for (i in 0..2) { s[i] += b.w[i]; s2[i] += b.w2[i]; half[i] += b.a[i] }
        }
        if (n < size * 12) return null // meno di ~100 campioni al secondo
        val sd = (0..2).maxOf { i -> Math.toDegrees(sqrt((s2[i] / n - (s[i] / n) * (s[i] / n)).coerceAtLeast(0.0))) }
        return Window(FloatArray(3) { (s[it] / n).toFloat() }, sd, angleDeg(a1, a2), DoubleArray(3) { a1[it] + a2[it] })
    }

    private fun normDeg(v: FloatArray) = Math.toDegrees(sqrt((v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).toDouble()))

    private fun angleDeg(a: DoubleArray, b: DoubleArray): Double {
        val d = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        val l = sqrt((a[0] * a[0] + a[1] * a[1] + a[2] * a[2]) * (b[0] * b[0] + b[1] * b[1] + b[2] * b[2]))
        return if (l < 1e-6) 180.0 else Math.toDegrees(acos((d / l).coerceIn(-1.0, 1.0)))
    }

    private companion object {
        const val BLOCK_NS = 125_000_000L
        const val SECOND = 8
        const val SHORT = 6
        const val MIN_ERROR_DEG = 0.7
        const val MAX_ERROR_DEG = 12.0
        const val LEARN = 0.05f
    }
}
