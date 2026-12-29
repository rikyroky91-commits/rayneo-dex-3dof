package com.rayneodex.desktop

import android.util.Log
import com.rayneodex.Prefs
import com.rayneodex.hands.HandInput
import com.rayneodex.shizuku.ShizukuBridge
import kotlin.math.abs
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
        /** Medio: dentro al riquadro il puntatore si muove ancora, a metà velocità. Morbido: verso il centro il puntatore è attirato, verso il bordo segue sempre più la mano, così uscendo non c'è uno strappo. */
        private fun along(p: Float, from: Float, to: Float, level: Int): Float {
            val mid = (from + to) / 2
            val small = to - from <= SMALL
            if (small && level == STRONG) return mid
            if (level != SOFT) {
                val edge = minOf(12f, (to - from) / 4)
                return (if (small) mid + (p - mid) * 0.5f else p).coerceIn(from + edge, to - edge)
            }
            val edge = minOf(if (small) 6f else 12f, (to - from) / 4)
            val u = (abs(p - mid) / ((to - from) / 2)).coerceAtMost(1f)
            return (if (small) mid + (p - mid) * (PULL + (1 - PULL) * u * u) else p).coerceIn(from + edge, to - edge)
        }
        fun far(px: Float, py: Float) = hypot(maxOf(l - px, px - r, 0f), maxOf(t - py, py - b, 0f))
        fun same(o: Box) = l == o.l && t == o.t && r == o.r && b == o.b
    }

    private const val SMALL = 220f
    /** Di serie. È l'aggancio di prima del 2026-12-29, rimesso su richiesta dell'utente insieme alla mira con la testa. */
    const val MEDIUM = 1
    const val STRONG = 2
    /** Quello provato il 2026-12-29: trattiene poco, e mai in movimento. */
    const val SOFT = 3
    /** Al posto del [MEDIUM] quando mira la testa: 14 px sono 0,3 gradi, e nella prova del 2026-12-29 il puntatore era agganciato solo un quarto del tempo. Dentro ci si muove come col medio. */
    const val HEAD = 4
    // quanto lontano dal bordo aggancia e quanto trattiene: spento, medio, forte (il forte tirava via dal punto voluto), morbido, testa
    private val NEAR = floatArrayOf(-1f, 14f, 50f, 14f, 44f)
    private val HELD = floatArrayOf(-1f, 26f, 70f, 20f, 60f)
    private val KEEP = floatArrayOf(0f, 18f, 45f, 8f, 30f)
    private const val PULL = 0.6f
    // gradi al secondo della mano: sotto trattiene, sopra lascia andare (chi si sposta davvero va a 15-40)
    private const val STILL = 8f
    private const val GOING = 20f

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

    fun at(display: Int, x: Float, y: Float, held: Box?, speed: Float = 0f, level: Int = Prefs.snapLevel): Box? =
        if (Prefs.snapLevel == 0) null
        else pick((boxes[display] ?: emptyList()) + ScreenButtons.boxes(display) + DesktopWindows.boxes(display), x, y, held, level, speed)

    private fun loop() {
        val me = Thread.currentThread()
        var logged = -1
        try {
            while (thread === me) {
                val t0 = System.nanoTime()
                val cinema = Cinema.active && Cinema.onGlasses
                val display = if (cinema) Cinema.displayId else DesktopSession.activeId
                if (HandInput.inView() && display >= 0 && (cinema || !Cinema.active)) {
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
                        val k = if (cinema) 1f else DesktopSession.scale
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

    /** Il bersaglio per un puntatore in [x],[y]; [held] = quello a cui è già agganciato, che si lascia meno volentieri; col
     *  [SOFT] solo a mano quasi ferma: [speed] = gradi al secondo. */
    fun pick(list: List<Box>, x: Float, y: Float, held: Box?, level: Int = STRONG, speed: Float = 0f): Box? {
        // in viaggio non si aggancia niente: attraversando le icone il puntatore veniva tirato da una all'altra
        if (level == SOFT && speed > GOING) return null
        val hold = if (level == SOFT) ((GOING - speed) / (GOING - STILL)).coerceIn(0f, 1f) else 1f
        var best: Box? = null
        var bestScore = Float.MAX_VALUE
        for (b in list) {
            val w = b.r - b.l
            val h = b.b - b.t
            if (w < 10f || h < 10f || (w > SMALL && h > SMALL)) continue // troppo grande per aiutare
            val mine = held != null && b.same(held)
            val d = b.far(x, y)
            if (d > NEAR[level] + if (mine) (HELD[level] - NEAR[level]) * hold else 0f) continue
            val score = d * 3 + hypot(b.x(x) - x, b.y(y) - y) * 0.4f + sqrt(w * h) * 0.1f - if (mine) KEEP[level] * hold else 0f
            if (score < bestScore) { bestScore = score; best = b }
        }
        return best
    }
}
