package com.rayneodex.pose

import kotlin.math.abs

/**
 * Orologio degli occhiali riportato su quello del telefono. I pacchetti USB arrivano a grappoli, e datandoli all'arrivo la
 * posa ballava di qualche ms: ogni pacchetto porta però un contatore, che avanza regolare. L'unità non è documentata,
 * quindi si misura sul primo secondo e mezzo; se il contatore non è regolare si resta sull'ora d'arrivo.
 */
class DeviceClock {
    /** Nanosecondi per scatto del contatore; 0 = ancora da misurare. */
    @Volatile var tickNs = 0.0
        private set
    @Volatile var status = "in misura"
        private set

    private var failures = 0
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
    }

    /** [tick] = contatore a 32 bit, [host] = arrivo (System.nanoTime). Ritorna l'ora del campione. */
    fun stamp(tick: Long, host: Long): Long {
        val t = convert(tick and 0xFFFFFFFFL, host)
        last = if (t > last) t else last + 1000
        return last
    }

    private fun convert(tick: Long, host: Long): Long {
        if (failures >= MAX_FAILURES) return host
        if (n == 0) {
            firstTick = tick; firstHost = host; lastTick = tick; ticks = 0; n = 1
            return host
        }
        val step = (tick - lastTick) and 0xFFFFFFFFL
        lastTick = tick
        if (step == 0L || step > 0x7FFFFFFFL) return fail(host)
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
        if (synced && abs(c - offset) > JUMP_NS) return fail(host)
        if (!synced || c < offset) offset = c // il pacchetto che ha aspettato meno dice l'ora giusta
        else offset += minOf(c - offset, if (snapped) 100.0 else 2000.0)
        synced = true
        return (dev + offset).toLong()
    }

    private fun fail(host: Long): Long {
        failures++
        restart()
        status = if (failures >= MAX_FAILURES) "contatore non regolare: uso l'arrivo" else "in misura (di nuovo)"
        return host
    }

    private companion object {
        const val MEASURE_NS = 1_500_000_000L
        const val JUMP_NS = 60_000_000.0
        const val MAX_FAILURES = 5
        val KNOWN = doubleArrayOf(1.0, 100.0, 1e3, 1e4, 1e5, 1e6, 1e9 / 32768)
    }
}
