package com.rayneodex.pose

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.sqrt

/**
 * Bussola degli occhiali, usata per una cosa sola: sapere se la testa sta girando davvero. L'errore del giroscopio salta di circa 1 °/s e dopo una decina di
 * secondi torna com'era; attorno alla verticale la gravità non lo vede, e indovinandolo dai soli movimenti le correzioni arrivavano tardi o erano sbagliate
 * (2026-12-30: a testa ferma l'immagine è girata di 16 gradi in un colpo). Se il giroscopio segna una rotazione regolare mentre campo magnetico e
 * gravità stanno fermi, è un errore; se il campo si muove, ci si sta girando davvero. A testa ferma basta poco più di un secondo; con la testa che dondola
 * ce ne vogliono molti di più, e in simulazione restano anche 8 gradi di scarto su 16.
 *
 * Non serve sapere dov'è il nord, né come è montata la bussola, né toglierle il ferro degli occhiali: conta solo di quanto cambia il campo per ogni
 * grado, che si impara girando la testa ([unit]). Vicino a calamite il campo si muove di più: al massimo non si corregge niente.
 *
 * Solo conti. Velocità in gradi al secondo, tempi in ns.
 */
class Compass {
    private class Block(val t: Long, val w: FloatArray, val m: FloatArray, val a: FloatArray)

    private val blocks = ArrayDeque<Block>()
    private val sumW = DoubleArray(3)
    private val sumM = DoubleArray(3)
    private val sumA = DoubleArray(3)
    private var n = 0
    private var from = 0L
    private var count = 0
    private val ratios = ArrayDeque<Float>()
    private var proof: FloatArray? = null
    private var turnedAt = 0L

    /** Di quanto cambia il campo per un grado attorno alla verticale; 0 = non si sa ancora. Si può ripartire da quello dell'ultima volta. */
    @Volatile var unit = 0f
    /** Errori trovati. */
    @Volatile var fixes = 0
        private set
    /** Rotazione vista dalla bussola nell'ultima finestra, °/s; negativa = non si sa. */
    @Volatile var speed = -1f
        private set
    /** Ogni blocco finito, per il diario: velocità, campo, accelerometro. */
    var log: ((Long, FloatArray, FloatArray, FloatArray) -> Unit)? = null

    /** Negli ultimi [sec] secondi la testa girava davvero: chi in quel tempo crede di aver visto un errore si sbaglia. */
    fun turning(t: Long, sec: Float) = turnedAt != 0L && (t - turnedAt) / 1e9f in 0f..maxOf(sec, 1f)

    fun reset() {
        blocks.clear(); proof = null; turnedAt = 0L; speed = -1f
        n = 0; sumW.fill(0.0); sumM.fill(0.0); sumA.fill(0.0)
    }

    /** [w] = giroscopio già corretto, [m] = campo, [a] = accelerometro, [up] = la verticale, tutti negli assi degli occhiali. Ritorna l'errore, quando c'è. */
    fun add(t: Long, w: FloatArray, m: FloatArray, a: FloatArray, up: FloatArray): FloatArray? {
        if (n == 0) from = t
        n++
        for (i in 0..2) { sumW[i] += w[i].toDouble(); sumM[i] += m[i].toDouble(); sumA[i] += a[i].toDouble() }
        if (t - from < BLOCK_NS) return null
        fun mean(s: DoubleArray) = FloatArray(3) { (s[it] / n).toFloat() }
        val b = Block(t, mean(sumW), mean(sumM), mean(sumA))
        n = 0; sumW.fill(0.0); sumM.fill(0.0); sumA.fill(0.0)
        log?.invoke(t, b.w, b.m, b.a)
        val before = blocks.lastOrNull()
        if (before != null && t - before.t > 2 * BLOCK_NS) { blocks.clear(); proof = null } else if (before != null) learn(before, b, up)
        blocks.addLast(b)
        if (blocks.size > BLOCKS) blocks.removeFirst()
        speed = -1f
        if (++count % 2 != 0 || blocks.size < BLOCKS || unit <= 0f) return null
        return judge(t, up)
    }

    /** Girandosi attorno alla verticale il campo cambia sempre uguale per ogni grado. */
    private fun learn(p: Block, b: Block, up: FloatArray) {
        val dt = (b.t - p.t) / 1e9f
        val g = FloatArray(3) { (p.w[it] + b.w[it]) / 2 }
        val deg = norm(g) * dt
        if (deg < 1.5f || abs(dot(g, up)) < 0.93f * norm(g)) return
        ratios.addLast(norm(FloatArray(3) { b.m[it] - p.m[it] }) / deg)
        if (ratios.size > 60) ratios.removeFirst()
        if (ratios.size < 12) return
        val s = ratios.sorted()
        // verso il basso: se il campo è più debole del previsto si crede fermo chi gira, e sarebbe il guaio peggiore
        val low = s[s.size / 4]
        // sotto a [LEAST] il campo si confonde col suo rumore: meglio non sapere niente
        if (low > LEAST && low > 0.4f * s[s.size * 3 / 4]) unit = low
    }

    private fun judge(t: Long, up: FloatArray): FloatArray? {
        val g = FloatArray(3) { i -> blocks.sumOf { it.w[i].toDouble() }.toFloat() / BLOCKS }
        val size = norm(g)
        val mid = blocks.sumOf { (it.t - from) / 1e9 } / BLOCKS
        var den = 0.0
        val slope = DoubleArray(3)
        val lean = DoubleArray(3)
        var rough = 0f
        for (b in blocks) {
            val x = (b.t - from) / 1e9 - mid
            den += x * x
            for (i in 0..2) { slope[i] += x * b.m[i]; lean[i] += x * b.a[i]; rough = maxOf(rough, abs(b.w[i] - g[i])) }
        }
        val turn = (sqrt(slope.sumOf { it * it }) / den).toFloat() / unit
        speed = turn
        if (size > 0.4f && turn > 0.5f * size) turnedAt = t
        val a1 = FloatArray(3) { i -> blocks.take(BLOCKS / 2).sumOf { it.a[i].toDouble() }.toFloat() }
        val a2 = FloatArray(3) { i -> blocks.drop(BLOCKS / 2).sumOf { it.a[i].toDouble() }.toFloat() }
        val cross = floatArrayOf(a1[1] * a2[2] - a1[2] * a2[1], a1[2] * a2[0] - a1[0] * a2[2], a1[0] * a2[1] - a1[1] * a2[0])
        val tilt = Math.toDegrees(asin((norm(cross) / (norm(a1) * norm(a2)).coerceAtLeast(1e-6f)).coerceAtMost(1f).toDouble()))
        // girandosi attorno alla direzione del campo, il campo non cambia: quella rotazione però inclina la testa di metà, e lo dice la gravità
        val leaning = Math.toDegrees(sqrt(lean.sumOf { it * it }) / den / 9.81)
        if (leaning > 0.3 * size + 0.05) { proof = null; return null }
        if (size !in MIN..MAX || rough > 1.8f || tilt > 0.5 || turn > 0.3f * size + 0.05f) { proof = null; return null }
        val p = proof
        proof = g
        if (p == null || norm(FloatArray(3) { g[it] - p[it] }) > 0.5f) return null
        proof = null
        blocks.clear()
        fixes++
        return g
    }

    private fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    private fun norm(a: FloatArray) = sqrt(dot(a, a))

    companion object {
        private const val BLOCK_NS = 125_000_000L
        private const val BLOCKS = 10
        private const val LEAST = 0.8f
        private const val MIN = 0.35f
        private const val MAX = 6f
        /** Da quanto si vedeva, quando si corregge: quel pezzo si restituisce. */
        const val SEEN_S = 1.6f
    }
}
