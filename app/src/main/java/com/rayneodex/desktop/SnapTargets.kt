package com.rayneodex.desktop

import android.util.Log
import com.rayneodex.Prefs
import com.rayneodex.hands.HandInput
import com.rayneodex.shizuku.ShizukuBridge
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Mira assistita per le mani: il puntatore si aggancia all'icona o al pulsante più vicino e ci resta finché la mano non si
 * sposta davvero. Dove sono lo dice il sistema ([com.rayneodex.shizuku.ScreenTargets]): solo riquadri, mai testi, solo con le
 * mani accese, e non esce dal telefono.
 */
object SnapTargets {
    /** Riquadro cliccabile, in pixel logici. */
    class Box(val l: Float, val t: Float, val r: Float, val b: Float) {
        /** Dove si ferma il puntatore: al centro, ma lungo una riga larga si può scorrere. */
        fun x(px: Float, level: Int = STRONG) = along(px, l, r, level)
        fun y(py: Float, level: Int = STRONG) = along(py, t, b, level)
        /** Leggero: dentro al riquadro il puntatore si muove ancora, a metà velocità. */
        private fun along(p: Float, from: Float, to: Float, level: Int): Float {
            val mid = (from + to) / 2
            if (to - from <= SMALL && level >= STRONG) return mid
            val edge = minOf(12f, (to - from) / 4)
            return (if (to - from <= SMALL) mid + (p - mid) * 0.5f else p).coerceIn(from + edge, to - edge)
        }
        fun far(px: Float, py: Float) = hypot(maxOf(l - px, px - r, 0f), maxOf(t - py, py - b, 0f))
        fun same(o: Box) = l == o.l && t == o.t && r == o.r && b == o.b
    }

    private const val SMALL = 220f
    const val LIGHT = 1
    const val STRONG = 2
    // quanto lontano dal bordo aggancia e quanto trattiene: spento, leggero, forte (il forte tirava via dal punto voluto)
    private val NEAR = floatArrayOf(-1f, 14f, 50f)
    private val HELD = floatArrayOf(-1f, 26f, 70f)
    private val KEEP = floatArrayOf(0f, 18f, 45f)

    @Volatile private var boxes: Map<Int, List<Box>> = emptyMap()
    @Volatile private var thread: Thread? = null
    @Volatile var status = "spenti"
        private set

    fun start() {
        if (thread != null) return
        val t = Thread({ loop() }, "bersagli").apply { isDaemon = true }
        thread = t // prima di partire: il ciclo controlla di essere ancora lui
        t.start()
    }

    fun stop() {
        thread?.interrupt()
        thread = null
        boxes = emptyMap()
        status = "spenti"
    }

    fun at(display: Int, x: Float, y: Float, held: Box?): Box? =
        if (Prefs.snapLevel == 0) null
        else pick((boxes[display] ?: emptyList()) + ScreenButtons.boxes(display) + DesktopWindows.boxes(display), x, y, held, Prefs.snapLevel)

    private fun loop() {
        val me = Thread.currentThread()
        var logged = -1
        try {
            while (thread === me) {
                val t0 = System.nanoTime()
                val display = DesktopSession.activeId
                if (HandInput.inView() && display >= 0 && !Cinema.active) {
                    val a = try {
                        ShizukuBridge.service?.clickTargets(display)
                    } catch (t: Throwable) {
                        status = "errore: ${t.message}"
                        Log.w("RayNeoDesk", "bersagli: ${t.message}")
                        boxes = emptyMap()
                        Thread.sleep(5000)
                        null
                    }
                    if (a != null) {
                        val k = DesktopSession.scale.toFloat()
                        val list = (0 until a.size / 4).map { Box(a[it * 4] / k, a[it * 4 + 1] / k, a[it * 4 + 2] / k, a[it * 4 + 3] / k) }
                        boxes = boxes + (display to list)
                        status = "${list.size} in ${(System.nanoTime() - t0) / 1_000_000} ms"
                        if (list.size != logged) {
                            logged = list.size
                            Log.i("RayNeoDesk", "bersagli sullo schermo $display: $status")
                        }
                    }
                }
                val took = (System.nanoTime() - t0) / 1_000_000
                Thread.sleep(maxOf(200L, took * 3))
            }
        } catch (_: InterruptedException) {
        } finally {
            try { ShizukuBridge.service?.clickTargets(-1) } catch (_: Throwable) {}
        }
    }

    /** Il bersaglio per un puntatore in [x],[y]; [held] = quello a cui è già agganciato, che si lascia meno volentieri. */
    fun pick(list: List<Box>, x: Float, y: Float, held: Box?, level: Int = STRONG): Box? {
        var best: Box? = null
        var bestScore = Float.MAX_VALUE
        for (b in list) {
            val w = b.r - b.l
            val h = b.b - b.t
            if (w < 10f || h < 10f || (w > SMALL && h > SMALL)) continue // troppo grande per aiutare
            val mine = held != null && b.same(held)
            val d = b.far(x, y)
            if (d > if (mine) HELD[level] else NEAR[level]) continue
            val score = d * 3 + hypot(b.x(x) - x, b.y(y) - y) * 0.4f + sqrt(w * h) * 0.1f - if (mine) KEEP[level] else 0f
            if (score < bestScore) { bestScore = score; best = b }
        }
        return best
    }
}
