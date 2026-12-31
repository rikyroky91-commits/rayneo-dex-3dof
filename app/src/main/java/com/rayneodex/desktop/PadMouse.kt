package com.rayneodex.desktop

import android.content.Context
import android.hardware.input.InputManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.rayneodex.IPadListener
import com.rayneodex.Prefs
import com.rayneodex.hands.HeadPointer
import com.rayneodex.shizuku.PadKey
import com.rayneodex.shizuku.PcAct
import com.rayneodex.shizuku.PcDevice
import com.rayneodex.shizuku.ShizukuBridge
import com.rayneodex.tr
import com.rayneodex.vr.WebXr
import kotlin.math.abs

/**
 * Chi riceve il joypad: il desktop o il gioco. Un gioco a schermo intero lo prende da solo; le due levette premute insieme scambiano, finché non cambia
 * quello che c'è davanti. Solo conti.
 */
class PadTurns {
    private var l3 = false
    private var r3 = false
    private var auto = false
    private var byHand: Boolean? = null
    /** I tasti vanno al gioco. */
    val playing get() = byHand ?: auto

    fun front(game: Boolean) {
        if (game != auto) byHand = null
        auto = game
    }

    /** Vero = appena scambiati. */
    fun key(k: PadKey, down: Boolean): Boolean {
        if (k == PadKey.L3) l3 = down else if (k == PadKey.R3) r3 = down else return false
        if (!down || !l3 || !r3) return false
        byHand = !playing
        return true
    }

    fun reset() { l3 = false; r3 = false; byHand = null }
}

/**
 * Joypad in mano: il puntatore va dove si guarda ([HeadPointer]) e i pulsanti cliccano, con le mani a riposo; spento il joypad tornano loro (chiesto
 * dall'utente, 2026-12-30: tenendolo in mano la camera vedeva pugni e pizzichi, e il desktop scorreva e cliccava da solo).
 *
 * I tasti li legge il servizio, e mentre comandano il desktop le app non li ricevono: premendo A partirebbe anche il pulsante che ha il fuoco. In un gioco
 * invece passano da Android, che è l'unico modo in cui un gioco li accetta ([Gamepad]).
 */
object PadMouse {
    private val thread by lazy { HandlerThread("joypad").apply { start() } }
    private val worker by lazy { Handler(thread.looper) }
    private var app: Context? = null
    private var started = false
    private val turns = PadTurns()
    private var count = 0

    /** Il joypad ha preso il posto delle mani. */
    @Volatile var on = false
        private set
    @Volatile private var playing = false
    /** Muove il puntatore; falso mentre lo usa un gioco. */
    val pointing get() = on && !playing
    /** Preso in mano o lasciato. Dal thread del joypad. */
    @Volatile var onTake: ((Boolean) -> Unit)? = null
    @Volatile private var usedAt = 0L
    /** Usato da poco: nel Cinema il puntatore si vede solo allora. */
    val lately get() = SystemClock.uptimeMillis() - usedAt < 4000
    @Volatile var status = "nessuno"
        private set

    private val devices = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(id: Int) = again()
        override fun onInputDeviceRemoved(id: Int) = again()
        override fun onInputDeviceChanged(id: Int) {}
        private fun again() { worker.removeCallbacks(scan); worker.postDelayed(scan, 300) }
    }

    /** Joypad veri: quello disegnato sul telefono non conta. */
    private fun present(): Set<String> = InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }
        .filter { it.isExternal && !it.isVirtual && !it.name.startsWith(PcDevice.OURS) && Gamepad.isPad(it.sources) }.map { it.descriptor }.toSet()

    private var seen: Set<String> = emptySet()

    fun start(c: Context) {
        app = c.applicationContext
        worker.post {
            if (started) return@post
            started = true
            app?.getSystemService(InputManager::class.java)?.registerInputDeviceListener(devices, worker)
            scan.run()
        }
    }

    fun stop() = worker.post {
        if (!started) return@post
        started = false
        app?.getSystemService(InputManager::class.java)?.unregisterInputDeviceListener(devices)
        drop()
    }

    /** Servizio ripartito o impostazione cambiata. */
    fun refresh() = worker.post { seen = emptySet(); scan.run() }

    /** Si vogliono le mani anche col joypad acceso: torna lui al primo pulsante. */
    fun giveWay() = worker.post { if (on) take(false) }

    private val delayedDrop = Runnable { drop() }

    private val scan: Runnable = Runnable {
        if (!started) return@Runnable
        val now = if (Prefs.padMouse) present() else emptySet()
        if (now.isNotEmpty()) worker.removeCallbacks(delayedDrop)
        if (now == seen && (now.isEmpty() || count > 0)) return@Runnable
        val fresh = (now - seen).isNotEmpty()
        seen = now
        if (now.isEmpty()) {
            // In piena partita una micro-disconnessione Bluetooth non deve riaccendere subito mani e camera.
            if (on && playing) {
                worker.removeCallbacks(delayedDrop)
                worker.postDelayed(delayedDrop, DROP_GRACE_MS)
                Log.i("RayNeoDesk", "joypad scollegato in partita: aspetto ${DROP_GRACE_MS / 1000} s prima di riaccendere le mani")
                return@Runnable
            }
            return@Runnable drop()
        }
        val svc = ShizukuBridge.service ?: run { seen = emptySet(); return@Runnable }
        val r = try { svc.padInput(listener) } catch (t: Throwable) { "$t" }
        count = r.substringBefore(' ').toIntOrNull() ?: 0
        status = r
        Log.i("RayNeoDesk", "joypad: $r")
        if (count == 0) return@Runnable
        if (fresh) take(true)
        worker.removeCallbacks(watch)
        watch.run()
    }

    private fun drop() {
        worker.removeCallbacks(delayedDrop)
        worker.removeCallbacks(watch)
        if (count > 0) try { ShizukuBridge.service?.padInput(null) } catch (_: Throwable) {}
        count = 0
        seen = emptySet()
        status = "nessuno"
        turns.reset()
        if (on) take(false)
    }

    private fun take(now: Boolean) {
        letGo()
        on = now
        if (now) { usedAt = SystemClock.uptimeMillis(); front(); say(hint()) }
        hold()
        Log.i("RayNeoDesk", if (now) "joypad in mano: puntatore con la testa" else "joypad lasciato")
        onTake?.invoke(now)
    }

    private fun hold() { try { ShizukuBridge.service?.holdPad(pointing) } catch (_: Throwable) {} }

    private fun hint() = if (playing) tr("Joypad al gioco. Le due levette premute insieme lo danno al desktop", "Gamepad goes to the game. Press both sticks together to use it on the desktop")
        else tr("Guarda e clicca con A. Le due levette premute insieme danno il joypad al gioco", "Look and click with A. Press both sticks together to give the gamepad to the game")

    private var said: String? = null
    private val unsay = Runnable { said?.let { if (HoloDesk.noted(it)) HoloDesk.note(null) }; said = null }
    private fun say(text: String) {
        HoloDesk.note(text)
        said = text
        worker.removeCallbacks(unsay)
        worker.postDelayed(unsay, 6000)
    }

    private fun front() {
        turns.front(GameLook.active || if (Cinema.active) Cinema.game else PcControl.gaming)
        if (turns.playing == playing) return
        letGo()
        playing = turns.playing
        hold()
        if (playing && on) Gamepad.target()?.let { Gamepad.handOver("gioco davanti") }
        Log.i("RayNeoDesk", if (playing) "joypad al gioco" else "joypad al desktop")
    }

    /** Un gioco va a schermo intero, o ne esce. */
    private val watch: Runnable = object : Runnable {
        override fun run() {
            front()
            worker.postDelayed(this, 400)
        }
    }

    // ------------------------------------------------------------------ pulsanti

    /** Premuti dentro un sito XR: anche il rilascio va lì. */
    private val toSite = HashSet<PadKey>()
    private var dragging = false
    private var woke = false

    private fun letGo() {
        if (dragging) { dragging = false; HeadPointer.press(false); InputSender.dragEnd() }
        lx = 0f; ly = 0f; rx = 0f; ry = 0f
    }

    private val listener by lazy { object : IPadListener.Stub() {
        override fun onKey(key: Int, down: Boolean) { worker.post { key(PadKey.entries.getOrNull(key) ?: return@post, down) } }
        override fun onSticks(lx: Float, ly: Float, rx: Float, ry: Float) { worker.post { sticks(lx, ly, rx, ry) } }
    } }

    private fun key(k: PadKey, down: Boolean) {
        if (!started || count == 0) return
        if (!on) {
            // ripreso in mano dopo aver scelto le mani: il primo pulsante serve solo a questo
            if (down) take(true)
            return
        }
        usedAt = SystemClock.uptimeMillis()
        if (turns.key(k, down)) {
            front()
            say(hint())
            return
        }
        if (playing) return
        if (WebXr.takes || k in toSite) {
            // un sito XR: il joypad sono i due controller; B esce, Start apre il menu, Select ricentra
            if (down) toSite += k else toSite -= k
            when (k) {
                PadKey.B -> if (down) WebXr.leave?.invoke()
                PadKey.START -> if (down) HoloDesk.toggle()
                PadKey.SELECT -> if (down) LookAhead.recenter("joypad", patient = false)
                else -> WebXr.key(k, down)
            }
            return
        }
        AirMouse.noteInput()
        when (k) {
            PadKey.A -> if (down) {
                woke = HeadPointer.wake()
                if (woke) return
                HeadPointer.press(true)
                dragging = true
                InputSender.dragStart()
            } else if (dragging) {
                dragging = false
                HeadPointer.press(false)
                InputSender.dragEnd()
            }
            PadKey.X -> if (!down) InputSender.click(MotionEvent.BUTTON_SECONDARY)
            PadKey.B -> if (down) { if (HoloDesk.open) HoloDesk.close() else Typing.key(KeyEvent.KEYCODE_BACK) }
            PadKey.Y, PadKey.START -> if (down) HoloDesk.toggle()
            PadKey.SELECT -> if (down) LookAhead.recenter("joypad", patient = false)
            PadKey.L1 -> if (down) PcControl.onAct?.invoke(PcAct.QUIETER)
            PadKey.R1 -> if (down) PcControl.onAct?.invoke(PcAct.LOUDER)
            PadKey.L2 -> if (down) { Prefs.zoomAll(1 / 1.15f); Prefs.save() }
            PadKey.R2 -> if (down) { Prefs.zoomAll(1.15f); Prefs.save() }
            PadKey.UP -> arrow(KeyEvent.KEYCODE_DPAD_UP, down)
            PadKey.DOWN -> arrow(KeyEvent.KEYCODE_DPAD_DOWN, down)
            PadKey.LEFT -> arrow(KeyEvent.KEYCODE_DPAD_LEFT, down)
            PadKey.RIGHT -> arrow(KeyEvent.KEYCODE_DPAD_RIGHT, down)
            PadKey.L3, PadKey.R3, PadKey.MODE -> {}
        }
    }

    private fun arrow(code: Int, down: Boolean) { if (down && !HoloDesk.modal) Typing.key(code) }

    private var lx = 0f
    private var ly = 0f
    private var rx = 0f
    private var ry = 0f
    private var tickAt = 0L

    private fun sticks(x: Float, y: Float, x2: Float, y2: Float) {
        if (!pointing) return
        if (WebXr.takes) return WebXr.sticks(x, y, x2, y2)
        val still = lx == 0f && ly == 0f && rx == 0f && ry == 0f
        lx = x; ly = y; rx = x2; ry = y2
        if (still) { tickAt = SystemClock.uptimeMillis(); worker.removeCallbacks(tick); worker.post(tick) }
    }

    /** Una levetta ferma da una parte non manda più niente: il movimento va avanti da qui. */
    private val tick = object : Runnable {
        override fun run() {
            if (!pointing || (lx == 0f && ly == 0f && rx == 0f && ry == 0f)) return
            val now = SystemClock.uptimeMillis()
            val dt = ((now - tickAt) / 1000f).coerceIn(0f, 0.05f)
            tickAt = now
            usedAt = now
            if (lx != 0f || ly != 0f) {
                HeadPointer.nudge()
                Cursor.moveBy(curve(lx) * POINTER * dt, curve(ly) * POINTER * dt)
                InputSender.hover()
            }
            if (rx != 0f || ry != 0f) InputSender.scroll(-curve(ry) * WHEEL * dt, curve(rx) * WHEEL * dt)
            worker.postDelayed(this, 12)
        }
    }

    private fun curve(v: Float) = v * abs(v)

    /** Pixel e scatti di rotella al secondo, a levetta tutta spinta. */
    private const val POINTER = 1500f
    private const val WHEEL = 14f
    /** Attesa prima di riattivare le mani se il joypad si scollega durante una partita. */
    private const val DROP_GRACE_MS = 15_000L
}
