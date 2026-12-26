package com.rayneodex.pose

import java.io.File

/**
 * Rifà sul PC i conti di una camminata vera, dal diario di [WalkLog]: `./gradlew testDebugUnitTest --tests '*WalkLogTest*' -Pcamminata=file.csv`.
 * Stesso codice dell'app, quindi una modifica a [BodyWalk] o [PocketWalk] si prova sulla stessa passeggiata.
 */
class WalkReplay(lines: List<String>, private val zone: BodyWalk.Zone = BodyWalk.DESK) {
    class Row(val kind: Char, val t: Long, val v: FloatArray, val text: String)

    val rows = lines.mapNotNull { l ->
        val p = l.split(',')
        if (p.size < 3 || p[0].length != 1) return@mapNotNull null
        val t = BASE + (p[1].toLongOrNull() ?: return@mapNotNull null) * 1000
        if (p[0] == "e") Row('e', t, FloatArray(0), p.drop(2).joinToString(",")) else Row(p[0][0], t, FloatArray(p.size - 2) { (p[it + 2].toIntOrNull() ?: 0) / 10_000f }, "")
    }

    private val far = ArrayList<Float>()

    /** Spostamento del collo rifatto adesso, dieci volte al secondo: secondi, X, Y, Z. */
    fun run(): List<FloatArray> {
        val m = Motion().apply { on = true }
        val body = BodyWalk(); val pocket = PocketWalk()
        val inPocket = rows.any { it.kind == 't' }
        val necks = ArrayDeque<Pair<Long, FloatArray>>()
        val at = { t: Long, o: FloatArray -> (necks.minByOrNull { kotlin.math.abs(it.first - t) }?.second ?: FloatArray(3)).copyInto(o); Unit }
        val out = ArrayList<FloatArray>(); val o = FloatArray(3); val n = FloatArray(3)
        val rot = FloatArray(9); val pos = FloatArray(3)
        var area = zone
        var told = 0L; var drawn = 0L
        far.clear()
        for (r in rows) {
            when (r.kind) {
                'a' -> {
                    m.add(r.t + Motion.STEP / 2, r.v[0], r.v[1], r.v[2])
                    m.spin = r.v[3]
                    body.calm = r.v.size > 7 && r.v[7] > 0.5f
                    necks.addLast(r.t to r.v.copyOfRange(4, 7))
                    if (necks.size > 60) necks.removeFirst()
                    if (inPocket) pocket.run(r.t, m, area, at)
                }
                'p' -> {
                    r.v.copyInto(rot, 0, 0, 9); r.v.copyInto(pos, 0, 9, 12)
                    at(r.t, n)
                    // senza occhiali (solo anteprima) l'app fa i conti senza accelerometri
                    body.sample(rot, pos, r.t, n, m.takeIf { r.v.getOrElse(12) { if (necks.isEmpty()) 0f else 1f } > 0.5f }, area)
                }
                't' -> pocket.phone(r.t, r.v[0], r.v[1])
                'e' -> when {
                    r.text.startsWith("ricentro") -> { body.recenter(r.text.substringAfter(' ', "").toFloatOrNull()); pocket.reset() }
                    r.text.startsWith("zona ") -> area = BodyWalk.ZONES.getOrElse(r.text.drop(5).toIntOrNull() ?: 0) { zone }
                    r.text == "camera di nuovo" -> body.again()
                }
            }
            // come nell'app: un conto a ogni immagine negli occhiali, perché quello mostrato segue piano
            if (r.kind !in "apto" || (r.kind != 'o' && r.t - drawn < 16_000_000L)) continue
            drawn = r.t
            at(r.t, n)
            if (!(if (inPocket) pocket.offset(r.t, o, n, AHEAD) else body.offset(r.t, o, n, AHEAD))) continue
            if (r.kind == 'o') far += kotlin.math.hypot(o[0] - r.v[0], o[2] - r.v[2])
            if (r.t - told < 100_000_000L) continue
            told = r.t
            out += floatArrayOf((r.t - BASE) / 1e9f, o[0], o[1], o[2])
        }
        return out
    }

    /** Dopo [run]: quanto il ricalcolo si scosta, negli stessi istanti, da quello che l'app ha mostrato. In metri, medio e massimo. */
    fun apart(): Pair<Float, Float>? = if (far.isEmpty()) null else far.average().toFloat() to far.max()

    fun report(): String {
        val a = run()
        return "righe ${rows.size}, ${rows.lastOrNull()?.let { (it.t - BASE) / 1_000_000_000 } ?: 0} s" +
            (apart()?.let { ", ricalcolo e app distanti in media %.1f cm, al massimo %.1f".format(it.first * 100, it.second * 100) } ?: "") + "\n" +
            rows.filter { it.kind == 'e' }.joinToString("\n") { "  %6.1f s  %s".format((it.t - BASE) / 1e9, it.text) } + "\n" +
            a.filterIndexed { i, _ -> i % 10 == 0 }.joinToString("\n") { "  %6.1f s  destra %5.0f cm, dietro %5.0f cm".format(it[0], it[1] * 100, it[3] * 100) }
    }

    companion object {
        const val BASE = 1_000_000_000_000L
        /** `Prefs.predictionMs` di serie, in secondi. */
        private const val AHEAD = 0.035f
        fun of(f: File) = WalkReplay(f.readLines())
    }
}
