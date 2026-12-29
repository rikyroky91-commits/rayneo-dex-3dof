package com.rayneodex.hands

import java.util.Locale
import java.util.Random

/**
 * Prova guidata dei pizzichi: l'app dice quando pizzicare e conta quelli presi, persi e di troppo. Finora quali clic fossero voluti si deduceva dai
 * numeri del diario, e più volte le conclusioni erano sbagliate (2026-12-29). A voce, quindi anche senza occhiali.
 *
 * Solo conti: voce e suoni li mette [Cues]. [tick] a ogni giro d'orologio, [hand] a ogni lettura della mano, anche da un altro thread.
 */
class PinchDrill(private val cues: Cues, private val random: Random = Random()) {
    interface Cues {
        /** Istruzione a voce; finita di dire si chiama [spoken]. */
        fun say(p: Phase)
        /** Suono: alto = pizzica, basso = riapri. */
        fun beep(high: Boolean)
        /** La mano non si vede più da un po': la prova aspetta. */
        fun lost()
        fun over(r: Result)
    }

    enum class Phase { RAISE, TAP, MOVE, HOLD, DONE }

    /** [extra] = pizzichi presi quando non ne era stato chiesto nessuno; [dropped] = prese perse prima del suono di riapertura; [cut] = letture con le dita fuori dall'immagine; [waits] = volte in cui la prova ha dovuto aspettare la mano. */
    class Result(
        val seen: Boolean, val taps: Int, val hit: Int, val extra: Int, val moving: Int, val holds: Int, val held: Int, val dropped: Int, val stuck: Int,
        val delayMs: Int, val lostPct: Int, val cutPct: Int, val waits: Int,
    ) {
        fun text() = if (!seen) "mano mai vista" else String.format(
            Locale.US, "pizzichi presi %d su %d, di troppo %d (di cui %d muovendo la mano), prese tenute %d su %d (perse %d, non riaperte %d), ritardo %d ms, mano persa %d%%, dita fuori %d%%, attese %d",
            hit, taps, extra + moving, moving, held, holds, dropped, stuck, delayMs, lostPct, cutPct, waits,
        )
    }

    var phase = Phase.RAISE
        private set
    private var talking = false
    private var talkAt = 0L
    private var from = 0L
    private var last = 0L
    private var cue = 0L
    private var next = 0L
    private var release = 0L
    private var done = 0
    private var answered = true
    private var tapping = false
    private var down = false
    private var holding = false
    private var lostNs = 0L
    private var ranNs = 0L
    private var ticked = 0L
    private var reads = 0
    private var cuts = 0
    private var hit = 0
    private var extra = 0
    private var moving = 0
    private var held = 0
    private var dropped = 0
    private var stuck = 0
    private var askedTaps = 0
    private var askedHolds = 0
    private var waits = 0
    private var goneAt = 0L
    private val delays = ArrayList<Long>()

    /** Fase e millisecondi dall'ultimo suono, da scrivere accanto a ogni lettura registrata. */
    @Synchronized
    fun label(t: Long) = "$phase,${if (talking) -1 else if (cue == 0L) -2 else (t - cue) / 1_000_000}"

    @Synchronized
    fun start(t: Long) = enter(Phase.RAISE, t)

    @Synchronized
    fun spoken(t: Long) {
        if (!talking) return
        talking = false
        from = t
        next = t + 1_200_000_000L
    }

    private fun enter(p: Phase, t: Long) {
        phase = p
        talking = true
        talkAt = t
        cue = 0L
        release = 0L
        done = 0
        answered = true
        holding = false
        if (p == Phase.DONE) cues.over(result()) else cues.say(p)
    }

    @Synchronized
    fun hand(t: Long, pressed: Boolean, pinched: Boolean, edge: Boolean) {
        if (last != 0L && t <= last) return
        last = t
        down = pinched
        if (talking || phase == Phase.DONE) return
        if (phase != Phase.RAISE) { reads++; if (edge) cuts++ }
        if (pressed) when (phase) {
            Phase.TAP -> if (!answered && t - cue in 0..WINDOW) { answered = true; hit++; delays += t - cue } else extra++
            Phase.MOVE -> moving++
            Phase.HOLD -> if (!answered && !holding && release == 0L && t - cue in 0..WINDOW) { answered = true; holding = true; delays += t - cue } else extra++
            else -> {}
        }
        // un colpetto veloce non resta giù: è una presa persa, come una che si apre da sola
        if (holding && release == 0L && !pinched) { holding = false; dropped++ }
        if (holding && release != 0L && !pinched) { holding = false; held++ }
    }

    @Synchronized
    fun tick(t: Long) {
        if (phase == Phase.DONE) return
        val dt = if (ticked == 0L) 0L else (t - ticked).coerceIn(0L, 200_000_000L)
        ticked = t
        // se la voce non c'è o si pianta si va avanti lo stesso
        if (talking) { if (t - talkAt > 15_000_000_000L) spoken(t); return }
        val here = last != 0L && t - last < 250_000_000L
        if (phase != Phase.RAISE) { ranNs += dt; if (!here) lostNs += dt }
        // senza mano non si chiede niente: nella prima prova quattro suoni su cinque erano andati a vuoto così, e sembravano pizzichi persi
        if (phase == Phase.TAP || phase == Phase.HOLD) {
            if (here) goneAt = 0L else {
                if (goneAt == 0L) goneAt = t
                if (t - goneAt > 2_000_000_000L && waited != goneAt) { waited = goneAt; waits++; cues.lost() }
                if (t - goneAt > 40_000_000_000L) return enter(Phase.DONE, t)
                if (release == 0L && (phase == Phase.TAP || cue == 0L)) next = maxOf(next, t + 900_000_000L)
            }
        }
        when (phase) {
            Phase.RAISE -> {
                if (!here) next = t + 1_500_000_000L
                if (here && t >= next) enter(Phase.TAP, t) else if (t - from > 25_000_000_000L) { seen = false; enter(Phase.DONE, t) }
            }
            Phase.TAP -> if (t >= next) {
                if (done == TAPS) enter(Phase.MOVE, t) else ask(t, 1_800 + random.nextInt(1_300))
            }
            Phase.MOVE -> if (t - from > 12_000_000_000L) enter(Phase.HOLD, t)
            Phase.HOLD -> if (release == 0L) {
                if (cue != 0L && t - cue > HOLD) {
                    release = t
                    next = t + 1_300_000_000L
                    cues.beep(false)
                } else if (cue == 0L && t >= next) ask(t, 0)
            } else if (t >= next) {
                if (holding) { holding = false; stuck++ }
                release = 0L
                if (done == HOLDS) enter(Phase.DONE, t) else { cue = 0L; next = t + 900_000_000L + random.nextInt(700) * 1_000_000L }
            }
            Phase.DONE -> {}
        }
    }

    private var seen = true
    private var waited = 0L

    private fun ask(t: Long, afterMs: Int) {
        done++
        if (phase == Phase.TAP) askedTaps++ else askedHolds++
        cue = t
        answered = false
        next = t + afterMs * 1_000_000L
        cues.beep(true)
    }

    private fun result(): Result {
        delays.sort()
        return Result(
            seen, askedTaps, hit, extra, moving, askedHolds, held, dropped, stuck,
            if (delays.isEmpty()) 0 else (delays[delays.size / 2] / 1_000_000).toInt(),
            if (ranNs == 0L) 0 else (lostNs * 100 / ranNs).toInt(), if (reads == 0) 0 else cuts * 100 / reads, waits,
        )
    }

    companion object {
        const val TAPS = 12
        const val HOLDS = 5
        /** Dal suono al pizzico: chi reagisce ci mette 0,3-0,7 s, più 0,2 di lettura. */
        const val WINDOW = 1_500_000_000L
        const val HOLD = 2_200_000_000L
    }
}
