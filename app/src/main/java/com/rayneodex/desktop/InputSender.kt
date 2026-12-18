package com.rayneodex.desktop

import android.os.SystemClock
import android.view.MotionEvent
import com.rayneodex.shizuku.ShizukuBridge
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Posizione del cursore (in pixel del display che si sta comandando: il desktop o, in modalità cinema, gli occhiali). */
object Cursor {
    @Volatile var width = DesktopSession.WIDTH.toFloat()
        private set
    @Volatile var height = DesktopSession.HEIGHT.toFloat()
        private set
    @Volatile var x = DesktopSession.WIDTH / 2f
    @Volatile var y = DesktopSession.HEIGHT / 2f

    fun moveBy(dx: Float, dy: Float) {
        x = (x + dx).coerceIn(0f, width - 1f)
        y = (y + dy).coerceIn(0f, height - 1f)
    }

    fun setArea(w: Int, h: Int) {
        width = w.toFloat()
        height = h.toFloat()
        center()
    }

    fun center() {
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

    private fun send(action: Int, buttonState: Int, actionButton: Int, v: Float = 0f, h: Float = 0f) {
        val svc = ShizukuBridge.service ?: return
        val id = if (Cinema.active) Cinema.displayId else DesktopSession.displayId
        if (id < 0) return
        try {
            svc.injectMouse(id, action, Cursor.x, Cursor.y, buttonState, actionButton, v, h, downTime)
        } catch (_: Throwable) {
        }
    }

    private val hoverPending = AtomicBoolean(false)

    /** Muove il cursore. Le richieste si accorpano: col giroscopio arrivano a 200 al secondo. */
    fun hover() {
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

    fun click(button: Int = MotionEvent.BUTTON_PRIMARY) = worker.execute {
        downTime = SystemClock.uptimeMillis()
        send(MotionEvent.ACTION_DOWN, button, 0)
        send(MotionEvent.ACTION_BUTTON_PRESS, button, button)
        send(MotionEvent.ACTION_BUTTON_RELEASE, 0, button)
        send(MotionEvent.ACTION_UP, 0, 0)
        downTime = 0L
        DesktopWindows.refreshSoon()
    }

    fun dragStart() = worker.execute {
        downTime = SystemClock.uptimeMillis()
        dragging = true
        send(MotionEvent.ACTION_DOWN, MotionEvent.BUTTON_PRIMARY, 0)
        send(MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.BUTTON_PRIMARY, MotionEvent.BUTTON_PRIMARY)
    }

    fun dragEnd() = worker.execute {
        if (!dragging) return@execute
        send(MotionEvent.ACTION_BUTTON_RELEASE, 0, MotionEvent.BUTTON_PRIMARY)
        send(MotionEvent.ACTION_UP, 0, 0)
        dragging = false
        downTime = 0L
        DesktopWindows.refreshSoon()
    }

    /** Positivo = rotella verso l'alto. */
    fun scroll(vertical: Float, horizontal: Float = 0f) = worker.execute {
        send(MotionEvent.ACTION_SCROLL, 0, 0, vertical, horizontal)
    }
}
