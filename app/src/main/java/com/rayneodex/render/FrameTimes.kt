package com.rayneodex.render

import android.util.Log
import com.rayneodex.Prefs
import java.util.concurrent.locks.LockSupport
import kotlin.math.roundToInt

/** Tempi veri dei fotogrammi dal driver (cpp/frames.c). */
internal object FrameTimes {
    val loaded = try {
        System.loadLibrary("rayneoframes")
        true
    } catch (t: Throwable) {
        Log.w("RayNeoDesk", "tempi dei fotogrammi: $t")
        false
    }

    external fun enable(): Int
    external fun next(): Long
    external fun read(id: Long, out: LongArray): Boolean
}

/** Applica [LateDraw] al renderer: tutto sul thread OpenGL. */
internal class FramePacer(readHz: () -> Float) {
    private class Sent(val id: Long, val plan: Long)

    private val rate = RateWatch(readHz)
    private var late = LateDraw(rate.periodNs)
    private val sent = ArrayDeque<Sent>()
    private val v = LongArray(2)
    private var on = false
    private var logged = 0L

    /** La superficie OpenGL è nuova. */
    fun surfaceChanged() {
        restart()
        val r = if (FrameTimes.loaded) FrameTimes.enable() else -1
        on = r == 0
        status = if (on) "in misura" else "non disponibile ($r)"
        Log.i("RayNeoDesk", "disegno ritardato: $status, schermo a ${rate.hz.roundToInt()} Hz")
    }

    /** Le misure prese a un altro ritmo non valgono più. */
    private fun restart() {
        sent.clear()
        late = LateDraw(rate.periodNs)
    }

    /** Aspetta il momento giusto; ritorna quando si vedrà il fotogramma, 0 = non si sa (come prima). */
    fun begin(): Long {
        if (!on) return 0L
        if (rate.changed(System.nanoTime())) {
            restart()
            Log.i("RayNeoDesk", "disegno ritardato: lo schermo ora va a ${rate.hz.roundToInt()} Hz")
        }
        while (sent.isNotEmpty()) {
            val s = sent.first()
            if (!FrameTimes.read(s.id, v)) {
                sent.removeFirst()
                continue
            }
            if (v[0] <= 0 || v[1] <= 0) {
                // -2 = non ancora; se resta così a lungo è un fotogramma mai mostrato
                if (sent.size > 7) { sent.removeFirst(); continue }
                break
            }
            late.shown(v[0], v[1], s.plan)
            sent.removeFirst()
        }
        val now = System.nanoTime()
        val plan = if (Prefs.lateDraw) late.plan(now) else null
        if (plan != null) {
            var left = plan.wakeNs - now
            if (left > 3 * rate.periodNs) return note(0L)
            while (left > 50_000) {
                LockSupport.parkNanos(left)
                left = plan.wakeNs - System.nanoTime()
            }
        }
        return note(plan?.presentNs ?: 0L)
    }

    private fun note(present: Long): Long {
        FrameTimes.next().let { if (it >= 0) sent.addLast(Sent(it, present)) }
        val now = System.nanoTime()
        if (now - logged > 1_000_000_000L) {
            logged = now
            status = when {
                late.givenUp -> "sospeso: troppi ritardi"
                !Prefs.lateDraw -> "spento"
                present == 0L -> "in misura"
                else -> "posa vista dopo ${(present - now) / 1_000_000} ms, margine ${late.budgetNs / 100_000 / 10f} ms, ritardi ${late.misses}"
            }
        }
        return present
    }

    companion object {
        @Volatile var status = "spento"
            private set
    }
}
