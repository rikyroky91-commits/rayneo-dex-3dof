package com.rayneodex.hands

import java.io.File
import java.util.Locale
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Il confronto: la stessa registrazione ([FlowTape]) passata due volte, con ogni dato disponibile solo da quando è arrivato davvero.
 * **Ora** = la catena di oggi: media di due letture, [HandLead], [HandFlow]. **Col flusso** = [PalmFlow], che può permettersi più anticipo perché parte da una misura
 * meno rumorosa. **Solo anticipo** = MediaPipe con lo stesso anticipo ma senza flusso: se va bene uguale, il flusso non serve. Restano fuori testa, aggancio alle icone e guadagno, uguali per tutti. Misure in gradi del puntatore a guadagno 1, come in [HandMouse].
 *
 * La mano vera non la sa nessuno: il paragone è MediaPipe lisciata **a posteriori**, guardando anche il futuro, quindi senza ritardo. Solo conti, niente Android.
 */
class FlowLab(private val eye: (Int, Int) -> PointEye) {
    enum class Phase { STILL, SLOW, FAST, PINCH }

    /** Tremolio = strada fatta dal puntatore a mano ferma, gradi al secondo. Ritardo in ms, sbaglio in gradi rispetto a dove la mano è in quel momento. */
    class Side(val shake: Float, val slowLag: Int, val slowMiss: Float, val fastLag: Int, val fastMiss: Float)

    class Result(
        val now: Side, val flow: Side, val push: Side, val images: Int, val perSecond: Float, val reads: Float, val netMs: Int, val cameraMs: Int,
        val flowMs: Float, val worstMs: Float, val points: Int, val lostPct: Float, val jumps: Int, val depth: Float, val seconds: Float,
    ) {
        fun text(): String {
            fun side(n: String, s: Side) = String.format(
                Locale.US, "%s: tremolio %.2f gradi/s; piano ritardo %d ms, sbaglio %.2f; veloce ritardo %d ms, sbaglio %.2f", n, s.shake, s.slowLag, s.slowMiss, s.fastLag, s.fastMiss,
            )
            return side("MediaPipe", now) + "\n" + side("MediaPipe + flusso", flow) + "\n" + side("Solo anticipo", push) + "\n" + String.format(
                Locale.US, "%d immagini in %.0f s (%.0f/s), letture %.0f/s, MediaPipe pronta dopo %d ms, immagine dopo %d ms, flusso %.1f ms (95%%: %.1f), punti %d, perso %.1f%%, salti %d, mano a %.2f m",
                images, seconds, perSecond, reads, netMs, cameraMs, flowMs, worstMs, points, lostPct, jumps, depth,
            )
        }
    }

    private class Track { val t = ArrayList<Long>(); val phase = ArrayList<Int>(); val x = ArrayList<Float>(); val y = ArrayList<Float>()
        fun add(t: Long, p: Int, x: Float, y: Float) { this.t += t; phase += p; this.x += x; this.y += y } }

    /** Null = la mano si è vista troppo poco. [rows] riceve un numero per riga, da guardare sul PC: nessuna immagine. */
    fun run(file: File, rows: ((String) -> Unit)? = null): Result? {
        val scale = scale(file) ?: return null
        FlowTape.Player(file).use { tape ->
            val eye = eye(tape.w, tape.h)
            try {
                return compare(tape, eye, scale.first, scale.second, rows)
            } finally {
                (eye as? AutoCloseable)?.close()
            }
        }
    }

    /** Gradi per punto dell'immagine, dalla distanza mediana della mano. */
    private fun scale(file: File): Pair<Float, Float>? = FlowTape.Player(file).use { tape ->
        val z = ArrayList<Float>()
        while (true) { val p = tape.next() ?: break; if (p.upright != null) z += HandAim.depth(p.world!!, p.upright, tape.focal) }
        z.removeAll { it !in 0.08f..1.2f }
        if (z.size < 60) null else z.sorted()[z.size / 2].let { it / tape.focal * DEG_PER_M to it }
    }

    private fun compare(tape: FlowTape.Player, eye: PointEye, k: Float, depth: Float, rows: ((String) -> Unit)?): Result? {
        val palm = PalmFlow(eye)
        val lead = HandLead(slow = 4f, quick = 0.2f, lead = 0f, calm = 2f)
        val old = HandFlow(CALM)
        val new = HandFlow(CALM * 0.5f, NEW_LEAD, NEW_PULL)
        val bold = HandFlow(CALM * 0.5f, NEW_LEAD, NEW_PULL)
        val a = Track(); val b = Track(); val c0 = Track(); val truth = Track()
        val cost = ArrayList<Float>(); val nets = ArrayList<Long>(); val cams = ArrayList<Long>(); val counts = ArrayList<Int>()
        var tick = 0L; var phase = -1
        var lastT = 0L; var lx = 0f; var ly = 0f; var midT = 0L
        var images = 0; var flowImages = 0; var seconds = 0f; var imageT = 0L
        var lost = 0; var jumps = 0
        val out = FloatArray(2)
        rows?.invoke("cosa,ms,arrivo,fase,x,y,punti,flusso_ms")

        fun draw(until: Long) {
            while (tick != 0L && tick < until) {
                if (old.at(tick, out)) a.add(tick, phase, out[0], out[1])
                if (new.at(tick, out)) b.add(tick, phase, out[0], out[1])
                if (bold.at(tick, out)) c0.add(tick, phase, out[0], out[1])
                tick += FRAME
            }
        }
        fun write(what: String, p: FlowTape.Piece, x: Float, y: Float, n: Int, ms: Float) =
            rows?.invoke(String.format(Locale.US, "%s,%d,%d,%d,%.3f,%.3f,%d,%.2f", what, p.t / 1_000_000, p.born / 1_000_000, p.phase, x, y, n, ms))

        while (true) {
            val p = tape.next() ?: break
            // fra una fase e l'altra parla la voce e non si registra: si riparte da capo
            if (p.phase != phase || (tick != 0L && p.born - tick > 300_000_000L)) {
                phase = p.phase
                tick = p.born
                old.reset(); new.reset(); bold.reset(); lead.reset(); palm.reset()
                lastT = 0L; midT = 0L; imageT = 0L
            }
            draw(p.born)
            if (p.luma != null) {
                images++
                if (imageT != 0L) seconds += (p.t - imageT) / 1e9f
                imageT = p.t
                cams += p.born - p.t
                val from = System.nanoTime()
                val moved = palm.image(p.t, p.luma, tape.w)
                val ms = (System.nanoTime() - from) / 1e6f
                if (palm.live) {
                    flowImages++
                    cost += ms
                    counts += palm.points
                    // se il flusso si è perso la posizione è vecchia: si aspetta MediaPipe
                    if (moved) new.push(p.t, palm.x * k, palm.y * k)
                    write("f", p, palm.x * k, palm.y * k, palm.points, ms)
                }
            } else {
                val h = p.px!!
                if (p.t <= lastT) continue
                val x = (h[10] + h[18] + h[26] + h[34]) / 4 * k
                val y = (h[11] + h[19] + h[27] + h[35]) / 4 * k
                // una seconda mano, o un fantasma dall'altra parte
                if (lastT != 0L && p.t - lastT < 200_000_000L && hypot(x - lx, y - ly) > 12f + (p.t - lastT) / 1e9f * 250f) continue
                nets += p.born - p.t
                truth.add(p.t, phase, x, y)
                write("m", p, x, y, 0, 0f)
                val fresh = lastT == 0L || p.t - lastT > 250_000_000L
                val t = if (fresh) p.t else (p.t + lastT) / 2
                val mx = if (fresh) x else (x + lx) / 2; val my = if (fresh) y else (y + ly) / 2
                if (fresh) lead.reset()
                lead.add(mx, my, if (midT == 0L || fresh) 0f else (t - midT) / 1e9f)
                old.push(t, lead.x, lead.y)
                bold.push(t, mx, my)
                midT = t; lastT = p.t; lx = x; ly = y
                val again = !palm.live || palm.points == 0
                palm.landmarks(p.t, h)
                if (again && palm.live && imageT != 0L) new.push(imageT, palm.x * k, palm.y * k)
            }
        }
        lost = palm.lost; jumps = palm.jumps
        if (truth.t.size < 60 || flowImages < 60) return null
        val ref = smooth(truth)
        val end = nets.sorted(); val cam = cams.sorted(); val c = cost.sorted()
        return Result(
            side(a, ref), side(b, ref), side(c0, ref), images, images / seconds.coerceAtLeast(0.1f), truth.t.size / seconds.coerceAtLeast(0.1f),
            (end[end.size / 2] / 1e6f).roundToInt(), (cam[cam.size / 2] / 1e6f).roundToInt(), c[c.size / 2], c[c.size * 95 / 100],
            counts.sorted()[counts.size / 2], lost * 100f / flowImages, jumps, depth, seconds,
        )
    }

    /** MediaPipe lisciata nei due versi del tempo: niente ritardo, e i salti fra le due reti spariscono. */
    private fun smooth(m: Track): Track {
        val out = Track()
        var from = 0
        for (i in m.t.indices) {
            while (m.t[i] - m.t[from] > 3 * SIGMA) from++
            var w = 0f; var sx = 0f; var sy = 0f; var before = 0; var after = 0
            var j = from
            while (j < m.t.size && m.t[j] - m.t[i] <= 3 * SIGMA) {
                if (m.phase[j] == m.phase[i]) {
                    val d = (m.t[j] - m.t[i]) / SIGMA.toFloat()
                    val g = exp(-0.5f * d * d)
                    w += g; sx += g * m.x[j]; sy += g * m.y[j]
                    if (j < i) before++ else if (j > i) after++
                }
                j++
            }
            // agli estremi la media penderebbe da una parte
            if (before >= 3 && after >= 3) out.add(m.t[i], m.phase[i], sx / w, sy / w)
        }
        return out
    }

    private fun side(o: Track, ref: Track): Side {
        val slow = lag(o, ref, Phase.SLOW.ordinal)
        val fast = lag(o, ref, Phase.FAST.ordinal)
        return Side(shake(o), slow.first, slow.second, fast.first, fast.second)
    }

    /** Strada al secondo a mano ferma. Il primo mezzo secondo non conta: la mano si sta ancora fermando. */
    private fun shake(o: Track): Float {
        var way = 0f; var secs = 0f
        val start = o.t.indices.firstOrNull { o.phase[it] == Phase.STILL.ordinal }?.let { o.t[it] } ?: return Float.NaN
        for (i in 1 until o.t.size) {
            if (o.phase[i] != Phase.STILL.ordinal || o.t[i] - o.t[i - 1] != FRAME || o.t[i] - start < 500_000_000L) continue
            way += hypot(o.x[i] - o.x[i - 1], o.y[i] - o.y[i - 1]); secs += FRAME / 1e9f
        }
        return if (secs > 0f) way / secs else Float.NaN
    }

    /** Di quanto va spostato indietro il paragone perché combaci meglio (ms), e quanto si sbaglia senza spostarlo (gradi, errore quadratico medio). */
    private fun lag(o: Track, ref: Track, phase: Int): Pair<Int, Float> {
        val at = ref.t.indices.filter { ref.phase[it] == phase }
        val points = o.t.indices.filter { o.phase[it] == phase }
        if (at.size < 20 || points.size < 60) return -1 to Float.NaN
        fun error(shift: Long, still: Boolean): Float {
            var j = 0; var n = 0; var sx = 0f; var sy = 0f; var ss = 0f
            for (i in points) {
                val t = o.t[i] - shift
                while (j < at.size - 2 && ref.t[at[j + 1]] < t) j++
                val t0 = ref.t[at[j]]; val t1 = ref.t[at[j + 1]]
                if (t < t0 || t > t1 || t1 - t0 > 200_000_000L) continue
                val q = (t - t0).toFloat() / (t1 - t0)
                val dx = o.x[i] - (ref.x[at[j]] + q * (ref.x[at[j + 1]] - ref.x[at[j]]))
                val dy = o.y[i] - (ref.y[at[j]] + q * (ref.y[at[j + 1]] - ref.y[at[j]]))
                n++; sx += dx; sy += dy; ss += dx * dx + dy * dy
            }
            if (n < 40) return Float.MAX_VALUE
            // per il ritardo conta la forma del movimento, non uno scostamento fisso
            val v = ss / n - if (still) 0f else (sx / n) * (sx / n) + (sy / n) * (sy / n)
            return sqrt(v.coerceAtLeast(0f))
        }
        val best = (-40..300 step 4).minByOrNull { error(it * 1_000_000L, false) }!!
        return best to error(0L, true)
    }

    private companion object {
        const val DEG_PER_M = 220f
        const val FRAME = 16_666_667L
        const val SIGMA = 40_000_000L
        /** Come nell'app: 144 px al secondo su uno schermo da circa 48 px per grado. */
        const val CALM = 3f
        const val NEW_LEAD = 0.8f
        const val NEW_PULL = 60f
    }
}
