package com.rayneodex.pose

import kotlin.math.abs

/**
 * Orologio degli occhiali riportato su quello del telefono. I pacchetti USB arrivano a grappoli, e datandoli all'arrivo la
 * posa ballava di qualche ms: ogni pacchetto porta però un contatore, che avanza regolare. L'unità non è documentata,
 * quindi si misura sul primo secondo e mezzo; se il contatore non è regolare si resta sull'ora d'arrivo e si riprova dopo un po'.
 * Sugli Air 4 Pro sono scatti da 100 µs, regolarissimi (misurato il 2026-12-22 su 6240 campioni).
 */
class DeviceClock {
    /** Nanosecondi per scatto del contatore; 0 = ancora da misurare. */
    @Volatile var tickNs = 0.0
        private set
    @Volatile var status = "in misura"
        private set

    /** Perché l'ultima volta ha ricominciato: finisce nel registro. */
    @Volatile var reason = ""
        private set

    private var failures = 0
    private var gaveUpAt = 0L
    private var late = 0
    private var minLateC = Double.POSITIVE_INFINITY
    private var skip = SETTLE
    private var n = 0
    private var firstTick = 0L
    private var firstHost = 0L
    private var lastTick = 0L
    private var ticks = 0L
    private var dev = 0.0
    private var offset = 0.0
    private var synced = false
    private var snapped = false
    private var last = 0L

    fun reset() {
        failures = 0
        last = 0L
        restart()
        status = "in misura"
    }

    private fun restart() {
        n = 0
        tickNs = 0.0
        synced = false
        late = 0
        minLateC = Double.POSITIVE_INFINITY
        skip = SETTLE
    }

    /** [tick] = contatore a 32 bit, [host] = arrivo (System.nanoTime). Ritorna l'ora del campione. */
    fun stamp(tick: Long, host: Long): Long {
        val t = convert(tick and 0xFFFFFFFFL, host)
        last = if (t > last) t else last + 1000
        return last
    }

    private fun convert(tick: Long, host: Long): Long {
        if (failures >= MAX_FAILURES) {
            if (host - gaveUpAt < RETRY_NS) return host
            failures = 0
            restart()
        }
        if (skip > 0) { // i primi pacchetti possono essere vecchi o ripetuti e falserebbero la misura
            skip--
            return host
        }
        if (n == 0) {
            firstTick = tick; firstHost = host; lastTick = tick; ticks = 0; n = 1
            return host
        }
        val step = (tick - lastTick) and 0xFFFFFFFFL
        lastTick = tick
        if (step == 0L) return if (synced) (dev + offset).toLong() else host // pacchetto ripetuto, capita all'avvio
        if (step > 0x7FFFFFFFL) return fail(host, "contatore tornato indietro")
        ticks += step
        n++
        val span = host - firstHost
        if (tickNs == 0.0) {
            if (span < MEASURE_NS || n < 200) return host
            val raw = span.toDouble() / ticks
            val known = KNOWN.firstOrNull { abs(raw / it - 1) < 0.01 }
            snapped = known != null
            tickNs = known ?: raw
            dev = 0.0
            status = if (snapped) "scatti da ${(tickNs / 1000).toInt()} µs" else "scatti da ${(tickNs / 1000).toInt()} µs, misurati"
            return host
        }
        // con un'unità solo misurata la stima migliora man mano che passa il tempo
        if (!snapped) tickNs = span.toDouble() / ticks
        dev += step * tickNs
        val c = host - dev
        if (synced && c - offset > JUMP_NS) {
            // letto tardi perché il telefono era occupato: l'ora del contatore resta giusta.
            // Se il ritardo dura oltre MAX_LATE campioni, invece di buttare la taratura riallineiamo al minimo visto:
            // evita il reset ciclico ("ritardo di 64 ms che non passa") quando il quarzo o l'USB si spostano.
            if (c < minLateC) minLateC = c
            if (++late > MAX_LATE) {
                offset = minLateC
                late = 0
                minLateC = Double.POSITIVE_INFINITY
                return (dev + offset).toLong()
            }
            return (dev + offset).toLong()
        }
        late = 0
        minLateC = Double.POSITIVE_INFINITY
        if (synced && offset - c > JUMP_NS) return fail(host, "salto in avanti di ${((offset - c) / 1e6).toInt()} ms")
        if (!synced || c < offset) offset = c // il pacchetto che ha aspettato meno dice l'ora giusta
        else {
            // passo proporzionale fino a 500 ppm (1 µs a 500 Hz): insegue qualunque quarzo reale senza accumulare ritardo
            val driftStep = maxOf(if (snapped) 100.0 else 2000.0, step * tickNs * 5e-4)
            offset += minOf(c - offset, driftStep)
        }
        synced = true
        return (dev + offset).toLong()
    }

    private fun fail(host: Long, why: String): Long {
        failures++
        reason = why
        gaveUpAt = host
        restart()
        status = if (failures >= MAX_FAILURES) "contatore non regolare: uso l'arrivo" else "in misura (di nuovo)"
        return host
    }

    private companion object {
        const val MEASURE_NS = 1_500_000_000L
        const val JUMP_NS = 60_000_000.0
        const val MAX_FAILURES = 5
        const val MAX_LATE = 250
        const val SETTLE = 100
        const val RETRY_NS = 10_000_000_000L
        val KNOWN = doubleArrayOf(1.0, 100.0, 1e3, 1e4, 1e5, 1e6, 1e9 / 32768)
    }
}
