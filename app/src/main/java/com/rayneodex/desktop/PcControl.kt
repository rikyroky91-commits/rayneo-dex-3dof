package com.rayneodex.desktop

import android.content.Context
import android.hardware.input.InputManager
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.rayneodex.IPcListener
import com.rayneodex.Prefs
import com.rayneodex.hands.HeadPointer
import com.rayneodex.pose.PoseHub
import com.rayneodex.shizuku.PcAct
import com.rayneodex.shizuku.PcDevice
import com.rayneodex.shizuku.ShizukuBridge

/**
 * Mouse e tastiera veri, collegati al telefono via Bluetooth o USB: comandano il desktop negli occhiali come su un PC. Li legge il
 * servizio ([com.rayneodex.shizuku.PcInput]); qui il mouse diventa il puntatore di sempre (passaggio tra gli schermi, barre,
 * Holo Desk) e le scorciatoie diventano azioni sulle finestre.
 */
object PcControl {
    private val thread by lazy { HandlerThread("pc").apply { start() } }
    private val worker by lazy { Handler(thread.looper) }
    private var app: Context? = null
    @Volatile private var on = false
    private val feel = MouseFeel()

    /** Quanti ne tiene il servizio. */
    @Volatile var mice = 0
        private set
    @Volatile var keyboards = 0
        private set
    @Volatile var status = "nessuno"
        private set

    /** C'è una tastiera vera che il servizio non può legare al desktop: per scrivere il fuoco deve restare lì. */
    @Volatile var needsFocus = false
        private set

    /** Azioni che riguardano l'app e non le finestre. */
    @Volatile var onAct: ((PcAct) -> Unit)? = null

    private val devices = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(id: Int) = check()
        override fun onInputDeviceRemoved(id: Int) = check()
        override fun onInputDeviceChanged(id: Int) {}
        private fun check() {
            val now = external()
            if (now == seen) return
            seen = now
            worker.removeCallbacks(scan)
            worker.postDelayed(scan, 400) // un dispositivo ne porta spesso due o tre insieme
        }
    }
    @Volatile private var seen: Set<String> = emptySet()

    /** Mouse e tastiere veri che Android vede adesso. Quelli finti del servizio non contano. */
    private fun external(): Set<String> = InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }
        .filter { real(it) && (isMouse(it) || isKeyboard(it)) }.map { it.descriptor }.toSet()

    private fun real(d: InputDevice) = d.isExternal && !d.isVirtual && !d.name.startsWith(PcDevice.OURS)
    /** Mentre un gioco tiene il puntatore Android cambia tipo al mouse: è sempre lo stesso. */
    private fun isMouse(d: InputDevice) = d.supportsSource(InputDevice.SOURCE_MOUSE) || d.supportsSource(InputDevice.SOURCE_MOUSE_RELATIVE)
    private fun isKeyboard(d: InputDevice) = d.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC && d.supportsSource(InputDevice.SOURCE_KEYBOARD)

    fun start(c: Context) {
        if (on) return refresh()
        on = true
        val a = c.applicationContext
        app = a
        seen = external()
        a.getSystemService(InputManager::class.java).registerInputDeviceListener(devices, worker)
        worker.post(scan)
    }

    fun stop() {
        if (!on) return
        on = false
        app?.getSystemService(InputManager::class.java)?.unregisterInputDeviceListener(devices)
        worker.removeCallbacks(scan)
        worker.post {
            GameLook.stop()
            try { ShizukuBridge.service?.pcInput(null, -1, false, false) } catch (_: Throwable) {}
            mice = 0; keyboards = 0; needsFocus = false
            status = "nessuno"
        }
    }

    /** Servizio ripartito o impostazione cambiata. */
    fun refresh() {
        if (!on) return
        worker.removeCallbacks(scan)
        worker.post(scan)
    }

    private val scan = Runnable {
        if (!on) return@Runnable
        val svc = ShizukuBridge.service ?: return@Runnable
        val r = try {
            svc.pcInput(if (Prefs.pcInput) listener else null, target(), Prefs.pcInput, Prefs.pcInput)
        } catch (t: Throwable) { "0 0 $t" }
        val p = r.split(' ', limit = 3)
        mice = p.getOrNull(0)?.toIntOrNull() ?: 0
        keyboards = p.getOrNull(1)?.toIntOrNull() ?: 0
        val why = p.getOrNull(2).orEmpty()
        aimed = target()
        needsFocus = keyboards == 0 && InputDevice.getDeviceIds().any { id -> InputDevice.getDevice(id)?.let { real(it) && isKeyboard(it) } == true }
        status = "$mice mouse, $keyboards tastiere" + if (why.isEmpty()) "" else " ($why)"
        Log.i("RayNeoDesk", "mouse e tastiera veri: $status")
    }

    // ------------------------------------------------------------------ tastiera

    private fun target() = if (Cinema.active) Cinema.displayId else DesktopSession.activeId
    /** Lo schermo in cui si scrive, o quello col puntatore se non c'è una tastiera vera. */
    val typingId get() = if (keyboards > 0 && DesktopSession.screens.any { it.displayId == aimed }) aimed else DesktopSession.activeId
    @Volatile private var aimed = -1

    /** Come su Windows si scrive dove si è cliccato, non dove passa il puntatore. */
    fun aim() {
        if (keyboards == 0) return
        val id = target()
        if (id < 0 || id == aimed) return
        aimed = id
        worker.post {
            val r = try { ShizukuBridge.service?.aimKeyboard(id) } catch (t: Throwable) { "$t" }
            if (r != "ok") Log.w("RayNeoDesk", "tastiera sullo schermo $id: $r")
        }
    }

    /** Un gioco a schermo intero: Alt+Tab e simili li vuole lui (il PC in cloud). */
    fun gameKeys(game: Boolean) {
        if (game == gameOn) return
        gameOn = game
        worker.post { try { ShizukuBridge.service?.gameKeys(game) } catch (_: Throwable) {} }
    }
    @Volatile private var gameOn = false
    /** C'è un gioco a schermo intero sul desktop. */
    val gaming get() = gameOn

    // ------------------------------------------------------------------ mouse

    private val listener = object : IPcListener.Stub() {
        override fun onMouse(dx: Float, dy: Float, wheel: Float, hWheel: Float) {
            if (dx != 0f || dy != 0f) {
                HeadPointer.nudge()
                val g = feel.step(dx, dy, System.nanoTime()) * Prefs.mouseSpeed
                Cursor.moveBy(dx * g, dy * g)
                InputSender.hover()
            }
            if (wheel != 0f || hWheel != 0f) InputSender.scroll(wheel, hWheel)
        }

        override fun onButton(button: Int, down: Boolean) {
            AirMouse.noteInput()
            when (button) {
                0 -> if (down) InputSender.dragStart() else InputSender.dragEnd()
                1 -> InputSender.button(MotionEvent.BUTTON_SECONDARY, down)
                2 -> InputSender.button(MotionEvent.BUTTON_TERTIARY, down)
                // i due tasti di lato: indietro e avanti, come nel browser
                3, 6 -> if (down) Typing.key(KeyEvent.KEYCODE_BACK)
                4, 5 -> if (down) Typing.key(KeyEvent.KEYCODE_FORWARD)
            }
        }

        override fun onAct(act: Int) {
            val a = PcAct.entries.getOrNull(act) ?: return
            when (a) {
                PcAct.NEARER -> { Prefs.zoomAll(1.15f); Prefs.save() }
                PcAct.FARTHER -> { Prefs.zoomAll(1 / 1.15f); Prefs.save() }
                PcAct.RECENTER -> LookAhead.recenter("tastiera", patient = false)
                PcAct.BACK -> Typing.key(KeyEvent.KEYCODE_BACK)
                PcAct.MENU -> if (HoloDesk.open) HoloDesk.close() else HoloDesk.show()
                PcAct.LOUDER, PcAct.QUIETER, PcAct.PLAY -> onAct?.invoke(a)
                else -> if (Cinema.active) onAct?.invoke(a) else DesktopWindows.shortcut(a)
            }
        }
    }
}

/**
 * Giochi che catturano il puntatore per girare la visuale (anche in cloud): finché dura, mouse vero, touchpad e telefono in mano muovono
 * un mouse finto creato dal servizio. Android dà la cattura solo alla finestra col fuoco, quindi intanto il fuoco resta al gioco.
 */
object GameLook {
    @Volatile var active = false
        private set

    /** Dopo un clic, dal thread che parla col servizio. Vero = c'è una cattura, il fuoco non va tolto. */
    fun check(displayId: Int): Boolean {
        val svc = ShizukuBridge.service ?: return false
        val on = try { svc.pointerCaptured() } catch (_: Throwable) { false }
        if (on == active) return on
        try {
            if (on) {
                val r = svc.gameMouse(displayId)
                Log.i("RayNeoDesk", "gioco con il puntatore catturato, mouse finto: $r")
                if (!r.startsWith("ok")) return true
            } else svc.gameMouse(-1)
        } catch (_: Throwable) {
            return on
        }
        active = on
        return on
    }

    fun stop() {
        if (!active) return
        active = false
        try { ShizukuBridge.service?.gameMouse(-1) } catch (_: Throwable) {}
    }

    /** In pixel del puntatore. Vero = se n'è occupato il gioco. */
    fun move(dx: Float, dy: Float): Boolean {
        if (!active) return false
        try { ShizukuBridge.service?.moveGameMouse(dx, dy, 0f, 0f) } catch (_: Throwable) {}
        return true
    }

    fun scroll(v: Float, h: Float): Boolean {
        if (!active) return false
        try { ShizukuBridge.service?.moveGameMouse(0f, 0f, v, h) } catch (_: Throwable) {}
        return true
    }

    fun button(motionButton: Int, down: Boolean): Boolean {
        if (!active) return false
        val b = when (motionButton) { MotionEvent.BUTTON_PRIMARY -> 0; MotionEvent.BUTTON_SECONDARY -> 1; else -> 2 }
        try { ShizukuBridge.service?.gameButton(b, down) } catch (_: Throwable) {}
        return true
    }
}
