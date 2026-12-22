package com.rayneodex.desktop

import android.os.SystemClock
import android.view.MotionEvent
import com.rayneodex.shizuku.ShizukuBridge
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Bordo alto e basso che trattengono il cursore: si passa allo schermo sopra o sotto solo insistendo per [resist]
 * pixel oltre il bordo, altrimenti puntando alla barra di DeX si scivolerebbe in quello sotto.
 */
class StickyEdge(private val resist: Float = 150f) {
    private var pushed = 0f

    /** [y] richiesta, anche fuori dallo schermo. Ritorna 1 = passa sopra, -1 = passa sotto, 0 = resta. */
    fun push(y: Float, height: Float): Int {
        val over = if (y < 0f) y else if (y > height - 1f) y - (height - 1f) else 0f
        if (over == 0f || over * pushed < 0f) pushed = 0f
        pushed += over
        if (kotlin.math.abs(pushed) < resist) return 0
        val row = if (pushed < 0f) 1 else -1
        pushed = 0f
        return row
    }
}

/** Posizione del cursore (in pixel del display che si sta comandando: il desktop o, in modalità cinema, gli occhiali). */
object Cursor {
    @Volatile var width = DesktopSession.WIDTH.toFloat()
        private set
    @Volatile var height = DesktopSession.HEIGHT.toFloat()
        private set
    @Volatile var x = DesktopSession.WIDTH / 2f
    @Volatile var y = DesktopSession.HEIGHT / 2f

    private val edge = StickyEdge()
    private val idle = IdleHide()

    /** Fermo da un po': non si disegna. */
    val hidden get() = !InputSender.dragging && idle.hidden(SystemClock.uptimeMillis())
    fun used() = idle.used(SystemClock.uptimeMillis())

    /** Messo lì da una mano. */
    fun place(screen: DesktopSession.Screen, px: Float, py: Float) {
        DesktopSession.active = screen
        x = px.coerceIn(0f, width - 1f)
        y = py.coerceIn(0f, height - 1f)
        idle.used(SystemClock.uptimeMillis())
    }

    fun moveBy(dx: Float, dy: Float) {
        if (HoloDesk.modal) return HoloDesk.move(dx, dy)
        var nx = x + dx
        var ny = y + dy
        // oltre il bordo si passa allo schermo accanto, se c'è (non mentre si trascina una finestra)
        // e con un'app a schermo intero si resta lì: gli altri schermi sono spenti
        if (!Cinema.active && !InputSender.dragging && !DesktopWindows.isFullscreen(DesktopSession.activeId)) {
            val dCol = if (nx < 0f) -1 else if (nx > width - 1f) 1 else 0
            if (dCol != 0) DesktopSession.neighbor(DesktopSession.active, dCol, 0)?.let {
                DesktopSession.active = it
                nx -= dCol * width
            }
            val dRow = edge.push(ny, height)
            if (dRow != 0) DesktopSession.neighbor(DesktopSession.active, 0, dRow)?.let {
                DesktopSession.active = it
                ny = if (dRow > 0) height - 1f else 0f
            }
        }
        x = nx.coerceIn(0f, width - 1f)
        y = ny.coerceIn(0f, height - 1f)
        idle.moved(x, y, SystemClock.uptimeMillis())
    }

    fun setArea(w: Int, h: Int) {
        width = w.toFloat()
        height = h.toFloat()
        center()
    }

    /** Al centro dello schermo principale. */
    fun center() {
        DesktopSession.active = DesktopSession.screens[0]
        x = width / 2f
        y = height / 2f
    }
}

/** Eventi di mouse verso il desktop virtuale, in ordine, su un thread dedicato. */
object InputSender {
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "input-sender") }
    private var downTime = 0L
    @Volatile var dragging = false
        private set

    /** Da misure logiche a pixel veri; il Cinema sugli occhiali lavora già in pixel. */
    private fun pixels() = if (Cinema.active && Cinema.onGlasses) 1 else DesktopSession.scale

    private fun send(action: Int, buttonState: Int, actionButton: Int, v: Float = 0f, h: Float = 0f) {
        val svc = ShizukuBridge.service ?: return
        val id = if (Cinema.active) Cinema.displayId else DesktopSession.activeId
        if (id < 0) return
        if (!Cinema.active && DesktopWindows.take(id, action, Cursor.x, Cursor.y, downTime)) return
        try {
            val k = pixels()
            svc.injectMouse(id, action, Cursor.x * k, Cursor.y * k, buttonState, actionButton, v, h, downTime)
        } catch (_: Throwable) {
        }
    }

    private val hoverPending = AtomicBoolean(false)

    /** Muove il cursore. Le richieste si accorpano: col giroscopio arrivano a 200 al secondo. */
    fun hover() {
        if (HoloDesk.modal) return
        if (!hoverPending.compareAndSet(false, true)) return
        worker.execute {
            hoverPending.set(false)
            sendHover()
            Cinema.cursorMoved()
        }
    }

    private fun sendHover() {
        if (dragging) send(MotionEvent.ACTION_MOVE, MotionEvent.BUTTON_PRIMARY, 0)
        else send(MotionEvent.ACTION_HOVER_MOVE, 0, 0)
    }

    /** Dopo ogni clic: Android ha spostato il fuoco sul desktop. */
    @Volatile var onClicked: (() -> Unit)? = null

    /** Pulsante dell'app premuto e non ancora rilasciato. */
    private var pressed: ScreenButtons.Button? = null

    private fun ownButton() = ScreenButtons.hit(DesktopSession.activeId, Cursor.x, Cursor.y)

    fun click(button: Int = MotionEvent.BUTTON_PRIMARY) = worker.execute {
        Cursor.used()
        if (HoloDesk.modal) {
            if (button == MotionEvent.BUTTON_PRIMARY) HoloDesk.click() else HoloDesk.close()
            return@execute
        }
        val own = ownButton()
        if (own != null) {
            if (button == MotionEvent.BUTTON_PRIMARY) ScreenButtons.press(own)
            return@execute
        }
        downTime = SystemClock.uptimeMillis()
        send(MotionEvent.ACTION_DOWN, button, 0)
        send(MotionEvent.ACTION_BUTTON_PRESS, button, button)
        send(MotionEvent.ACTION_BUTTON_RELEASE, 0, button)
        send(MotionEvent.ACTION_UP, 0, 0)
        downTime = 0L
        DesktopWindows.refreshSoon()
        onClicked?.invoke()
    }

    private var inMenu = false

    fun dragStart() = worker.execute {
        inMenu = HoloDesk.modal
        if (inMenu) return@execute
        pressed = ownButton()
        if (pressed != null) return@execute
        downTime = SystemClock.uptimeMillis()
        dragging = true
        send(MotionEvent.ACTION_DOWN, MotionEvent.BUTTON_PRIMARY, 0)
        send(MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.BUTTON_PRIMARY, MotionEvent.BUTTON_PRIMARY)
    }

    fun dragEnd() = worker.execute {
        Cursor.used()
        if (inMenu) {
            inMenu = false
            HoloDesk.click()
            return@execute
        }
        pressed?.let {
            pressed = null
            if (ownButton() === it) ScreenButtons.press(it)
            return@execute
        }
        if (!dragging) return@execute
        send(MotionEvent.ACTION_BUTTON_RELEASE, 0, MotionEvent.BUTTON_PRIMARY)
        send(MotionEvent.ACTION_UP, 0, 0)
        dragging = false
        downTime = 0L
        DesktopWindows.refreshSoon()
        onClicked?.invoke()
    }

    private var pinchTime = 0L
    private var pinchX = 0f
    private var pinchY = 0f

    /** Zoom: pizzico di due dita attorno al cursore. [scale] = apertura rispetto all'inizio; [end] lo conclude. */
    fun pinch(scale: Float, end: Boolean = false) = worker.execute {
        val svc = ShizukuBridge.service ?: return@execute
        val id = if (Cinema.active) Cinema.displayId else DesktopSession.activeId
        if (id < 0 || (end && pinchTime == 0L)) return@execute
        val k = pixels()
        try {
            if (pinchTime == 0L) {
                pinchTime = SystemClock.uptimeMillis()
                // le due dita devono stare nello schermo anche a tutta apertura
                pinchX = Cursor.x.coerceIn(PINCH_MIN, Cursor.width - PINCH_MIN)
                pinchY = Cursor.y
                svc.injectPinch(id, 0, pinchX * k, pinchY * k, minOf(PINCH_START, room()) * k, pinchTime)
            }
            val half = (PINCH_START * scale).coerceIn(12f, room())
            svc.injectPinch(id, if (end) 2 else 1, pinchX * k, pinchY * k, half * k, pinchTime)
        } catch (_: Throwable) {
        }
        if (end) pinchTime = 0L
    }

    const val TOUCH_DOWN = MotionEvent.ACTION_DOWN
    const val TOUCH_UP = MotionEvent.ACTION_UP
    const val TOUCH_MOVE = MotionEvent.ACTION_MOVE
    const val TOUCH_MORE = MotionEvent.ACTION_POINTER_DOWN
    const val TOUCH_LESS = MotionEvent.ACTION_POINTER_UP

    /** Dita appoggiate dalle mani, in misure logiche. */
    fun touch(display: Int, action: Int, ids: IntArray, xy: FloatArray, downTime: Long) = worker.execute {
        val svc = ShizukuBridge.service ?: return@execute
        val k = pixels()
        // sulle barre conta il primo dito
        if (!Cinema.active && DesktopWindows.take(display, action and 0xff, xy[0], xy[1], downTime)) {
            if (action == TOUCH_UP) {
                DesktopWindows.refreshSoon()
                onClicked?.invoke()
            }
            return@execute
        }
        try {
            svc.injectTouch(display, action, ids, FloatArray(xy.size) { xy[it] * k }, downTime)
        } catch (_: Throwable) {
        }
        if (action == TOUCH_UP) {
            DesktopWindows.refreshSoon()
            onClicked?.invoke()
        }
    }

    private fun room() = minOf(pinchX, Cursor.width - pinchX) - 4f

    private const val PINCH_START = 150f
    private const val PINCH_MIN = 260f

    /** Positivo = rotella verso l'alto; anche frazioni di scatto, per uno scorrimento fluido. */
    fun scroll(vertical: Float, horizontal: Float = 0f) = worker.execute {
        Cursor.used()
        if (HoloDesk.modal) return@execute HoloDesk.scroll(vertical)
        send(MotionEvent.ACTION_SCROLL, 0, 0, vertical, horizontal)
    }
}
