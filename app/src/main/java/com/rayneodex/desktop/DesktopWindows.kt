package com.rayneodex.desktop

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.rayneodex.IDesktopService
import com.rayneodex.shizuku.PcAct
import com.rayneodex.shizuku.ShizukuBridge
import com.rayneodex.ui.Phone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt

private const val EDGE_OUT = 10 // fuori dalla finestra
private const val EDGE_IN = 5 // dentro la finestra
private const val CORNER = 28
private const val TYPE_STANDARD = 1
private const val TYPE_HOME = 2
private const val TYPE_RECENTS = 3
private const val MIN_W = 420
private const val MIN_H = 300
private const val SNAP_EDGE = 8 // distanza dal bordo dello schermo che fa scattare l'aggancio
private const val SNAP_NONE = 0
private const val SNAP_MAX = 1
private const val SNAP_LEFT = 2
private const val SNAP_RIGHT = 3
private const val SNAP_TL = 4
private const val SNAP_TR = 5
private const val SNAP_BL = 6
private const val SNAP_BR = 7

/**
 * Gestione delle finestre del desktop virtuale, come su Windows. Samsung non disegna la barra del titolo su un
 * display virtuale, quindi l'app mette sopra ogni finestra delle piccole finestre "overlay" sullo stesso display:
 * - barra del titolo: trascina per spostare, doppio clic = massimizza, pulsanti riduci a icona / massimizza / chiudi;
 * - bordi e angoli su tutti i lati per ridimensionare (i bordi in comune con una finestra affiancata si muovono insieme);
 * - trascinando la barra contro un bordo dello schermo la finestra si aggancia: sinistra/destra = metà, angoli = quarti,
 *   in alto = massimizza; agganciata a metà, l'altra metà viene riempita dalla finestra successiva;
 * - [tileAll] affianca tutte le finestre aperte.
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
        /** Schermata in primo piano, quando si sa. */
        val top: String = "",
    )

    const val BAR_H = 40
    /** La barra di DeX è alta 56 pixel veri a qualsiasi densità: in 4K è la metà, in misure logiche. Quella dell'app si stringe solo in 4K. */
    val TASKBAR_H get() = if (Phone.dex || DesktopSession.scale >= 2f) DesktopSession.logical(56) else 56
    const val MODE_FULLSCREEN = 1
    const val MODE_FREEFORM = 5

    // bordi per ridimensionare
    const val EDGE_L = 1
    const val EDGE_T = 2
    const val EDGE_R = 4
    const val EDGE_B = 8

    private val queue = CommandFirst("desktop-windows")
    /** Comandi alle finestre, nell'ordine in cui arrivano e prima di ogni lettura in attesa. */
    internal val worker = java.util.concurrent.Executor { queue.command(it) }
    /** Letture periodiche: aspettano che non ci siano comandi. */
    internal val reader = java.util.concurrent.Executor { queue.read(it) }
    private var app: Context? = null
    private val screens = ConcurrentHashMap<Int, ScreenWindows>()

    /** Finestre di tutti gli schermi. */
    val windows: List<Win> get() = screens.values.flatMap { it.windows }
    val status: String get() = screens.entries.joinToString { "${it.key}: ${it.value.status}" }.ifEmpty { "spento" }

    internal val context get() = app

    fun init(context: Context) {
        app = context.applicationContext
    }

    /** Chiamato quando uno schermo virtuale è pronto. */
    fun start(id: Int) {
        val a = app ?: return
        screens.getOrPut(id) { ScreenWindows(a) }.start(id)
    }

    fun stop(id: Int) {
        screens.remove(id)?.stop()
        Desk.forget(id)
        ScreenButtons.forget(id)
    }

    fun stop() {
        for (id in screens.keys.toList()) stop(id)
    }

    /** Vero se su quello schermo c'è davanti un'app a schermo intero: restano spenti gli altri, come al cinema. */
    fun isFullscreen(id: Int) = screens[id]?.fullscreen == true

    /**
     * Android sta nascondendo le finestre sovrapposte delle app, su tutti gli schermi: lo chiedono «Apri con», le Impostazioni, le
     * finestre dei permessi e il blocco schermo. Senza ripiego spariva ogni barra, e con lei il modo di chiudere quella finestra
     * (2026-12-22). Finché dura le disegna il servizio e i clic arrivano alle stesse viste da [InputSender]. Stanno
     * attorno alle finestre (solo la maniglia in basso a destra ne copre l'angolo), mai sopra a testi e pulsanti da confermare.
     */
    @Volatile var concealed = false
        private set
    private var checkedAt = 0L

    /** Dal thread [worker]. */
    internal fun checkConcealed(svc: IDesktopService) {
        val now = SystemClock.uptimeMillis()
        if (now - checkedAt < 600) return
        val hidden = if (screens.values.none { it.hasOverlays }) false else try {
            svc.exec("dumpsys window ${ScreenWindows.TITLE} | grep -m1 mIsForceHiddenNonSystemOverlayWindow=true").contains("=true")
        } catch (_: Throwable) {
            return
        }
        checkedAt = SystemClock.uptimeMillis()
        if (hidden == concealed) return
        concealed = hidden
        Log.i("RayNeoDesk", if (hidden) "barre nascoste da Android: le disegna il servizio" else "barre di nuovo dell'app")
        screens.values.forEach { it.syncSoon() }
    }

    /** Mouse o dito sulle barre disegnate dal servizio, in misure logiche. Vero = evento già usato, al desktop non va. */
    fun take(id: Int, action: Int, x: Float, y: Float, downTime: Long): Boolean = screens[id]?.take(action, x, y, downTime) ?: false

    /** Sulla barra del titolo di una finestra: lì si sposta, non si scorre. */
    fun onBar(id: Int, x: Float, y: Float) = screens[id]?.let { s -> s.windows.any { it.visible && s.barRect(it.bounds).contains(x.toInt(), y.toInt()) } } ?: false

    /** Pulsanti delle barre, per la mira assistita delle mani. */
    fun boxes(id: Int): List<SnapTargets.Box> = screens[id]?.boxes ?: emptyList()

    /** Per la barra della scrivania (telefoni senza DeX): le app aperte su uno schermo, anche ridotte a icona. */
    fun tasks(id: Int) = screens[id]?.windows?.filter { it.type == TYPE_STANDARD && it.pkg.isNotEmpty() } ?: emptyList()
    fun minimize(id: Int, taskId: Int) { screens[id]?.minimize(taskId) }
    fun raise(id: Int, taskId: Int) {
        worker.execute { try { ShizukuBridge.service?.focusTask(taskId) } catch (_: Throwable) {} }
        refreshSoon()
    }
    fun showDesktop(id: Int) {
        for (t in tasks(id)) if (t.visible) minimize(id, t.taskId)
    }

    fun setPaused(pause: Boolean) = screens.values.forEach { it.setPaused(pause) }
    fun refreshSoon() = screens.values.forEach { it.refreshSoon() }

    /** Finestra appena arrivata dal telefono. */
    fun settle(id: Int, taskId: Int) {
        screens[id]?.settle(taskId)
    }

    /** La finestra più in alto sullo schermo col cursore, o su un altro schermo se lì non ce n'è. */
    fun topTask(): Int? {
        fun top(s: ScreenWindows?) = s?.windows?.firstOrNull { it.visible && it.type == 1 }?.taskId
        return top(screens[DesktopSession.activeId]) ?: screens.values.firstNotNullOfOrNull { top(it) }
    }

    /** Display virtuale su cui si trova la finestra [taskId], o -1 se non trovata. */
    fun displayOf(taskId: Int): Int =
        screens.entries.firstOrNull { (_, s) -> s.windows.any { it.taskId == taskId } }?.key ?: -1

    /** Affianca le finestre dello schermo in cui si trova il cursore. */
    fun tileAll() {
        screens[DesktopSession.activeId]?.tileAll()
    }

    /** Una finestra presa dalla barra del titolo: trascinandola si può passare allo schermo accanto. */
    @Volatile var carrying = false
        internal set

    internal fun on(displayId: Int) = screens[displayId]

    /** Scorciatoie della tastiera vera, sullo schermo in cui si scrive. */
    fun shortcut(a: PcAct) {
        val id = PcControl.typingId
        val s = screens[id] ?: return
        val here = DesktopSession.screens.firstOrNull { it.displayId == id } ?: return
        when (a) {
            PcAct.SNAP_LEFT, PcAct.SNAP_RIGHT, PcAct.SNAP_UP, PcAct.SNAP_DOWN -> s.snapBy(a.ordinal - PcAct.SNAP_LEFT.ordinal)
            PcAct.MOVE_LEFT, PcAct.MOVE_RIGHT, PcAct.MOVE_UP, PcAct.MOVE_DOWN ->
                beside(here, a.ordinal - PcAct.MOVE_LEFT.ordinal)?.let { s.sendTop(it) }
            PcAct.GO_LEFT, PcAct.GO_RIGHT, PcAct.GO_UP, PcAct.GO_DOWN ->
                beside(here, a.ordinal - PcAct.GO_LEFT.ordinal)?.let { go(it) }
            PcAct.SWITCH_NEXT, PcAct.SWITCH_PREV -> Switcher.step(s, if (a == PcAct.SWITCH_NEXT) 1 else -1)
            PcAct.SWITCH_DONE -> Switcher.finish(true)
            PcAct.SWITCH_CANCEL -> Switcher.finish(false)
            PcAct.CLOSE -> act(Act.CLOSE, s)
            PcAct.FULLSCREEN -> act(Act.FULLSCREEN, s)
            PcAct.DESKTOP -> s.toggleDesktop()
            PcAct.RECENTS -> DesktopSession.key(android.view.KeyEvent.KEYCODE_APP_SWITCH)
            PcAct.FILES -> app?.let { c ->
                FILES.firstNotNullOfOrNull { c.packageManager.getLaunchIntentForPackage(it)?.component }?.let { DesktopSession.launch(it.flattenToString()) }
            }
            else -> Unit
        }
    }

    private fun beside(from: DesktopSession.Screen, way: Int) =
        DesktopSession.neighbor(from, if (way == 0) -1 else if (way == 1) 1 else 0, if (way == 2) 1 else if (way == 3) -1 else 0)

    /** Puntatore e tastiera su quello schermo. */
    internal fun go(to: DesktopSession.Screen) {
        Cursor.place(to, DesktopSession.WIDTH / 2f, DesktopSession.HEIGHT / 2f)
        InputSender.hover()
        PcControl.aim()
    }

    private val FILES = listOf("com.sec.android.app.myfiles", "com.google.android.apps.nbu.files", "com.google.android.documentsui", "com.android.documentsui")

    /** Comandi sulla finestra in uso, per chi non può centrare i pulsanti piccoli della barra del titolo. */
    enum class Act { MAXIMIZE, MINIMIZE, FULLSCREEN, NEXT, CLOSE }

    fun act(a: Act) {
        act(a, screens[DesktopSession.activeId] ?: return)
    }

    private fun act(a: Act, s: ScreenWindows) {
        val w = s.windows.firstOrNull { it.visible && it.type == 1 } ?: return
        val full = w.mode == MODE_FULLSCREEN
        when (a) {
            Act.MAXIMIZE -> if (full) s.makeWindowed(w.taskId) else s.toggleMaximize(w.taskId)
            Act.MINIMIZE -> s.minimize(w.taskId)
            Act.FULLSCREEN -> if (full) s.makeWindowed(w.taskId) else s.makeFullscreen(w.taskId)
            Act.NEXT -> s.toNextScreen(w.taskId)
            Act.CLOSE -> s.close(w.taskId)
        }
    }
}

/** Le finestre di un singolo schermo virtuale. */
class ScreenWindows(private val app: Context) {
    private val W get() = DesktopSession.WIDTH
    private val H get() = DesktopSession.HEIGHT
    private val workBottom get() = H - DesktopWindows.TASKBAR_H

    private val main = Handler(Looper.getMainLooper())
    private val worker = DesktopWindows.worker

    var displayId = -1
        private set
    private var wctx: Context? = null
    private var wm: WindowManager? = null

    @Volatile var windows: List<DesktopWindows.Win> = emptyList()
        private set
    @Volatile var status = "spento"
        private set
    @Volatile var fullscreen = false
        private set

    private class Placed(val view: View, val rect: Rect)

    /** chiave = taskId * 16 + bordo (0 = barra del titolo) */
    private val overlays = HashMap<Int, Placed>()
    private var outline: OutlineView? = null
    private var topStrip: View? = null
    private var pill: FullscreenPillView? = null

    /** Dimensione "normale" delle finestre agganciate o massimizzate, per ripristinarle. */
    private val restoreBounds = HashMap<Int, Rect>()
    private val seen = HashSet<Int>()
    private var cascade = 0
    private var running = false
    private var paused = false
    private var pendingStartId = -1
    private var settleUntil = 0L

    private val retryStart = Runnable {
        val id = pendingStartId
        if (id >= 0) start(id)
    }

    // ------------------------------------------------------------------ ciclo di vita

    /** Mette in pausa il polling quando il desktop non è visibile (es. modalità cinema sugli occhiali). */
    fun setPaused(pause: Boolean) {
        main.post {
            if (paused == pause) return@post
            paused = pause
            if (!running) return@post
            main.removeCallbacks(poll)
            if (!paused) main.post(poll)
        }
    }

    /** Chiamato quando il desktop virtuale è pronto. */
    fun start(id: Int) {
        main.post {
            if (running && displayId == id) return@post
            stopNow()
            val a = app
            val display = a.getSystemService(DisplayManager::class.java).getDisplay(id)
            if (display == null) {
                status = "display $id non trovato"
                return@post
            }
            if (!Settings.canDrawOverlays(a)) {
                status = "manca il permesso \"mostra sopra le altre app\" (riprovo)"
                pendingStartId = id
                main.removeCallbacks(retryStart)
                main.postDelayed(retryStart, 1500)
                return@post
            }
            pendingStartId = -1
            val c = a.createWindowContext(display, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            wctx = c
            wm = c.getSystemService(WindowManager::class.java)
            displayId = id
            running = true
            status = "attivo"
            if (!paused) main.post(poll)
        }
    }

    fun stop() {
        main.post { stopNow() }
    }

    private fun stopNow() {
        running = false
        paused = false
        pendingStartId = -1
        if (drag != null) DesktopWindows.carrying = false
        drag = null
        main.removeCallbacks(poll)
        main.removeCallbacks(retryStart)
        main.removeCallbacks(autoHidePill)
        val w = wm
        if (w != null) {
            for (p in overlays.values) safeRemove(w, p.view)
            outline?.let { safeRemove(w, it) }
            topStrip?.let { safeRemove(w, it) }
            pill?.let { safeRemove(w, it) }
            switcher?.let { safeRemove(w, it) }
        }
        switcher = null
        overlays.clear(); seen.clear(); restoreBounds.clear()
        outline = null; topStrip = null; pill = null; outlineAt = null
        wm = null; wctx = null
        syncLayers()
        displayId = -1
        windows = emptyList()
        fullscreen = false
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
            if (!running || paused) return
            refreshNow()
            val gamingElsewhere = (Cinema.inPlace && Cinema.displayId != displayId) ||
                ((PcControl.gaming || GameLook.active) && DesktopSession.activeId != displayId)
            main.postDelayed(this, if (gamingElsewhere) 2000L else 400L)
        }
    }

    /** Aggiorna presto (dopo un clic le finestre possono aver cambiato ordine). */
    fun refreshSoon() {
        main.postDelayed({ refreshNow() }, 200)
    }

    private var reads = 0
    /** Una lettura è già in coda: con 5 schermi se ne accumulavano, e agganciare una finestra ci metteva 13 secondi (2026-12-22). */
    private val waiting = java.util.concurrent.atomic.AtomicBoolean()

    private fun refreshNow() {
        val id = displayId
        if (id < 0 || !waiting.compareAndSet(false, true)) return
        DesktopWindows.reader.execute {
            waiting.set(false)
            val svc = ShizukuBridge.service ?: return@execute
            val text = try {
                svc.listWindows(id)
            } catch (t: Throwable) {
                status = "errore elenco finestre: $t"
                return@execute
            }
            val list = parse(text)
            DesktopWindows.checkConcealed(svc)
            main.post { apply(list) }
            // non a ogni lettura: per sapere chi nasconde le barre serve un elenco lungo
            PageJump.check(svc, id, list)
            if (++reads % 2 == 0) VideoWatch.check(svc, id, list)
        }
    }

    private fun parse(text: String): List<DesktopWindows.Win> {
        val out = ArrayList<DesktopWindows.Win>()
        for (line in text.lineSequence()) {
            val p = line.split('|')
            if (p.size < 6) continue
            val b = p[4].split(',').mapNotNull { it.trim().toIntOrNull()?.let(DesktopSession::logical) }
            if (b.size != 4) continue
            out += DesktopWindows.Win(
                taskId = p[0].toIntOrNull() ?: continue,
                mode = p[1].toIntOrNull() ?: 0,
                type = if (Desk.isDesk(p[5].trim())) TYPE_HOME else p[2].toIntOrNull() ?: 0,
                visible = p[3] == "1",
                bounds = Rect(b[0], b[1], b[2], b[3]),
                pkg = p[5],
                top = p.getOrElse(6) { "" }.trim(),
            )
        }
        return out
    }

    private fun isWindow(w: DesktopWindows.Win) = w.visible && w.type == TYPE_STANDARD && w.mode == DesktopWindows.MODE_FREEFORM && !w.bounds.isEmpty

    // ------------------------------------------------------------------ disegno delle barre

    /** L'elenco arriva dall'alto (finestra in primo piano) verso il basso. */
    private fun apply(list: List<DesktopWindows.Win>) {
        windows = list
        if (running) bringBack(list)
        if (running) Desk.check(displayId, list.any { Desk.isDesk(it.pkg.trim()) })
        if (!running || drag != null || SystemClock.uptimeMillis() < settleUntil) return
        val w = wm ?: return
        val c = wctx ?: return

        // Le app nuove su questo display si aprono grandi quanto lo schermo: portale a una finestra normale,
        // a cascata, come fa DeX.
        var resized = false
        for (win in list) {
            if (win.type != TYPE_STANDARD || !seen.add(win.taskId)) continue
            if (win.mode != DesktopWindows.MODE_FREEFORM) continue
            val b = win.bounds
            if (isFullSize(b)) {
                applyBounds(win.taskId, cascadeRect())
                resized = true
            } else if (b.left < 0 || b.right > W || b.top < DesktopWindows.BAR_H || b.bottom > workBottom) {
                // arriva dal telefono (es. verticale) o esce dallo schermo: dentro lo schermo, o a cascata se non ci sta
                val fits = b.width() <= W && b.height() <= workBottom - DesktopWindows.BAR_H
                applyBounds(win.taskId, if (fits) clampBounds(b) else cascadeRect())
                resized = true
            }
        }
        seen.retainAll(list.map { it.taskId }.toSet())
        if (resized) {
            refreshSoon()
            return
        }

        val above = ArrayList<Rect>()
        val keep = HashSet<Int>()
        var topStandard: DesktopWindows.Win? = null
        var first = true

        for (win in list) {
            if (!win.visible || win.type != TYPE_STANDARD || win.bounds.isEmpty) continue
            if (topStandard == null) topStandard = win
            if (win.mode == DesktopWindows.MODE_FREEFORM) {
                val bar = barRect(win.bounds)
                if (above.none { Rect.intersects(it, bar) }) {
                    val k = key(win.taskId, 0)
                    keep += k
                    val v = place(w, k, bar) { TitleBarView(c, this, win.taskId) } as? TitleBarView
                    v?.update(win.pkg, first, win.bounds == maxRect())
                }
                for ((mask, r) in edgeRects(win.bounds)) {
                    if (above.any { Rect.intersects(it, r) }) continue
                    val k = key(win.taskId, mask)
                    keep += k
                    place(w, k, r) { ResizeEdgeView(c, this, win.taskId, mask) }
                }
                above += Rect(win.bounds).apply { top = bar.top }
            } else {
                above += Rect(win.bounds)
            }
            first = false
        }

        for (k in overlays.keys.toList()) if (k !in keep) overlays.remove(k)?.let { safeRemove(w, it.view) }
        for (id in restoreBounds.keys.toList()) if (list.none { it.taskId == id }) restoreBounds.remove(id)

        // App a schermo intero in primo piano: striscia in alto che, al passaggio del mouse, mostra i comandi.
        val fs = topStandard?.takeIf { it.mode == DesktopWindows.MODE_FULLSCREEN }
        if (fs != null) {
            if (topStrip == null) {
                val strip = TopStripView(c, this)
                if (safeAdd(w, strip, params(Rect(0, 0, W, 4)))) topStrip = strip
            }
            pill?.taskId = fs.taskId
        } else {
            topStrip?.let { safeRemove(w, it) }
            topStrip = null
            hidePill()
        }
        val recents = list.any { it.visible && it.type == TYPE_RECENTS }
        // senza finestre libere ogni app è a schermo intero: gli altri schermi restano accesi
        fullscreen = fs != null && !recents && !Desk.needsReboot
        if (displayId == PcControl.typingId) PcControl.gameKeys(fullscreen && fs != null && VideoWatch.isGame(fs.pkg.trim()))
        syncLayers()
        ScreenButtons.update(displayId, fs == null || recents, recents)
    }

    private fun key(taskId: Int, mask: Int) = taskId * 16 + mask

    private fun safeAdd(w: WindowManager, v: View, lp: WindowManager.LayoutParams): Boolean {
        return try {
            w.addView(v, lp)
            true
        } catch (t: Throwable) {
            status = "overlay non aggiunto: ${t.message ?: t.javaClass.simpleName}"
            false
        }
    }

    private fun safeUpdate(w: WindowManager, v: View, lp: WindowManager.LayoutParams) {
        try {
            w.updateViewLayout(v, lp)
        } catch (_: Throwable) {
        }
    }

    private fun place(w: WindowManager, k: Int, r: Rect, make: () -> View): View? {
        val p = overlays[k]
        if (p == null) {
            val v = make()
            if (!safeAdd(w, v, params(r))) return null
            overlays[k] = Placed(v, Rect(r))
            return v
        }
        if (p.rect != r) {
            safeUpdate(w, p.view, params(r))
            p.rect.set(r)
        }
        return p.view
    }

    /** Sposta subito barra e bordi durante il trascinamento (la finestra vera segue al rilascio). */
    private fun moveOverlays(taskId: Int, bounds: Rect) {
        val w = wm ?: return
        val all = listOf(0 to barRect(bounds)) + edgeRects(bounds)
        for ((mask, r) in all) {
            val p = overlays[key(taskId, mask)] ?: continue
            if (p.rect == r) continue
            safeUpdate(w, p.view, params(r))
            p.rect.set(r)
        }
    }

    private fun isFullSize(b: Rect) = b.width() >= W * 0.95f && b.height() >= workBottom * 0.85f

    private fun cascadeRect(): Rect {
        val k = cascade++ % 6
        return Rect(W / 8 + 40 * k, 100 + 40 * k, W * 5 / 6 + 40 * k, H - 200 + 40 * k)
    }

    fun barRect(b: Rect): Rect {
        val top = (b.top - DesktopWindows.BAR_H).coerceAtLeast(0)
        return Rect(b.left, top, b.right, top + DesktopWindows.BAR_H)
    }

    /** Bordi e angoli attorno alla finestra (barra del titolo compresa). */
    private fun edgeRects(b: Rect): List<Pair<Int, Rect>> {
        val l = b.left
        val r = b.right
        val t = barRect(b).top
        val bt = b.bottom
        val o = EDGE_OUT
        val i = EDGE_IN
        val c = CORNER
        return listOf(
            DesktopWindows.EDGE_L to Rect(l - o, t + c, l + i, bt - c),
            DesktopWindows.EDGE_R to Rect(r - i, t + c, r + o, bt - c),
            DesktopWindows.EDGE_B to Rect(l + c, bt - i, r - c, bt + o),
            DesktopWindows.EDGE_T to Rect(l + c, t - o, r - c, t + 3),
            (DesktopWindows.EDGE_L or DesktopWindows.EDGE_B) to Rect(l - o, bt - c, l + c, bt + o),
            (DesktopWindows.EDGE_R or DesktopWindows.EDGE_B) to Rect(r - c, bt - c, r + o, bt + o),
            // angoli in alto piccoli, per non coprire i pulsanti della barra
            (DesktopWindows.EDGE_L or DesktopWindows.EDGE_T) to Rect(l - o, t - o, l + 6, t + 6),
            (DesktopWindows.EDGE_R or DesktopWindows.EDGE_T) to Rect(r - 6, t - o, r + o, t + 6),
        )
    }

    fun params(r: Rect, touchable: Boolean = true): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(
            DesktopSession.span(r.width()), DesktopSession.span(r.height()),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = DesktopSession.px(r.left)
            y = DesktopSession.px(r.top)
            fitInsetsTypes = 0
            // Sotto 0.8 il sistema non blocca i tocchi che attraversano la finestra.
            if (!touchable) alpha = 0.8f
            title = TITLE
        }
    }

    fun boundsOf(taskId: Int): Rect? = windows.firstOrNull { it.taskId == taskId }?.bounds?.let { Rect(it) }

    // ------------------------------------------------------------------ barre disegnate dal servizio

    companion object {
        const val TITLE = "RayNeoDesk-overlay"
        private const val KEY_STRIP = -1
        private const val KEY_PILL = -2
        private const val KEY_SWITCHER = -3
        private const val KEY_OUTLINE = -10 // e i tre successivi, in giù
    }

    private class Sprite(val rect: Rect, val look: String, val image: Bitmap)
    private class Spot(val rect: Rect, val view: DeskView)

    @Volatile internal var hasOverlays = false
        private set
    @Volatile var boxes: List<SnapTargets.Box> = emptyList()
        private set
    /** Dove si clicca, da chi sta sopra a chi sta sotto; vuoto se le barre le mostra Android. */
    @Volatile private var spots: List<Spot> = emptyList()
    private var outlineAt: Rect? = null
    private val sprites = HashMap<Int, Sprite>()
    private val outlinePixel by lazy { Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(120, 180, 255)) } }

    fun syncSoon() {
        main.post { syncLayers() }
    }

    /** Porta al servizio le barre com'erano sulle finestre dell'app, o le toglie. Solo dal thread principale. */
    private fun syncLayers() {
        val id = displayId
        if (id < 0) return
        val all = ArrayList<Triple<Int, Rect, DeskView>>()
        switcher?.let { all += Triple(KEY_SWITCHER, switcherAt, it) }
        pill?.let { all += Triple(KEY_PILL, pillRect(), it) }
        topStrip?.let { all += Triple(KEY_STRIP, Rect(0, 0, W, 4), it as DeskView) }
        // bordi prima delle barre: sono piccoli e stanno sopra
        for ((k, p) in overlays.entries.sortedBy { if (it.key % 16 == 0) 1 else 0 }) all += Triple(k, p.rect, p.view as DeskView)
        hasOverlays = all.isNotEmpty()
        val on = DesktopWindows.concealed && running
        for ((_, r, v) in all) if (on) v.fit(r.width(), r.height())
        boxes = all.filter { it.third.width > 0 }.flatMap { (_, r, v) ->
            v.targets().map { SnapTargets.Box((r.left + it.left).toFloat(), (r.top + it.top).toFloat(), (r.left + it.right).toFloat(), (r.top + it.bottom).toFloat()) }
        }
        if (!on) {
            spots = emptyList()
            if (sprites.isEmpty()) return
            sprites.clear()
        } else {
            spots = all.map { Spot(Rect(it.second), it.third) }
            val keep = HashSet<Int>()
            for ((key, r, v) in all) {
                if (!v.seen || r.isEmpty) continue
                keep += key
                val old = sprites[key]
                val look = "${v.look}|${r.width()}x${r.height()}"
                sprites[key] = Sprite(Rect(r), look, if (old?.look == look) old.image else v.shot(r.width(), r.height()))
            }
            outlineAt?.let { o ->
                val t = 4
                listOf(
                    Rect(o.left, o.top, o.right, o.top + t), Rect(o.left, o.bottom - t, o.right, o.bottom),
                    Rect(o.left, o.top + t, o.left + t, o.bottom - t), Rect(o.right - t, o.top + t, o.right, o.bottom - t),
                ).forEachIndexed { i, r -> if (!r.isEmpty) { keep += KEY_OUTLINE - i; sprites[KEY_OUTLINE - i] = Sprite(r, "", outlinePixel) } }
            }
            sprites.keys.retainAll(keep)
        }
        val now = HashMap(sprites)
        wanted = now
        if (sending.compareAndSet(false, true)) worker.execute {
            sending.set(false)
            send(id, wanted)
        }
    }

    @Volatile private var wanted: Map<Int, Sprite> = emptyMap()
    private val sending = AtomicBoolean(false)
    /** Quello che il servizio mostra già: si rimanda solo ciò che cambia. */
    private var sent: Map<Int, Sprite> = emptyMap()

    private fun send(id: Int, list: Map<Int, Sprite>) {
        val svc = ShizukuBridge.service ?: return
        val keys = list.keys.toList()
        val r = try {
            svc.showBars(
                id, keys.toIntArray(),
                keys.flatMap { list.getValue(it).rect.let { r -> listOf(DesktopSession.px(r.left), DesktopSession.px(r.top), DesktopSession.span(r.width()), DesktopSession.span(r.height())) } }.toIntArray(),
                Array(keys.size) { i -> list.getValue(keys[i]).image.takeIf { it !== sent[keys[i]]?.image } },
            )
        } catch (t: Throwable) { "errore: $t" }
        if (r == "ok") { sent = list; return }
        // servizio ripartito: la prossima volta si rimanda tutto
        sent = emptyMap()
        Log.w("RayNeoDesk", "barre delle finestre: $r")
    }

    private var held: Spot? = null
    private var hovered: DeskView? = null

    /** Solo dal thread di [InputSender]; le viste lavorano sul principale. */
    fun take(action: Int, x: Float, y: Float, downTime: Long): Boolean {
        val now = spots
        if (now.isEmpty() && held == null && hovered == null) return false
        val at = now.firstOrNull { it.rect.contains(x.toInt(), y.toInt()) }
        when (action) {
            MotionEvent.ACTION_HOVER_MOVE -> {
                val old = hovered
                if (old !== at?.view) old?.let { pass(it, null, MotionEvent.ACTION_HOVER_EXIT, x, y, 0L) }
                if (at != null) pass(at.view, at.rect, if (old === at.view) action else MotionEvent.ACTION_HOVER_ENTER, x, y, 0L)
                hovered = at?.view
                return at != null
            }
            MotionEvent.ACTION_DOWN -> {
                held = at ?: return false
                pass(at.view, at.rect, action, x, y, downTime)
                return true
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val h = held ?: return false
                pass(h.view, h.rect, action, x, y, downTime)
                if (action != MotionEvent.ACTION_MOVE) held = null
                return true
            }
            // rotella: sulla barra non fa niente
            MotionEvent.ACTION_SCROLL -> return at != null
            else -> return held != null
        }
    }

    private fun pass(v: DeskView, r: Rect?, action: Int, x: Float, y: Float, downTime: Long) {
        main.post {
            val k = DesktopSession.scale
            val e = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x * k, y * k, 0)
            if (r != null) e.offsetLocation(-r.left.toFloat() * k, -r.top.toFloat() * k)
            if (action == MotionEvent.ACTION_HOVER_MOVE || action == MotionEvent.ACTION_HOVER_ENTER || action == MotionEvent.ACTION_HOVER_EXIT) v.onHoverEvent(e)
            else v.onTouchEvent(e)
            e.recycle()
            syncLayers()
        }
    }

    // ------------------------------------------------------------------ aree di aggancio

    /** Area massimizzata: tutto lo schermo tranne la barra del titolo e la barra di DeX. */
    fun maxRect() = Rect(0, DesktopWindows.BAR_H, W, workBottom)

    private fun snapRect(snap: Int): Rect {
        val midX = W / 2
        val midY = workBottom / 2
        return when (snap) {
            SNAP_LEFT -> Rect(0, DesktopWindows.BAR_H, midX, workBottom)
            SNAP_RIGHT -> Rect(midX, DesktopWindows.BAR_H, W, workBottom)
            SNAP_TL -> Rect(0, DesktopWindows.BAR_H, midX, midY)
            SNAP_TR -> Rect(midX, DesktopWindows.BAR_H, W, midY)
            SNAP_BL -> Rect(0, midY + DesktopWindows.BAR_H, midX, workBottom)
            SNAP_BR -> Rect(midX, midY + DesktopWindows.BAR_H, W, workBottom)
            else -> maxRect()
        }
    }

    private fun snapAt(x: Float, y: Float): Int {
        val cornerZone = H * 0.22f
        return when {
            x <= SNAP_EDGE -> when {
                y < cornerZone -> SNAP_TL
                y > H - cornerZone -> SNAP_BL
                else -> SNAP_LEFT
            }
            x >= W - 1 - SNAP_EDGE -> when {
                y < cornerZone -> SNAP_TR
                y > H - cornerZone -> SNAP_BR
                else -> SNAP_RIGHT
            }
            y <= SNAP_EDGE -> SNAP_MAX
            else -> SNAP_NONE
        }
    }

    // ------------------------------------------------------------------ trascinamento (sposta / ridimensiona)

    private class Drag(
        val taskId: Int,
        val mask: Int, // 0 = sposta, altrimenti i bordi da ridimensionare
        val start: Rect,
        val downX: Float,
        val downY: Float,
        val grabFracX: Float, // dove è stata presa la barra (0..1), per ripristinare la misura sotto il cursore
        val grabY: Float,
    ) {
        var moved = false
        var target: Rect? = null
        var snap = SNAP_NONE
        /** Lo schermo accanto, quando la si porta lì. */
        var other: ScreenWindows? = null
    }

    private var drag: Drag? = null

    fun dragBegin(taskId: Int, mask: Int, rawX: Float, rawY: Float, localX: Float, localY: Float, viewWidth: Int) {
        val start = boundsOf(taskId) ?: return
        focus(taskId)
        DesktopWindows.carrying = mask == 0
        drag = Drag(taskId, mask, start, rawX, rawY, (localX / viewWidth.coerceAtLeast(1)).coerceIn(0f, 1f), localY)
    }

    fun dragMove(rawX: Float, rawY: Float) {
        val d = drag ?: return
        val dx = (rawX - d.downX).toInt()
        val dy = (rawY - d.downY).toInt()
        if (!d.moved && abs(dx) < 5 && abs(dy) < 5) return
        d.moved = true
        if (d.mask == 0) {
            val restore = restoreBounds[d.taskId]
            val r = if (restore != null && d.start != restore) {
                // finestra agganciata o massimizzata: torna alla sua misura, sotto il cursore
                val left = (rawX - d.grabFracX * restore.width()).toInt()
                val top = (rawY - d.grabY).toInt() + DesktopWindows.BAR_H
                Rect(left, top, left + restore.width(), top + restore.height())
            } else {
                Rect(d.start).apply { offset(dx, dy) }
            }
            val away = elsewhere(rawX, rawY)
            if (d.other !== away) (d.other ?: this).hideOutline()
            d.other = away
            if (away != null) {
                // si lavora con le misure di quello schermo
                val x = Math.floorMod(rawX.toInt(), W).toFloat()
                val y = Math.floorMod(rawY.toInt(), H).toFloat()
                val there = away.clampBounds(Rect(r).apply { offset((x - rawX).toInt(), (y - rawY).toInt()) })
                d.target = there
                d.snap = away.snapAt(x, y).takeIf { it != SNAP_NONE && away.edgeIsFree(x, y) } ?: SNAP_NONE
                away.showOutline(Rect(if (d.snap != SNAP_NONE) snapRect(d.snap) else there).apply { top -= DesktopWindows.BAR_H })
                return
            }
            val target = clampBounds(r)
            d.target = target
            d.snap = snapAt(rawX, rawY)
            val shown = if (d.snap != SNAP_NONE) snapRect(d.snap) else target
            showOutline(Rect(shown).apply { top -= DesktopWindows.BAR_H })
            if (d.snap == SNAP_NONE) moveOverlays(d.taskId, target)
        } else {
            val r = resizeFrom(d.start, d.mask, dx, dy)
            d.target = r
            showOutline(Rect(r).apply { top -= DesktopWindows.BAR_H })
        }
    }

    fun dragEnd(commit: Boolean, rawX: Float = Float.NaN, rawY: Float = Float.NaN) {
        val d = drag ?: return
        // l'ultimo spostamento può non essere arrivato: usa la posizione del rilascio
        if (commit && !rawX.isNaN()) dragMove(rawX, rawY)
        drag = null
        DesktopWindows.carrying = false
        d.other?.hideOutline()
        hideOutline()
        settleUntil = SystemClock.uptimeMillis() + 350
        val away = d.other
        if (commit && d.moved && away != null) {
            val normal = restoreBounds.remove(d.taskId) ?: d.start
            transfer(d.taskId, away, if (d.snap != SNAP_NONE) snapRect(d.snap) else d.target ?: normal, normal.takeIf { d.snap != SNAP_NONE })
        } else if (commit && d.moved) {
            if (d.mask == 0) {
                if (d.snap != SNAP_NONE) {
                    snapTo(d.taskId, d.snap, d.start)
                } else {
                    d.target?.let {
                        applyBounds(d.taskId, it)
                        restoreBounds.remove(d.taskId)
                    }
                }
            } else {
                d.target?.let { resizeWithNeighbours(d.taskId, d.start, it, d.mask) }
            }
        }
        main.postDelayed({ refreshNow() }, 380)
    }

    /** Lo schermo su cui cade un punto fuori da questo, se c'è. */
    private fun elsewhere(x: Float, y: Float): ScreenWindows? {
        val dCol = Math.floorDiv(x.toInt(), W)
        val dRow = -Math.floorDiv(y.toInt(), H)
        if (dCol == 0 && dRow == 0) return null
        val here = DesktopSession.screens.firstOrNull { it.displayId == displayId } ?: return null
        return DesktopSession.neighbor(here, dCol, dRow)?.let { DesktopWindows.on(it.displayId) }
    }

    /** Dal lato da cui si è entrati non ci si aggancia: si è ancora in viaggio. */
    private fun edgeIsFree(x: Float, y: Float): Boolean {
        val here = DesktopSession.screens.firstOrNull { it.displayId == displayId } ?: return true
        return !(x <= SNAP_EDGE && DesktopSession.neighbor(here, -1, 0) != null) &&
            !(x >= W - 1 - SNAP_EDGE && DesktopSession.neighbor(here, 1, 0) != null) &&
            !(y <= SNAP_EDGE && DesktopSession.neighbor(here, 0, 1) != null)
    }

    /** Porta la finestra su [to] con quelle misure; [normal] = quelle a cui tornerà togliendo l'aggancio. */
    private fun transfer(taskId: Int, to: ScreenWindows, r: Rect, normal: Rect?) {
        to.seen.add(taskId) // le misure le ha già
        if (normal != null) to.restoreBounds[taskId] = Rect(normal) else to.restoreBounds.remove(taskId)
        restoreBounds.remove(taskId)
        val id = to.displayId
        worker.execute {
            try {
                ShizukuBridge.service?.let { svc ->
                    svc.moveTask(taskId, id)
                    Thread.sleep(250)
                    resize(svc, taskId, r)
                }
            } catch (_: Throwable) {
            }
            main.postDelayed({ DesktopWindows.refreshSoon() }, 150)
        }
    }

    // ------------------------------------------------------------------ dalla tastiera vera

    private fun top() = windows.firstOrNull { it.visible && it.type == TYPE_STANDARD }

    private fun at(b: Rect): SnapKeys.At {
        if (b == maxRect()) return SnapKeys.At.MAX
        return SnapKeys.At.entries.firstOrNull { it >= SnapKeys.At.LEFT && snapRect(code(it)) == b } ?: SnapKeys.At.FREE
    }

    private fun code(a: SnapKeys.At) = when (a) {
        SnapKeys.At.FREE -> SNAP_NONE
        SnapKeys.At.MAX -> SNAP_MAX
        SnapKeys.At.LEFT -> SNAP_LEFT
        SnapKeys.At.RIGHT -> SNAP_RIGHT
        SnapKeys.At.TOP_LEFT -> SNAP_TL
        SnapKeys.At.TOP_RIGHT -> SNAP_TR
        SnapKeys.At.BOTTOM_LEFT -> SNAP_BL
        SnapKeys.At.BOTTOM_RIGHT -> SNAP_BR
    }

    /** Win + freccia: 0 = sinistra, 1 = destra, 2 = su, 3 = giù. */
    fun snapBy(way: Int) {
        main.post {
            val w = top() ?: return@post
            if (w.mode == DesktopWindows.MODE_FULLSCREEN) {
                if (way == 3) makeWindowed(w.taskId)
                return@post
            }
            run(SnapKeys.next(at(w.bounds), way), w)
            settleUntil = SystemClock.uptimeMillis() + 350
            main.postDelayed({ refreshNow() }, 400)
        }
    }

    private fun run(s: SnapKeys.Step, w: DesktopWindows.Win) {
        when (s) {
            is SnapKeys.Snap -> snapTo(w.taskId, code(s.at), w.bounds)
            is SnapKeys.Beyond -> {
                val here = DesktopSession.screens.firstOrNull { it.displayId == displayId }
                val next = here?.let { DesktopSession.neighbor(it, s.dCol, 0) }
                val to = next?.let { DesktopWindows.on(it.displayId) }
                if (to == null) return run(s.other, w)
                transfer(w.taskId, to, snapRect(code(s.there)), restoreBounds[w.taskId] ?: cascadeRect())
                DesktopWindows.go(next)
            }
            SnapKeys.Restore -> applyBounds(w.taskId, restoreBounds.remove(w.taskId) ?: cascadeRect())
            SnapKeys.Minimize -> minimize(w.taskId)
            SnapKeys.Stay -> Unit
        }
    }

    /** Win + Maiusc + freccia: la finestra davanti va su [to], com'è. */
    fun sendTop(to: DesktopSession.Screen) {
        main.post {
            val w = top()?.takeIf { it.mode == DesktopWindows.MODE_FREEFORM } ?: return@post
            val s = DesktopWindows.on(to.displayId) ?: return@post
            transfer(w.taskId, s, w.bounds, restoreBounds[w.taskId])
            DesktopWindows.go(to)
        }
    }

    /** Finestre tolte di mezzo da Win + D, dalla più bassa alla più alta. */
    private var hiddenByDesktop: List<Int> = emptyList()

    /** Win + D: tutte giù; di nuovo, tornano com'erano. */
    fun toggleDesktop() {
        main.post {
            val up = windows.filter { it.visible && it.type == TYPE_STANDARD }.map { it.taskId }
            if (up.isNotEmpty()) {
                hiddenByDesktop = up.reversed()
                up.forEach { minimize(it) }
            } else {
                hiddenByDesktop.filter { id -> windows.any { it.taskId == id } }.forEach { focus(it) }
                hiddenByDesktop = emptyList()
                main.postDelayed({ refreshNow() }, 300)
            }
        }
    }

    private var switcher: SwitcherView? = null
    private var switcherAt = Rect()

    /** Le finestre di Alt + Tab al centro dello schermo, o via con null. */
    internal fun showSwitcher(items: List<DesktopWindows.Win>?, selected: Int) {
        val w = wm ?: return
        val c = wctx ?: return
        if (items == null) {
            switcher?.let { safeRemove(w, it) }
            switcher = null
            syncLayers()
            return
        }
        val size = SwitcherView.size(items.size)
        switcherAt = Rect((W - size.first) / 2, (H - size.second) / 2, (W + size.first) / 2, (H + size.second) / 2)
        val v = switcher ?: SwitcherView(c).also {
            if (!safeAdd(w, it, params(switcherAt))) return
            switcher = it
        }
        v.set(items.map { it.pkg.trim() }, selected)
        syncLayers()
    }

    private fun resizeFrom(s: Rect, mask: Int, dx: Int, dy: Int): Rect {
        val r = Rect(s)
        if (mask and DesktopWindows.EDGE_L != 0) r.left = (s.left + dx).coerceIn(0, s.right - MIN_W)
        if (mask and DesktopWindows.EDGE_R != 0) r.right = (s.right + dx).coerceIn(s.left + MIN_W, W)
        if (mask and DesktopWindows.EDGE_T != 0) r.top = (s.top + dy).coerceIn(DesktopWindows.BAR_H, s.bottom - MIN_H)
        if (mask and DesktopWindows.EDGE_B != 0) r.bottom = (s.bottom + dy).coerceIn(s.top + MIN_H, workBottom)
        return r
    }

    /** I bordi in comune con altre finestre (affiancate) si spostano insieme, come su Windows. */
    private fun resizeWithNeighbours(taskId: Int, start: Rect, target: Rect, mask: Int) {
        applyBounds(taskId, target)
        restoreBounds.remove(taskId)
        val tol = 6
        for (o in windows) {
            if (o.taskId == taskId || !isWindow(o)) continue
            val ob = Rect(o.bounds)
            val oTop = ob.top - DesktopWindows.BAR_H
            val vOverlap = oTop < start.bottom && ob.bottom > start.top - DesktopWindows.BAR_H
            val hOverlap = ob.left < start.right && ob.right > start.left
            var changed = false
            if (mask and DesktopWindows.EDGE_R != 0 && vOverlap && abs(ob.left - start.right) <= tol) { ob.left = target.right; changed = true }
            if (mask and DesktopWindows.EDGE_L != 0 && vOverlap && abs(ob.right - start.left) <= tol) { ob.right = target.left; changed = true }
            if (mask and DesktopWindows.EDGE_B != 0 && hOverlap && abs(oTop - start.bottom) <= tol) { ob.top = target.bottom + DesktopWindows.BAR_H; changed = true }
            if (mask and DesktopWindows.EDGE_T != 0 && hOverlap && abs(ob.bottom - (start.top - DesktopWindows.BAR_H)) <= tol) { ob.bottom = target.top - DesktopWindows.BAR_H; changed = true }
            if (changed && ob.width() >= MIN_W && ob.height() >= MIN_H) applyBounds(o.taskId, ob)
        }
    }

    private fun snapTo(taskId: Int, snap: Int, current: Rect) {
        if (!restoreBounds.containsKey(taskId) && current != maxRect()) restoreBounds[taskId] = Rect(current)
        applyBounds(taskId, snapRect(snap))
        // Agganciata a metà: l'altra metà la prende la finestra successiva (se c'è e non è già lì).
        val other = when (snap) {
            SNAP_LEFT -> SNAP_RIGHT
            SNAP_RIGHT -> SNAP_LEFT
            else -> return
        }
        val otherRect = snapRect(other)
        val visible = windows.filter { isWindow(it) && it.taskId != taskId }
        if (visible.any { it.bounds == otherRect }) return
        val next = visible.firstOrNull() ?: return
        if (!restoreBounds.containsKey(next.taskId)) restoreBounds[next.taskId] = Rect(next.bounds)
        applyBounds(next.taskId, otherRect)
    }

    /** Affianca tutte le finestre aperte: 1 = massimizzata, 2 = metà, 3 = metà + due quarti, 4 = quarti, poi griglia. */
    fun tileAll() {
        main.post {
            val list = windows.filter { isWindow(it) }
            val n = list.size
            if (n == 0) return@post
            val slots: List<Rect> = when (n) {
                1 -> listOf(maxRect())
                2 -> listOf(snapRect(SNAP_LEFT), snapRect(SNAP_RIGHT))
                3 -> listOf(snapRect(SNAP_LEFT), snapRect(SNAP_TR), snapRect(SNAP_BR))
                4 -> listOf(snapRect(SNAP_TL), snapRect(SNAP_TR), snapRect(SNAP_BL), snapRect(SNAP_BR))
                else -> {
                    val cols = ceil(sqrt(n.toDouble())).toInt()
                    val rows = ceil(n / cols.toDouble()).toInt()
                    val cw = W / cols
                    val rh = workBottom / rows
                    List(n) { i ->
                        val cx = i % cols
                        val cy = i / cols
                        Rect(cx * cw, cy * rh + DesktopWindows.BAR_H, (cx + 1) * cw, (cy + 1) * rh)
                    }
                }
            }
            list.forEachIndexed { i, win ->
                if (!restoreBounds.containsKey(win.taskId) && win.bounds != maxRect()) {
                    restoreBounds[win.taskId] = Rect(win.bounds)
                }
                applyBounds(win.taskId, slots[i])
            }
            settleUntil = SystemClock.uptimeMillis() + 350
            main.postDelayed({ refreshNow() }, 400)
        }
    }

    // ------------------------------------------------------------------ azioni

    fun focus(taskId: Int) = worker.execute {
        try {
            ShizukuBridge.service?.focusTask(taskId)
        } catch (_: Throwable) {
        }
    }

    private fun showOutline(r: Rect) {
        outlineAt = Rect(r)
        val w = wm ?: return
        val c = wctx ?: return
        val o = outline ?: OutlineView(c).also {
            if (!safeAdd(w, it, params(r, touchable = false))) return
            outline = it
        }
        safeUpdate(w, o, params(r, touchable = false))
    }

    private fun hideOutline() {
        outlineAt = null
        val w = wm
        outline?.let { if (w != null) safeRemove(w, it) }
        outline = null
    }

    fun clampBounds(r: Rect): Rect {
        val out = Rect(r)
        if (out.width() < MIN_W) out.right = out.left + MIN_W
        if (out.height() < MIN_H) out.bottom = out.top + MIN_H
        // non più grande dell'area utile (sotto la barra del titolo, sopra la barra di DeX)
        if (out.width() > W) out.right = out.left + W
        if (out.height() > workBottom - DesktopWindows.BAR_H) out.bottom = out.top + (workBottom - DesktopWindows.BAR_H)
        // resta dentro lo schermo (così i bordi si raggiungono sempre)
        if (out.bottom > workBottom) out.offset(0, -minOf(out.bottom - workBottom, out.top - DesktopWindows.BAR_H).coerceAtLeast(0))
        if (out.right > W) out.offset(-minOf(out.right - W, out.left).coerceAtLeast(0), 0)
        if (out.left < 0) out.offset(-out.left, 0)
        // la barra deve restare raggiungibile
        if (out.top < DesktopWindows.BAR_H) out.offset(0, DesktopWindows.BAR_H - out.top)
        if (out.top > workBottom - DesktopWindows.BAR_H) out.offset(0, workBottom - DesktopWindows.BAR_H - out.top)
        return out
    }

    /** [r] in misure logiche. */
    private fun resize(svc: IDesktopService, taskId: Int, r: Rect) {
        val p = DesktopSession.px(r)
        svc.resizeTask(taskId, p.left, p.top, p.right, p.bottom)
    }

    /**
     * Un'app lenta portata dal telefono restava disegnata nell'angolo, lontana dalla sua barra, finché non la si ridimensionava
     * di nuovo (2026-12-22): due ritocchi da 2 pixel, che alla fine la lasciano com'era.
     */
    fun settle(taskId: Int) {
        refreshSoon()
        for ((delay, dx) in listOf(1500L to -2, 3000L to 2)) main.postDelayed({
            val win = windows.firstOrNull { it.taskId == taskId }
            if (running && drag == null && win != null && isWindow(win)) {
                applyBounds(taskId, Rect(win.bounds).apply { right += dx })
            }
        }, delay)
    }

    private fun applyBounds(taskId: Int, r: Rect) = worker.execute {
        try {
            ShizukuBridge.service?.let { resize(it, taskId, r) }
        } catch (_: Throwable) {
        }
    }

    fun toggleMaximize(taskId: Int) {
        val current = boundsOf(taskId) ?: return
        if (current == maxRect()) {
            applyBounds(taskId, restoreBounds.remove(taskId) ?: cascadeRect())
        } else {
            if (!restoreBounds.containsKey(taskId)) restoreBounds[taskId] = current
            applyBounds(taskId, maxRect())
        }
        settleUntil = SystemClock.uptimeMillis() + 350
        main.postDelayed({ refreshNow() }, 400)
    }

    fun minimize(taskId: Int) = worker.execute {
        val r = try {
            ShizukuBridge.service?.minimizeTask(taskId) ?: "Shizuku non collegato"
        } catch (t: Throwable) {
            t.toString()
        }
        status = if (r == "ok") "attivo" else "riduci a icona non riuscito: $r"
        main.postDelayed({ refreshNow() }, 300)
    }

    /** Verso dove punta la freccia nella barra del titolo, in gradi (0 = destra, 90 = giù); null = un solo schermo. */
    fun nextDirection(): Float? {
        val from = DesktopSession.screens.firstOrNull { it.displayId == displayId } ?: return null
        val to = DesktopSession.nextScreen(displayId) ?: return null
        val dx = (to.place.col - from.place.col).toDouble()
        val dy = (from.place.row - to.place.row).toDouble()
        return Math.toDegrees(kotlin.math.atan2(dy, dx)).toFloat()
    }

    /** Porta la finestra sullo schermo accanto (se ce n'è più di uno). */
    fun toNextScreen(taskId: Int) {
        val target = DesktopSession.nextScreen(displayId) ?: return
        worker.execute {
            try {
                ShizukuBridge.service?.moveTask(taskId, target.displayId)
            } catch (_: Throwable) {
            }
            main.postDelayed({ DesktopWindows.refreshSoon() }, 200)
        }
    }

    fun close(taskId: Int) = worker.execute {
        try {
            ShizukuBridge.service?.removeTask(taskId)
        } catch (_: Throwable) {
        }
        main.postDelayed({ refreshNow() }, 300)
    }

    /** Da finestra a schermo intero: niente barra del titolo né barra di DeX, gli altri schermi si spengono. */
    fun makeFullscreen(taskId: Int) {
        val now = boundsOf(taskId)
        if (now != null && now != maxRect() && !restoreBounds.containsKey(taskId)) restoreBounds[taskId] = now
        // DeX tiene le finestre sempre sopra a un'app a schermo intero: le altre si riducono a icona finché dura
        aside = windows.filter { it.taskId != taskId && isWindow(it) }.map { it.taskId }
        asideFor = taskId
        asideSince = SystemClock.uptimeMillis()
        for (id in aside) minimize(id)
        setMode(taskId, DesktopWindows.MODE_FULLSCREEN, null)
    }

    private var aside: List<Int> = emptyList()
    private var asideFor = -1
    private var asideSince = 0L

    /** Finito lo schermo intero (tornata in finestra o chiusa), le finestre messe da parte tornano dov'erano. */
    private fun bringBack(list: List<DesktopWindows.Win>) {
        if (asideFor < 0 || SystemClock.uptimeMillis() - asideSince < 2000) return
        if (list.any { it.taskId == asideFor && it.mode == DesktopWindows.MODE_FULLSCREEN }) return
        // dal basso verso l'alto, per ultima quella che era a schermo intero
        val order = (aside.reversed() + asideFor).filter { id -> list.any { it.taskId == id } }
        // se quella a schermo intero è stata chiusa, in lista restano solo le altre: ne basta una
        val any = order.any { it != asideFor }
        aside = emptyList()
        asideFor = -1
        if (!any) return
        worker.execute {
            for (id in order) try { ShizukuBridge.service?.focusTask(id) } catch (_: Throwable) {}
            main.postDelayed({ refreshNow() }, 300)
        }
    }

    private fun setMode(taskId: Int, mode: Int, bounds: Rect?) = worker.execute {
        val svc = ShizukuBridge.service ?: return@execute
        try {
            val b = DesktopSession.px(bounds ?: Rect())
            val ok = svc.setTaskMode(taskId, mode, b.left, b.top, b.right, b.bottom)
            Log.i("RayNeoDesk", "finestra $taskId ${if (mode == 1) "a schermo intero" else "in finestra"}: ${if (ok) "ok" else svc.lastError()}")
            svc.focusTask(taskId)
        } catch (t: Throwable) {
            Log.w("RayNeoDesk", "schermo intero: $t")
        }
        main.postDelayed({ refreshNow() }, 300)
    }

    /** Da schermo intero a finestra. */
    fun makeWindowed(taskId: Int) {
        hidePill()
        setMode(taskId, DesktopWindows.MODE_FREEFORM, restoreBounds.remove(taskId) ?: Rect(W / 8, 120, W * 7 / 8, H - 180))
    }

    private fun pillRect() = Rect(W / 2 - 170, 6, W / 2 + 170, 6 + DesktopWindows.BAR_H)

    fun showPill() {
        val w = wm ?: return
        val c = wctx ?: return
        val fs = windows.firstOrNull { it.visible && it.type == TYPE_STANDARD } ?: return
        if (fs.mode != DesktopWindows.MODE_FULLSCREEN) return
        val r = pillRect()
        val p = pill ?: FullscreenPillView(c, this).also {
            if (!safeAdd(w, it, params(r))) return
            pill = it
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
        if (sprites.containsKey(KEY_PILL)) syncSoon()
    }
}
