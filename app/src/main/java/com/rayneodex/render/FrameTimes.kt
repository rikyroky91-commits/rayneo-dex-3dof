package com.rayneodex.render

import android.util.Log
import com.rayneodex.Prefs
import java.util.concurrent.locks.LockSupport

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
internal class FramePacer(refreshHz: Float) {
    private class Sent(val id: Long, val plan: Long)

    private val period = (1e9 / refreshHz.coerceIn(24f, 240f)).toLong()
    private var late = LateDraw(period)
    private val sent = ArrayDeque<Sent>()
    private val v = LongArray(2)
    private var on = false
    private var logged = 0L

    /** La superficie OpenGL è nuova. */
    fun surfaceChanged() {
        sent.clear()
        late = LateDraw(period)
        val r = if (FrameTimes.loaded) FrameTimes.enable() else -1
        on = r == 0
        status = if (on) "in misura" else "non disponibile ($r)"
        Log.i("RayNeoDesk", "disegno ritardato: $status")
    }

    /** Aspetta il momento giusto; ritorna quando si vedrà il fotogramma, 0 = non si sa (come prima). */
    fun begin(): Long {
        if (!on) return 0L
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
            if (left > 3 * period) return note(0L)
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
