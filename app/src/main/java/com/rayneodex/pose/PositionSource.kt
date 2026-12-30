package com.rayneodex.pose

import com.rayneodex.Prefs
import kotlin.math.abs

/**
 * Dove si trovano gli occhi, in metri, negli assi del riferimento (X destra, Y alto, Z dietro) e rispetto a dov'erano
 * al ricentro. La rotazione resta sempre dei sensori degli occhiali: da qui arriva solo lo spostamento, quindi una
 * camera o il PC si potranno aggiungere senza toccare il resto.
 */
interface PositionSource {
    /** [head] = orientamento della testa (3x3 a righe, come PoseSource). Falso se la posizione non si sa. */
    fun position(head: FloatArray, nowNanos: Long, out: FloatArray): Boolean
}

/**
 * Modello del collo: girando la testa gli occhi non ruotano sul posto, descrivono un arco attorno alla base del collo.
 * Si ricava dalla sola rotazione, quindi non aggiunge deriva né ritardo. Non sa niente degli spostamenti del corpo.
 */
class NeckModel(private val scale: () -> Float) : PositionSource {
    override fun position(head: FloatArray, nowNanos: Long, out: FloatArray): Boolean {
        val k = scale()
        // R·o - o, con o = occhi rispetto al collo = (0, UP, -FORWARD)
        out[0] = k * (head[1] * UP - head[2] * FORWARD)
        out[1] = k * (head[4] * UP - head[5] * FORWARD - UP)
        out[2] = k * (head[7] * UP - head[8] * FORWARD + FORWARD)
        return true
    }

    private companion object {
        const val FORWARD = 0.10f
        const val UP = 0.11f
    }
}

/**
 * Passaggio morbido fra un modo di misurare la posizione e un altro: salotto o soli schermi, camera accesa o spenta. Ognuno ha la sua scala, e cambiando di colpo gli
 * schermi saltavano (segnalato dall'utente, 2026-12-30). Si parte da dov'erano gli occhi e in mezzo secondo si arriva dove dice il modo nuovo. Solo conti.
 */
class Crossfade {
    private var mode = -1
    private var from = 0L
    private var next = false
    private val was = FloatArray(3)
    private val gap = FloatArray(3)

    fun step(now: Int, t: Long, out: FloatArray) {
        if (mode >= 0 && now != mode) { from = t; next = true }
        mode = now
        if (next) { next = false; for (i in 0..2) gap[i] = was[i] - out[i] }
        if (from != 0L) {
            val x = ((t - from) / 5e8f).coerceIn(0f, 1f)
            val left = 1f - x * x * (3f - 2f * x)
            for (i in 0..2) out[i] += gap[i] * left
            if (x >= 1f) from = 0L
        }
        out.copyInto(was)
    }
}

/** Sceglie la fonte della posizione e la tiene in limiti sicuri: lo schermo è a 2 m, non ci si deve finire dentro. */
object EyePosition {
    private const val MAX = 0.9f
    /** Camminando: poco oltre [BodyWalk.Zone], che trascina gli schermi prima. */
    private const val MAX_WALK = 2.3f
    private val neck = NeckModel { if (Prefs.neckLevel >= 2) 2f else 1f }

    private val natural = NeckModel { 1f }
    private val seat = ThreadLocal.withInitial { FloatArray(3) }

    // ultimi spostamenti dovuti al collo: il viso visto dalla camera è di qualche decina di ms fa
    private val neckT = LongArray(32)
    private val neckV = FloatArray(32 * 3)
    private var neckN = 0

    private fun remember(t: Long, v: FloatArray) = synchronized(neckT) {
        val i = neckN++ % neckT.size
        neckT[i] = t
        for (k in 0..2) neckV[i * 3 + k] = v[k]
    }

    fun neckAt(t: Long, out: FloatArray) = synchronized(neckT) {
        var best = -1
        for (i in 0 until minOf(neckN, neckT.size)) if (best < 0 || abs(neckT[i] - t) < abs(neckT[best] - t)) best = i
        if (best < 0 || abs(neckT[best] - t) > 300_000_000L) out.fill(0f)
        else for (k in 0..2) out[k] = neckV[best * 3 + k]
    }

    private val last = FloatArray(3)

    /** Dove stanno gli occhi, nelle misure degli schermi: menu e tastiera si aprono attorno a qui, non attorno al punto di partenza. */
    fun last(out: FloatArray) = synchronized(last) { last.copyInto(out) }

    /** Fin dove ci si può allontanare camminando, in metri. */
    fun zone() = if (com.rayneodex.desktop.Cinema.active && com.rayneodex.desktop.Cinema.onGlasses) {
        if (Prefs.inRoom) BodyWalk.CINEMA_ROOM else BodyWalk.CINEMA
    } else if (Prefs.inRoom) BodyWalk.ROOM else BodyWalk.DESK

    fun compute(head: FloatArray, nowNanos: Long, out: FloatArray) {
        synchronized(last) {
            place(head, nowNanos, out)
            fade.step((if (PoseHub.follows) 1 else 0) + (if (Prefs.inRoom) 2 else 0) + (if (FaceCamera.following) 4 else 0) + (if (PocketSense.on) 8 else 0), nowNanos, out)
            out.copyInto(last)
        }
    }
    private val fade = Crossfade()

    private fun place(head: FloatArray, nowNanos: Long, out: FloatArray) {
        // con «Segui la testa» lo schermo non è fermo nello spazio: lo spostamento non ha senso
        if (PoseHub.follows) {
            out.fill(0f)
            return
        }
        val room = Prefs.inRoom
        val seated = Prefs.seatLevel > 0 && FaceCamera.following
        val pocket = PocketSense.on
        val walking = pocket || (seated && FaceCamera.walking)
        if (walking) {
            // facendo dei passi la misura dev'essere quella vera, se no gli schermi scivolerebbero sul pavimento
            natural.position(head, nowNanos, out)
            remember(nowNanos, out)
            val step = seat.get()!!
            val more = Prefs.predictionMs / 1000f
            if (if (pocket) PocketSense.walk.offset(nowNanos, step, out, more) else FaceCamera.walk.offset(nowNanos, step, out, more)) {
                WalkLog.shown(nowNanos, step)
                for (i in 0..2) out[i] += step[i]
            }
        } else if (seated) {
            // il collo risponde subito; la camera, più lenta, aggiunge quello che il collo non spiega
            natural.position(head, nowNanos, out)
            remember(nowNanos, out)
            val extra = seat.get()!!
            if (FaceCamera.tracker.offset(nowNanos, extra, out, Prefs.predictionMs / 1000f)) {
                // gli schermi sono disegnati a 2 m: a misura vera sporgersi si nota poco. Il collo invece resta com'è: girando la
                // testa gli schermi ondeggiavano
                // nella stanza, con cose a un metro, a misura vera si nota eccome
                // col telefono in mano la misura è incerta: ingrandirla ingrandiva l'errore
                val k = if (FaceCamera.inHand) 1f else if (room) (if (Prefs.seatLevel >= 2) 1.5f else 1f) else if (Prefs.seatLevel >= 2) 2.5f else 1.5f
                for (i in 0..2) out[i] += k * extra[i]
            }
        } else if (room) {
            natural.position(head, nowNanos, out)
        } else if (Prefs.neckLevel == 0 || !neck.position(head, nowNanos, out)) {
            out.fill(0f)
            return
        }
        if (room) for (i in 0..2) out[i] /= com.rayneodex.vr.Toys.UNIT
        val max = if (walking) MAX_WALK else MAX
        for (i in 0..2) out[i] = if (out[i].isFinite()) out[i].coerceIn(-max, max) else 0f
    }
}
