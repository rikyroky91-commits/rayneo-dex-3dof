package com.rayneodex.desktop

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.rayneodex.shizuku.ShizukuBridge
import java.util.concurrent.Executors

/**
 * Barre del titolo per le finestre del desktop virtuale. Samsung non le disegna su un display virtuale,
 * quindi l'app mette sopra ogni finestra una piccola finestra "overlay" sullo stesso display:
 * trascinala per spostare, maniglia in basso a destra per ridimensionare, pulsanti massimizza e chiudi.
 * Le finestre vere si muovono via Shizuku (resizeTask) al rilascio; durante il trascinamento si vede un contorno.
 */
object DesktopWindows {
    class Win(
        val taskId: Int,
        val mode: Int,
        val type: Int,
        val visible: Boolean,
        val bounds: Rect,
        val pkg: String,
    )

    const val BAR_H = 40
    const val GRIP = 30
    const val TASKBAR_H = 56
    const val MODE_FULLSCREEN = 1
    const val MODE_FREEFORM = 5
    private const val TYPE_STANDARD = 1
    private const val MIN_W = 420
    private const val MIN_H = 300

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "desktop-windows") }

    private var app: Context? = null
    private var displayId = -1
    private var wctx: Context? = null
    private var wm: WindowManager? = null

    @Volatile var windows: List<Win> = emptyList()
        private set
    @Volatile var status = "spento"
        private set

    private val bars = HashMap<Int, TitleBarView>()
    private val grips = HashMap<Int, ResizeGripView>()
    private var outline: OutlineView? = null
    private var topStrip: View? = null
    private var pill: FullscreenPillView? = null
    private val restoreBounds = HashMap<Int, Rect>()
    private val seen = HashSet<Int>()
    private var cascade = 0
    private var dragging = false
    private var running = false

    fun init(context: Context) {
        app = context.applicationContext
    }

    /** Chiamato quando il desktop virtuale è pronto. */
    fun start(id: Int) {
        main.post {
            if (running && displayId == id) return@post
            stopNow()
            val a = app ?: return@post
            val display = a.getSystemService(DisplayManager::class.java).getDisplay(id)
            if (display == null) {
                status = "display $id non trovato"
                return@post
            }
            if (!Settings.canDrawOverlays(a)) {
                status = "manca il permesso \"mostra sopra le altre app\" (riprovo)"
                main.postDelayed({ start(id) }, 1500)
                return@post
            }
            val c = a.createWindowContext(display, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            wctx = c
            wm = c.getSystemService(WindowManager::class.java)
            displayId = id
            running = true
            status = "attivo"
            main.post(poll)
        }
    }

    fun stop() {
        main.post { stopNow() }
    }

    private fun stopNow() {
        running = false
        main.removeCallbacks(poll)
        val w = wm
        if (w != null) {
            for (v in bars.values) safeRemove(w, v)
            for (v in grips.values) safeRemove(w, v)
            outline?.let { safeRemove(w, it) }
            topStrip?.let { safeRemove(w, it) }
            pill?.let { safeRemove(w, it) }
        }
        bars.clear(); grips.clear(); seen.clear(); restoreBounds.clear()
        outline = null; topStrip = null; pill = null
        wm = null; wctx = null
        displayId = -1
        windows = emptyList()
        status = "spento"
    }

    private fun safeRemove(w: WindowManager, v: View) {
        try {
            w.removeViewImmediate(v)
        } catch (_: Throwable) {
        }
    }

    private val poll = object : Runnable {
        override fun run() {
            if (!running) return
            refreshNow()
            main.postDelayed(this, 400)
        }
    }

    /** Aggiorna presto (dopo un clic le finestre possono aver cambiato ordine). */
    fun refreshSoon() {
        main.postDelayed({ refreshNow() }, 200)
    }

    private fun refreshNow() {
        val id = displayId
        if (id < 0) return
        worker.execute {
            val svc = ShizukuBridge.service ?: return@execute
            val text = try {
                svc.listWindows(id)
            } catch (t: Throwable) {
                status = "errore elenco finestre: $t"
                return@execute
            }
            val list = parse(text)
            main.post { apply(list) }
        }
    }

    private fun parse(text: String): List<Win> {
        val out = ArrayList<Win>()
        for (line in text.lineSequence()) {
            val p = line.split('|')
            if (p.size < 6) continue
            val b = p[4].split(',').mapNotNull { it.trim().toIntOrNull() }
            if (b.size != 4) continue
            out += Win(
                taskId = p[0].toIntOrNull() ?: continue,
                mode = p[1].toIntOrNull() ?: 0,
                type = p[2].toIntOrNull() ?: 0,
                visible = p[3] == "1",
                bounds = Rect(b[0], b[1], b[2], b[3]),
                pkg = p[5],
            )
        }
        return out
    }

    /** L'elenco arriva dall'alto (finestra in primo piano) verso il basso. */
    private fun apply(list: List<Win>) {
        windows = list
        if (!running || dragging) return
        val w = wm ?: return
        val c = wctx ?: return

        // Le app nuove su questo display si aprono grandi quanto lo schermo: portale a una finestra normale,
        // a cascata, come fa DeX.
        var resized = false
        for (win in list) {
            if (win.type != TYPE_STANDARD || !seen.add(win.taskId)) continue
            if (win.mode == MODE_FREEFORM && isFullSize(win.bounds)) {
                val k = cascade++ % 6
                applyBounds(win.taskId, Rect(240 + 40 * k, 100 + 40 * k, 1600 + 40 * k, 880 + 40 * k))
                resized = true
            }
        }
        seen.retainAll(list.map { it.taskId }.toSet())
        if (resized) {
            refreshSoon()
            return
        }

        val above = ArrayList<Rect>()
        val keepBars = HashSet<Int>()
        val keepGrips = HashSet<Int>()
        var topStandard: Win? = null
        var first = true

        for (win in list) {
            if (!win.visible || win.type != TYPE_STANDARD || win.bounds.isEmpty) continue
            if (topStandard == null) topStandard = win
            if (win.mode == MODE_FREEFORM) {
                val bar = barRect(win.bounds)
                if (above.none { Rect.intersects(it, bar) }) {
                    keepBars += win.taskId
                    val v = bars.getOrPut(win.taskId) {
                        TitleBarView(c, win.taskId).also { w.addView(it, params(bar)) }
                    }
                    v.update(win.pkg, first, restoreBounds.containsKey(win.taskId))
                    w.updateViewLayout(v, params(bar))
                }
                val grip = gripRect(win.bounds)
                if (above.none { Rect.intersects(it, grip) }) {
                    keepGrips += win.taskId
                    val g = grips.getOrPut(win.taskId) {
                        ResizeGripView(c, win.taskId).also { w.addView(it, params(grip)) }
                    }
                    w.updateViewLayout(g, params(grip))
                }
                above += Rect(win.bounds).apply { top = bar.top }
            } else {
                above += Rect(win.bounds)
            }
            first = false
        }

        for (id in bars.keys.toList()) if (id !in keepBars) bars.remove(id)?.let { safeRemove(w, it) }
        for (id in grips.keys.toList()) if (id !in keepGrips) grips.remove(id)?.let { safeRemove(w, it) }
        for (id in restoreBounds.keys.toList()) if (list.none { it.taskId == id }) restoreBounds.remove(id)

        // App a schermo intero in primo piano: striscia in alto che, al passaggio del mouse, mostra i comandi.
        val fs = topStandard?.takeIf { it.mode == MODE_FULLSCREEN }
        if (fs != null) {
            if (topStrip == null) {
                topStrip = TopStripView(c).also { w.addView(it, params(Rect(0, 0, DesktopSession.WIDTH, 4))) }
            }
            pill?.taskId = fs.taskId
        } else {
            topStrip?.let { safeRemove(w, it) }
            topStrip = null
            hidePill()
        }
    }

    private fun isFullSize(b: Rect) =
        b.width() >= DesktopSession.WIDTH * 0.95f && b.height() >= (DesktopSession.HEIGHT - TASKBAR_H) * 0.85f

    fun barRect(b: Rect): Rect {
        val top = (b.top - BAR_H).coerceAtLeast(0)
        return Rect(b.left, top, b.right, top + BAR_H)
    }

    private fun gripRect(b: Rect) = Rect(b.right - GRIP, b.bottom - GRIP, b.right, b.bottom)

    fun params(r: Rect, touchable: Boolean = true): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(
            r.width(), r.height(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = r.left
            y = r.top
            fitInsetsTypes = 0
            // Sotto 0.8 il sistema non blocca i tocchi che attraversano la finestra.
            if (!touchable) alpha = 0.8f
            title = "RayNeoDesk-overlay"
        }
    }

    fun boundsOf(taskId: Int): Rect? = windows.firstOrNull { it.taskId == taskId }?.bounds?.let { Rect(it) }

    // ------------------------------------------------------------------ azioni

    fun focus(taskId: Int) = worker.execute {
        try {
            ShizukuBridge.service?.focusTask(taskId)
        } catch (_: Throwable) {
        }
    }

    fun beginDrag() {
        dragging = true
    }

    /** Contorno della nuova posizione/dimensione durante il trascinamento. */
    fun showOutline(r: Rect) {
        val w = wm ?: return
        val c = wctx ?: return
        val o = outline ?: OutlineView(c).also {
            outline = it
            w.addView(it, params(r, touchable = false))
        }
        w.updateViewLayout(o, params(r, touchable = false))
    }

    fun endDrag(taskId: Int, target: Rect?) {
        val w = wm
        outline?.let { if (w != null) safeRemove(w, it) }
        outline = null
        if (target != null) applyBounds(taskId, target)
        main.postDelayed({
            dragging = false
            refreshNow()
        }, 250)
    }

    fun clampBounds(r: Rect): Rect {
        val maxBottom = DesktopSession.HEIGHT - TASKBAR_H
        val out = Rect(r)
        if (out.width() < MIN_W) out.right = out.left + MIN_W
        if (out.height() < MIN_H) out.bottom = out.top + MIN_H
        // non più grande dell'area utile (sotto la barra del titolo, sopra la barra di DeX)
        if (out.width() > DesktopSession.WIDTH) out.right = out.left + DesktopSession.WIDTH
        if (out.height() > maxBottom - BAR_H) out.bottom = out.top + (maxBottom - BAR_H)
        // resta dentro lo schermo (così la maniglia si raggiunge sempre)
        if (out.bottom > maxBottom) out.offset(0, -minOf(out.bottom - maxBottom, out.top - BAR_H).coerceAtLeast(0))
        if (out.right > DesktopSession.WIDTH) out.offset(-minOf(out.right - DesktopSession.WIDTH, out.left).coerceAtLeast(0), 0)
        if (out.left < 0) out.offset(-out.left, 0)
        // la barra deve restare raggiungibile
        if (out.top < BAR_H) out.offset(0, BAR_H - out.top)
        if (out.top > maxBottom - BAR_H) out.offset(0, maxBottom - BAR_H - out.top)
        if (out.right < 80) out.offset(80 - out.right, 0)
        if (out.left > DesktopSession.WIDTH - 80) out.offset(DesktopSession.WIDTH - 80 - out.left, 0)
        return out
    }

    private fun applyBounds(taskId: Int, r: Rect) = worker.execute {
        try {
            ShizukuBridge.service?.resizeTask(taskId, r.left, r.top, r.right, r.bottom)
        } catch (_: Throwable) {
        }
    }

    fun toggleMaximize(taskId: Int) {
        val current = boundsOf(taskId) ?: return
        val prev = restoreBounds.remove(taskId)
        if (prev != null) {
            applyBounds(taskId, prev)
        } else {
            restoreBounds[taskId] = current
            applyBounds(taskId, Rect(0, BAR_H, DesktopSession.WIDTH, DesktopSession.HEIGHT - TASKBAR_H))
        }
        refreshSoon()
    }

    fun close(taskId: Int) = worker.execute {
        try {
            ShizukuBridge.service?.removeTask(taskId)
        } catch (_: Throwable) {
        }
        main.postDelayed({ refreshNow() }, 300)
    }

    /** Da schermo intero a finestra. */
    fun makeWindowed(taskId: Int) = worker.execute {
        val svc = ShizukuBridge.service ?: return@execute
        val target = Rect(240, 120, 1680, 900)
        try {
            svc.setTaskWindowingMode(taskId, MODE_FREEFORM)
            svc.resizeTask(taskId, target.left, target.top, target.right, target.bottom)
        } catch (_: Throwable) {
        }
        main.post { hidePill() }
        main.postDelayed({ refreshNow() }, 300)
    }

    fun showPill() {
        val w = wm ?: return
        val c = wctx ?: return
        val fs = windows.firstOrNull { it.visible && it.type == TYPE_STANDARD } ?: return
        if (fs.mode != MODE_FULLSCREEN) return
        val r = Rect(DesktopSession.WIDTH / 2 - 170, 6, DesktopSession.WIDTH / 2 + 170, 6 + BAR_H)
        val p = pill ?: FullscreenPillView(c).also {
            pill = it
            w.addView(it, params(r))
        }
        p.taskId = fs.taskId
        p.update(fs.pkg)
        main.removeCallbacks(autoHidePill)
        main.postDelayed(autoHidePill, 3500)
    }

    fun keepPill() {
        main.removeCallbacks(autoHidePill)
        main.postDelayed(autoHidePill, 3500)
    }

    private val autoHidePill = Runnable { hidePill() }

    fun hidePill() {
        val w = wm
        pill?.let { if (w != null) safeRemove(w, it) }
        pill = null
    }

    /** Sposta subito la barra durante il trascinamento (la finestra vera segue al rilascio). */
    fun moveBar(taskId: Int, bounds: Rect) {
        val w = wm ?: return
        bars[taskId]?.let { w.updateViewLayout(it, params(barRect(bounds))) }
        grips[taskId]?.let { w.updateViewLayout(it, params(gripRect(bounds))) }
    }
}
