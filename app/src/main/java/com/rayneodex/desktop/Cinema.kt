package com.rayneodex.desktop

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import com.rayneodex.shizuku.ShizukuBridge
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Modalità cinema: l'app video (YouTube, Netflix, Prime...) si apre direttamente sullo schermo fisico degli occhiali,
 * senza passare dal desktop virtuale. Così l'app vede le caratteristiche vere degli occhiali: HDR e protezione
 * anticopia (che sul desktop virtuale non ci sono). Lo schermo resta fisso davanti agli occhi (niente 3DoF).
 * Il telefono fa da telecomando: il cursore si muove sugli occhiali, i clic e i tasti vanno a quel display.
 *
 * Senza occhiali (per provare) l'app si apre a tutto schermo sul desktop virtuale: niente HDR.
 */
object Cinema {
    @Volatile var displayId = -1
        private set
    val active get() = displayId >= 0
    /** true = sullo schermo fisico degli occhiali; false = ripiego sul desktop virtuale o Cinema sul posto. */
    @Volatile var onGlasses = false
        private set
    /** true = «Cinema sul posto»: la finestra resta sul desktop virtuale per evitare wm_relaunch, cambia solo il disegno. */
    @Volatile var inPlace = false
        private set
    /** Finestra dell'app aperta, -1 se non si sa. */
    @Volatile var taskId = -1
        private set
    @Volatile var appName = ""
        private set
    @Volatile var status = ""
        private set

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "cinema") }
    private val main = Handler(Looper.getMainLooper())
    private val pokePending = AtomicBoolean(false)
    @Volatile private var cursorView: CursorView? = null
    private var cursorWm: WindowManager? = null

    /**
     * Apre [component] ("pacchetto/attività") sul display [target]. [glasses] = è il display fisico degli occhiali
     * (serve il cursore disegnato in sovrimpressione; sul desktop virtuale lo disegna già il renderer).
     */
    fun start(context: Context, target: Display, glasses: Boolean, pkg: String, component: String, name: String, moveOnly: Boolean = false) {
        val id = target.displayId
        displayId = id
        onGlasses = glasses
        inPlace = false
        PcControl.aim()
        appName = name
        taskId = -1
        failed = false
        status = "apertura di $name..."
        if (glasses) DesktopWindows.setPaused(true)
        Cursor.setArea(target.mode.physicalWidth.coerceAtLeast(1), target.mode.physicalHeight.coerceAtLeast(1))
        if (glasses) {
            // le dimensioni logiche del display (quelle che usano gli eventi) possono differire dal modo fisico
            val m = android.util.DisplayMetrics()
            @Suppress("DEPRECATION")
            target.getRealMetrics(m)
            Cursor.setArea(m.widthPixels, m.heightPixels)
        } else {
            Cursor.setArea(DesktopSession.WIDTH, DesktopSession.HEIGHT)
        }
        worker.execute {
            val svc = ShizukuBridge.service ?: run { status = "Shizuku non collegato"; return@execute }
            if (glasses && displayId == id) {
                val p = try { svc.showPointer(id) } catch (t: Throwable) { "errore: $t" }
                Log.i("RayNeoDesk", "freccia sugli occhiali: $p")
                // ripiego: finestra dell'app (resta sotto la barra di DeX)
                if (p != "ok") main.post { if (displayId == id) showCursor(context, target) }
            }
            try {
                // un video già aperto si sposta soltanto: riavviando l'app si perderebbe lo schermo intero
                val out = if (moveOnly) "" else svc.launchComponent(id, component, DesktopWindows.MODE_FULLSCREEN).trim()
                if (!moveOnly) Thread.sleep(700)
                // se l'app era già aperta altrove (telefono o desktop) la porta qui, a tutto schermo
                val moved = svc.moveAppToDisplay(pkg, id)
                Log.i("RayNeoDesk", "cinema, finestra di $name: $moved")
                moved.split(' ').getOrNull(1)?.toIntOrNull()?.let { if (moved.startsWith("ok")) taskId = it }
                failed = moveOnly && !moved.startsWith("ok") // appena avviata può non avere ancora una finestra
                status = if (moved.startsWith("ok")) "$name aperto" else "$name: $moved ${out.lines().lastOrNull() ?: ""}"
            } catch (t: Throwable) {
                status = "errore: $t"
                failed = moveOnly
            }
        }
    }

    /**
     * «Cinema sul posto»: la finestra resta sul suo display virtuale [deskDisplayId] (nessuno spostamento né cambio
     * di configurazione, quindi nessun `wm_relaunch`), mentre il renderer mostra solo quello schermo in ambiente scuro.
     */
    fun startInPlace(deskDisplayId: Int, task: Int, name: String, isGame: Boolean) {
        displayId = deskDisplayId
        onGlasses = false
        inPlace = true
        game = isGame
        taskId = task
        appName = name
        failed = false
        status = "$name (sul posto)"
        PcControl.aim()
        Log.i("RayNeoDesk", "cinema sul posto: $name (finestra $task, display $deskDisplayId)")
    }

    /** Rimette le misure degli occhiali, in coda ai comandi già dati: prima il gioco deve essere tornato sul desktop. */
    fun restoreSize(display: Int) = worker.execute {
        val svc = ShizukuBridge.service ?: return@execute
        if (displayId != display) try { GlassesSize.restore(svc, display) } catch (t: Throwable) { Log.w("RayNeoDesk", "misure degli occhiali: $t") }
    }

    /** C'è un gioco: mani e camera lavorano meno quando non servono ([com.rayneodex.hands.HandTracker]). */
    @Volatile var game = false

    /** L'app non è arrivata sugli occhiali. */
    @Volatile var failed = false
        private set

    /** Mette in pausa e chiude la modalità cinema (l'app resta aperta sotto), o la riporta in finestra su [home]. */
    fun stop(home: Int = -1) {
        val oldId = displayId
        val task = taskId
        val onDesktop = !onGlasses
        val wasInPlace = inPlace
        if (oldId < 0) return
        // Stato azzerato subito sul chiamante: evita corse con wantRenderer() in MainActivity.exitCinema().
        displayId = -1
        onGlasses = false
        inPlace = false
        game = false
        status = ""
        DesktopWindows.setPaused(false)
        Cursor.setArea(DesktopSession.WIDTH, DesktopSession.HEIGHT)
        PcControl.aim()
        if (wasInPlace) return

        val wm = cursorWm
        val v = cursorView
        cursorView = null
        cursorWm = null
        if (wm != null && v != null) main.post { try { wm.removeView(v) } catch (_: Throwable) {} }

        worker.execute {
            val svc = ShizukuBridge.service ?: return@execute
            try { svc.showPointer(-1) } catch (_: Throwable) {}
            if (home >= 0 && task >= 0) {
                try {
                    val r = svc.moveTask(task, home)
                    Thread.sleep(300)
                    window(svc, task)
                    Log.i("RayNeoDesk", "video di nuovo sul desktop $home: $r")
                } catch (t: Throwable) {
                    Log.w("RayNeoDesk", "ritorno del video: $t")
                }
                return@execute
            }
            try {
                svc.injectKey(oldId, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0)
                svc.injectKey(oldId, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE, 0)
                // senza occhiali era sul desktop: resterebbe a tutto schermo sopra alle altre finestre
                if (onDesktop && task >= 0) window(svc, task)
            } catch (_: Throwable) {
            }
        }
    }

    private fun window(svc: com.rayneodex.IDesktopService, task: Int) {
        val w = DesktopSession.px(DesktopSession.WIDTH)
        val h = DesktopSession.px(DesktopSession.HEIGHT)
        svc.setTaskMode(task, DesktopWindows.MODE_FREEFORM, w / 8, h / 9, w * 7 / 8, h * 5 / 6)
    }

    fun key(keyCode: Int, meta: Int = 0) {
        val id = displayId
        if (id < 0) return
        worker.execute {
            val svc = ShizukuBridge.service ?: return@execute
            try {
                svc.injectKey(id, KeyEvent.ACTION_DOWN, keyCode, meta)
                svc.injectKey(id, KeyEvent.ACTION_UP, keyCode, meta)
            } catch (_: Throwable) {
            }
        }
    }

    /** Chiamato a ogni movimento del cursore (accorpato sul thread principale). */
    fun cursorMoved() {
        if (cursorView == null) return
        if (!pokePending.compareAndSet(false, true)) return
        main.post {
            pokePending.set(false)
            cursorView?.poke()
        }
    }

    private fun showCursor(context: Context, display: Display) {
        try {
            val ctx = context.createDisplayContext(display)
                .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            val wm = ctx.getSystemService(WindowManager::class.java)
            val v = CursorView(ctx)
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                title = "RayNeoCinemaCursor"
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
            wm.addView(v, lp)
            cursorView = v
            cursorWm = wm
        } catch (t: Throwable) {
            status = "cursore: $t"
        }
    }

    /**
     * Freccia del cursore sugli occhiali. Sparisce dopo 2,5 s fermo (e la finestra diventa invisibile,
     * così sopra il video HDR non resta nessuno strato).
     */
    private class CursorView(context: Context) : View(context) {
        private val loc = IntArray(2)
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
        private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 2.5f
        }
        private val arrow = Path().apply {
            moveTo(0f, 0f); lineTo(0f, 34f); lineTo(9f, 26f); lineTo(15f, 40f)
            lineTo(21f, 37f); lineTo(15f, 24f); lineTo(27f, 24f); close()
        }
        private val hide = Runnable { visibility = INVISIBLE }

        init {
            visibility = INVISIBLE
        }

        fun poke() {
            visibility = VISIBLE
            invalidate()
            removeCallbacks(hide)
            postDelayed(hide, 2500)
        }

        override fun onDraw(canvas: Canvas) {
            // la finestra può non partire da 0,0 (ritagli): porta le coordinate del display in quelle della vista
            getLocationOnScreen(loc)
            canvas.save()
            canvas.translate(Cursor.x - loc[0], Cursor.y - loc[1])
            canvas.drawPath(arrow, fill)
            canvas.drawPath(arrow, edge)
            canvas.restore()
        }
    }
}
