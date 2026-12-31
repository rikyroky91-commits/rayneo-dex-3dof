package com.rayneodex.shizuku

import android.content.AttributionSource
import android.content.ComponentName
import android.content.Context
import android.graphics.Rect
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.graphics.Bitmap
import android.view.Surface
import android.view.SurfaceControl
import com.rayneodex.IDesktopService
import com.rayneodex.IKeyListener
import com.rayneodex.IPadListener
import com.rayneodex.IPcListener
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.lang.reflect.Method
import kotlin.system.exitProcess

/**
 * Gira dentro Shizuku come utente shell (uid 2000), senza root.
 * Crea il display virtuale "trusted" su cui parte DeX, imposta la tastiera sul telefono
 * e inietta gli eventi di mouse e tastiera su quel display.
 */
class DesktopService : IDesktopService.Stub {
    private var providedContext: Context? = null
    /** Schermi virtuali aperti, per id del display. */
    private val virtualDisplays = HashMap<Int, VirtualDisplay>()
    @Volatile private var error = ""

    constructor() : super() {
        setup()
    }

    constructor(context: Context) : super() {
        providedContext = context
        setup()
    }

    private fun setup() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) HiddenApiBypass.addHiddenApiExemptions("")
        } catch (t: Throwable) {
            error = "HiddenApiBypass: $t"
        }
    }

    override fun destroy() {
        cleanUp()
        exitProcess(0)
    }

    /** Toglie schermi e strati, restando pronto per la prossima volta. */
    fun cleanUp() {
        spatialDisplay(-1, 0, 0)
        showPointer(-1)
        coverDisplay(-1, null)
        listenVolumeKeys(null)
        pcInput(null, -1, false, false)
        gameMouse(-1)
        gamepad(-1)
        padInput(null)
        clickTargets(-1)
        fakeGlasses(null, 0, 0, 0)
        releaseDesktop()
    }

    override fun getUid(): Int = Process.myUid()

    private val targets = ScreenTargets()

    override fun pageAddress(displayId: Int): String? = synchronized(targets) {
        try { targets.address(displayId) } catch (t: Throwable) { error = "pageAddress: $t"; targets.close(); null }
    }

    override fun clickTargets(displayId: Int): IntArray = synchronized(targets) {
        try {
            if (displayId < 0) { targets.close(); IntArray(0) } else targets.read(displayId)
        } catch (t: Throwable) {
            targets.close()
            error = "bersagli: ${t.cause ?: t}"
            throw IllegalStateException(error)
        }
    }

    override fun lastError(): String = error

    // ---------------------------------------------------------------- display virtuale

    private class ShellContext(base: Context) : ContextWrapper(base) {
        override fun getPackageName(): String = SHELL
        override fun getOpPackageName(): String = SHELL
        override fun getApplicationContext(): Context = this
        override fun getAttributionSource(): AttributionSource =
            AttributionSource.Builder(Process.myUid()).setPackageName(SHELL).build()
    }

    private fun systemContext(): Context {
        providedContext?.let { return it }
        val at = Class.forName("android.app.ActivityThread")
        val current = at.getMethod("currentActivityThread").invoke(null)
        if (current != null) return at.getMethod("getSystemContext").invoke(current) as Context
        if (Looper.myLooper() == null) Looper.prepare()
        val ctor = at.getDeclaredConstructor()
        ctor.isAccessible = true
        val inst = ctor.newInstance()
        val field = at.getDeclaredField("sCurrentActivityThread")
        field.isAccessible = true
        field.set(null, inst)
        return at.getMethod("getSystemContext").invoke(inst) as Context
    }

    private fun shellDisplays(): DisplayManager {
        val ctor = DisplayManager::class.java.getDeclaredConstructor(Context::class.java)
        ctor.isAccessible = true
        return ctor.newInstance(ShellContext(systemContext()))
    }

    private var fake: VirtualDisplay? = null

    /** A parte dagli schermi del desktop: fermandolo, gli occhiali finti restano, come quelli veri. */
    override fun fakeGlasses(surface: Surface?, width: Int, height: Int, hz: Int): Int = synchronized(this) {
        fake?.release()
        fake = null
        if (surface == null) return -1
        try {
            if (Build.VERSION.SDK_INT < 34) throw IllegalStateException("serve Android 14")
            val c = android.hardware.display.VirtualDisplayConfig.Builder(com.rayneodex.desktop.FakeGlasses.NAME, width, height, 160)
                .setFlags(PUBLIC or PRESENTATION or OWN_CONTENT_ONLY or TRUSTED or OWN_DISPLAY_GROUP or ALWAYS_UNLOCKED)
                .setSurface(surface).setRequestedRefreshRate(hz.toFloat()).build()
            fake = shellDisplays().createVirtualDisplay(c)
            fake?.display?.displayId ?: -1
        } catch (t: Throwable) {
            error = "occhiali finti: ${t.cause ?: t}"
            android.util.Log.w("RayNeoDesk", error)
            -1
        }
    }

    override fun createDesktop(surface: Surface?, width: Int, height: Int, dpi: Int, name: String?): Int {
        synchronized(this) {
            val dm: DisplayManager
            try {
                dm = shellDisplays()
            } catch (t: Throwable) {
                error = "DisplayManager: ${t.cause ?: t}"
                return -1
            }
            val errors = StringBuilder()
            for (flags in FLAG_SETS) {
                try {
                    val vd = dm.createVirtualDisplay(name ?: "RayNeoDesk", width, height, dpi, surface, flags)
                    if (vd != null) {
                        virtualDisplays[vd.display.displayId] = vd
                        error = if (errors.isEmpty()) "" else "flag ridotti: $errors"
                        return vd.display.displayId
                    }
                } catch (t: Throwable) {
                    errors.append("[flag $flags: ${t.cause ?: t}] ")
                }
            }
            error = "createVirtualDisplay fallito: $errors"
            return -1
        }
    }

    override fun setSurface(displayId: Int, surface: Surface?) {
        synchronized(this) {
            try {
                virtualDisplays[displayId]?.surface = surface
            } catch (t: Throwable) {
                error = "setSurface: $t"
            }
        }
    }

    override fun releaseDesktop() {
        synchronized(this) { releaseLocked() }
    }

    private fun releaseLocked() {
        for (vd in virtualDisplays.values) {
            try {
                vd.release()
            } catch (_: Throwable) {
            }
        }
        for (id in virtualDisplays.keys) { removeButtons(id); removeBars(id) }
        virtualDisplays.clear()
    }

    override fun releaseScreen(displayId: Int) {
        synchronized(this) {
            try {
                removeButtons(displayId)
                removeBars(displayId)
                virtualDisplays.remove(displayId)?.release()
            } catch (t: Throwable) {
                error = "releaseScreen: $t"
            }
        }
    }

    override fun moveTask(taskId: Int, displayId: Int): String = try {
        atmCall("moveRootTaskToDisplay", taskId, displayId)
        try { atmCall("setFocusedTask", taskId) } catch (_: Throwable) {}
        "ok"
    } catch (t: Throwable) {
        "errore: ${t.cause ?: t}".also { error = it }
    }

    override fun bringFromPhone(ownTask: Int, displayId: Int): Int = try {
        val rows = (atmCall("getAllRootTaskInfosOnDisplay", 0) as List<*>).filterNotNull().map { info ->
            PhoneStray.Row(
                readField(info, "taskId") as? Int ?: -1,
                callGetter(info, "getActivityType") as? Int ?: 0,
                (readField(info, "visible") ?: readField(info, "isVisible")) as? Boolean ?: false,
                ((readField(info, "topActivity") ?: readField(info, "baseActivity")) as? ComponentName)?.packageName ?: "",
            )
        }
        val stray = PhoneStray.pick(rows, ownTask)
        if (stray == null) 0 else {
            atmCall("moveRootTaskToDisplay", stray.task, displayId)
            stray.task
        }
    } catch (t: Throwable) {
        error = "bringFromPhone: ${t.cause ?: t}"
        -1
    }

    override fun refit(taskId: Int): String = try {
        val shape = PhoneStray.shape(exec("dumpsys activity activities"), taskId)
        when {
            shape == null -> "errore: finestra $taskId non trovata"
            !shape.old -> "già a posto"
            shape.uid < 0 || PhoneStray.playing(exec("dumpsys audio"), shape.uid) -> "lasciata com'è: sta suonando"
            else -> {
                // è quello che fa Android quando si tocca «riavvia per una vista migliore»: riparte solo la schermata davanti, con ciò che aveva salvato
                val organizer = atmCall("getWindowOrganizerController")!!.let { o -> o.javaClass.methods.first { it.name == "getTaskOrganizerController" }.invoke(o) }!!
                organizer.javaClass.methods.first { it.name == "restartTaskTopActivityProcessIfVisible" }.invoke(organizer, token(taskId))
                Thread.sleep(2500)
                val after = PhoneStray.shape(exec("dumpsys activity activities"), taskId)
                when {
                    after == null -> "errore: ripartendo si è chiusa"
                    after.old -> "errore: non è ripartita"
                    else -> "ok"
                }
            }
        }
    } catch (t: Throwable) {
        "errore: ${t.cause ?: t}"
    }

    // ---------------------------------------------------------------- tastiera sul telefono

    override fun setImePolicy(displayId: Int, policy: Int): String {
        return try {
            val sm = Class.forName("android.os.ServiceManager")
            val binder = sm.getMethod("getService", String::class.java).invoke(null, "window") as IBinder
            val stub = Class.forName("android.view.IWindowManager\$Stub")
            val wm = stub.getMethod("asInterface", IBinder::class.java).invoke(null, binder)
            wm!!.javaClass.getMethod("setDisplayImePolicy", Int::class.java, Int::class.java)
                .invoke(wm, displayId, policy)
            "ok"
        } catch (t: Throwable) {
            "errore: ${t.cause ?: t}"
        }
    }

    // ---------------------------------------------------------------- input

    private val injectMethod: Pair<Any, Method>? by lazy {
        try {
            val c = Class.forName("android.hardware.input.InputManagerGlobal")
            val inst = c.getMethod("getInstance").invoke(null)!!
            inst to c.getMethod("injectInputEvent", InputEvent::class.java, Int::class.java)
        } catch (_: Throwable) {
            try {
                val c = Class.forName("android.hardware.input.InputManager")
                val getInstance = c.getDeclaredMethod("getInstance")
                getInstance.isAccessible = true
                val inst = getInstance.invoke(null)!!
                inst to c.getMethod("injectInputEvent", InputEvent::class.java, Int::class.java)
            } catch (t: Throwable) {
                error = "injectInputEvent non disponibile: $t"
                null
            }
        }
    }

    private val setDisplayId: Method? by lazy {
        try {
            InputEvent::class.java.getMethod("setDisplayId", Int::class.java)
        } catch (t: Throwable) {
            error = "setDisplayId: $t"
            null
        }
    }

    private val setActionButton: Method? by lazy {
        try {
            MotionEvent::class.java.getMethod("setActionButton", Int::class.java)
        } catch (t: Throwable) {
            null
        }
    }

    private fun inject(event: InputEvent, displayId: Int): Boolean {
        val im = injectMethod ?: return false
        return try {
            setDisplayId?.invoke(event, displayId)
            im.second.invoke(im.first, event, 0) as Boolean // 0 = asincrono
        } catch (t: Throwable) {
            error = "inject: ${t.cause ?: t}"
            false
        }
    }

    override fun injectMouse(
        displayId: Int, action: Int, x: Float, y: Float, buttonState: Int,
        actionButton: Int, vScroll: Float, hScroll: Float, downTime: Long,
    ): Boolean {
        val now = SystemClock.uptimeMillis()
        pointer?.let { p ->
            if (p.displayId == displayId) try { p.moveTo(x, y) } catch (t: Throwable) { error = "freccia: $t" }
        }
        val props = arrayOf(MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_MOUSE
        })
        val at = onScreen(displayId, x, y)
        val coords = arrayOf(MotionEvent.PointerCoords().apply {
            this.x = at[0]
            this.y = at[1]
            pressure = if (buttonState != 0) 1f else 0f
            size = 1f
            if (vScroll != 0f) setAxisValue(MotionEvent.AXIS_VSCROLL, vScroll)
            if (hScroll != 0f) setAxisValue(MotionEvent.AXIS_HSCROLL, hScroll)
        })
        val ev = MotionEvent.obtain(
            if (downTime > 0) downTime else now, now, action, 1, props, coords,
            pc?.meta ?: 0, buttonState, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0,
        )
        try {
            if (actionButton != 0) setActionButton?.invoke(ev, actionButton)
            return inject(ev, displayId)
        } catch (t: Throwable) {
            error = "mouse: ${t.cause ?: t}"
            return false
        } finally {
            ev.recycle()
        }
    }

    @Volatile private var pointer: PointerLayer? = null

    @Synchronized
    override fun showPointer(displayId: Int): String {
        pointer?.let { p ->
            pointer = null
            try { p.release() } catch (t: Throwable) { error = "freccia: $t" }
        }
        if (displayId < 0) return "ok"
        return try {
            pointer = PointerLayer(displayId).also { p -> spatial?.let { if (it.displayId == displayId) p.attach(it.content) } }
            "ok"
        } catch (t: Throwable) {
            "errore: ${t.cause ?: t}"
        }
    }

    @Volatile private var spatial: SpatialLayer? = null

    /** Punto del display da toccare perché il clic arrivi a [x],[y] dell'app: col Cinema in 3DoF l'immagine è spostata. */
    private fun onScreen(displayId: Int, x: Float, y: Float): FloatArray =
        spatial?.takeIf { it.displayId == displayId }?.place(x, y) ?: floatArrayOf(x, y)

    @Synchronized
    override fun spatialDisplay(displayId: Int, width: Int, height: Int): String = try {
        spatial?.let { s ->
            spatial = null
            // prima la freccia: chiudendo lo strato sparirebbe con lui
            pointer?.let { if (it.displayId == s.displayId) it.attach(null) }
            s.release()
        }
        if (displayId >= 0) {
            val s = SpatialLayer(displayId, width, height)
            spatial = s
            pointer?.let { if (it.displayId == displayId) it.attach(s.content) }
        }
        "ok"
    } catch (t: Throwable) {
        "errore: ${t.cause ?: t}".also { error = it }
    }

    override fun moveSpatial(show: Boolean, m: FloatArray?) {
        if (m == null || m.size < 6) return
        // un ritardo qui fa scattare il video: passa davanti al resto, poi il thread torna com'era
        val tid = Process.myTid()
        val before = try { Process.getThreadPriority(tid) } catch (_: Throwable) { 0 }
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
        } catch (_: Throwable) {
        }
        try {
            spatial?.move(show, m[0], m[1], m[2], m[3], m[4], m[5])
        } catch (t: Throwable) {
            error = "cinema 3DoF: ${t.cause ?: t}"
        }
        try {
            Process.setThreadPriority(before)
        } catch (_: Throwable) {
        }
    }

    @Synchronized
    override fun setRoom(room: SurfaceControl?, bw: Int, bh: Int): String = try {
        spatial?.setRoom(room!!, bw, bh)?.let { "ok" } ?: "errore: Cinema non in 3DoF"
    } catch (t: Throwable) {
        "errore: ${t.cause ?: t}".also { error = it }
    }

    override fun sampleVideo(cols: Int, rows: Int): IntArray = try {
        spatial?.colors(cols, rows) ?: IntArray(0)
    } catch (t: Throwable) {
        error = "colori del video: ${t.cause ?: t}"
        IntArray(0)
    }

    // ---------------------------------------------------------------- strati sopra a tutto, tasti volume, fuoco

    private var cover: CoverLayer? = null
    private val buttons = HashMap<Int, List<ButtonLayer>>()
    private var volumeKeys: VolumeKeys? = null

    override fun coverDisplay(displayId: Int, content: SurfaceControl?): String = synchronized(buttons) {
        try {
            cover?.release()
            cover = null
            if (displayId >= 0 && content != null) cover = CoverLayer(displayId, content)
            "ok"
        } catch (t: Throwable) {
            "errore: ${t.cause ?: t}".also { error = it }
        }
    }

    private fun removeButtons(displayId: Int) = synchronized(buttons) {
        buttons.remove(displayId)?.forEach { try { it.release() } catch (_: Throwable) {} }
    }

    override fun showButtons(displayId: Int, xy: IntArray, images: Array<Bitmap>): String = synchronized(buttons) {
        try {
            removeButtons(displayId)
            for ((i, image) in images.withIndex()) {
                buttons[displayId] = buttons[displayId].orEmpty() + ButtonLayer(displayId, xy[2 * i], xy[2 * i + 1], image)
            }
            "ok"
        } catch (t: Throwable) {
            "errore: ${t.cause ?: t}".also { error = it }
        }
    }

    private val bars = HashMap<Int, HashMap<Int, SpriteLayer>>()

    private fun removeBars(displayId: Int) = synchronized(buttons) {
        bars.remove(displayId)?.values?.forEach { try { it.release() } catch (_: Throwable) {} }
    }

    override fun showBars(displayId: Int, ids: IntArray, rects: IntArray, images: Array<Bitmap?>): String = synchronized(buttons) {
        try {
            val here = bars.getOrPut(displayId) { HashMap() }
            for (id in here.keys.toList()) if (id !in ids) here.remove(id)?.release()
            for ((i, id) in ids.withIndex()) {
                images[i]?.let { image ->
                    val old = here.remove(id)
                    here[id] = SpriteLayer(displayId, image)
                    old?.release()
                }
                val s = here[id] ?: throw IllegalStateException("manca l'immagine di $id")
                s.place(rects[4 * i], rects[4 * i + 1], rects[4 * i + 2], rects[4 * i + 3])
            }
            "ok"
        } catch (t: Throwable) {
            removeBars(displayId)
            "errore: ${t.cause ?: t}".also { error = it }
        }
    }

    private var panel: PanelLayer? = null

    override fun showPanel(displayId: Int, x: Int, y: Int, image: Bitmap?): String = synchronized(buttons) {
        try {
            val old = panel
            if (old != null && (image == null || old.displayId != displayId || old.width != image.width || old.height != image.height)) {
                panel = null
                old.release()
            }
            if (image != null) (panel ?: PanelLayer(displayId, image.width, image.height).also { panel = it }).show(x, y, image)
            "ok"
        } catch (t: Throwable) {
            "errore: ${t.cause ?: t}".also { error = it }
        }
    }

    override fun movePanelDot(x: Float, y: Float) = synchronized(buttons) {
        try { panel?.dot(x, y) } catch (_: Throwable) {}
        Unit
    }

    override fun listenVolumeKeys(listener: IKeyListener?): String = synchronized(buttons) {
        volumeKeys?.stop()
        volumeKeys = null
        if (listener == null) return "ok"
        val devices = VolumeKeys.devices(exec("getevent -lp 2>/dev/null"))
        if (devices.isEmpty()) return "errore: tasti volume non trovati"
        volumeKeys = VolumeKeys(listener, devices)
        "ok"
    }

    // ---------------------------------------------------------------- mouse, tastiera e joypad

    private val pcLock = Any()
    @Volatile private var pc: PcInput? = null
    @Volatile private var mouse: GameMouse? = null
    private var pad: Uhid? = null

    override fun pcInput(listener: IPcListener?, displayId: Int, mouse: Boolean, keyboard: Boolean): String = synchronized(pcLock) {
        if (listener == null || (!mouse && !keyboard)) {
            pc?.stop()
            pc = null
            return "0 0"
        }
        return try {
            val found = PcDevice.parse(exec("getevent -pil 2>/dev/null"))
                .map { it.only(mouse, keyboard) }.filter { it.mouse || it.keyboard || it.extra }
            var p = pc
            if (p != null && p.same(listener, found)) p.aim(displayId)
            else {
                p?.stop()
                pc = null
                p = PcInput(listener, found, displayId)
                p.game = this.mouse
                p.gameKeys = gameKeysOn
                pc = p
            }
            "${p.mice} ${p.keyboards} ${p.problem}".trim()
        } catch (t: Throwable) {
            error = "mouse e tastiera: ${t.cause ?: t}"
            "0 0 $error"
        }
    }

    override fun aimKeyboard(displayId: Int): String = synchronized(pcLock) { pc?.aim(displayId) ?: "ok" }

    @Volatile private var gameKeysOn = false

    override fun gameKeys(on: Boolean) {
        gameKeysOn = on
        pc?.gameKeys = on
    }

    override fun pointerCaptured(): Boolean = PointerCapture.on(exec("dumpsys input | grep -i 'pointer *capture'"))

    override fun gameMouse(displayId: Int): String = synchronized(pcLock) {
        pc?.game = null
        mouse?.close()
        mouse = null
        if (displayId < 0) return "ok"
        return try {
            val m = GameMouse(displayId)
            mouse = m
            pc?.game = m
            if (m.link == "ok") "ok" else "ok, ma ${m.link}"
        } catch (t: Throwable) {
            "errore: ${t.cause ?: t}".also { error = it }
        }
    }

    override fun moveGameMouse(dx: Float, dy: Float, wheel: Float, hWheel: Float) {
        try { mouse?.move(dx, dy, wheel, hWheel) } catch (t: Throwable) { error = "mouse finto: $t" }
    }

    override fun gameButton(button: Int, down: Boolean) {
        try { mouse?.button(button, down) } catch (t: Throwable) { error = "mouse finto: $t" }
    }

    override fun gamepad(displayId: Int): String = synchronized(pcLock) {
        val port = "${PcDevice.PORT}joypad"
        pad?.close()
        pad = null
        DisplayLink.clear(port)
        if (displayId < 0) return "ok"
        return try {
            val link = DisplayLink.set(port, displayId)
            pad = Uhid(HidPad.ID, port, HidPad.DESCRIPTOR)
            if (link == "ok") "ok" else "ok, ma $link"
        } catch (t: Throwable) {
            "errore: ${t.cause ?: t}".also { error = it }
        }
    }

    override fun moveGamepad(sticks: FloatArray?, buttons: Int, hatX: Int, hatY: Int) {
        if (sticks == null || sticks.size < 6) return
        try {
            pad?.send(HidPad.report(sticks[0], sticks[1], sticks[2], sticks[3], sticks[4], sticks[5], buttons, hatX, hatY))
        } catch (t: Throwable) {
            error = "joypad finto: $t"
        }
    }

    @Volatile private var pads: PadInput? = null

    override fun padInput(listener: IPadListener?): String = synchronized(pcLock) {
        val hold = pads?.hold == true
        pads?.stop()
        pads = null
        if (listener == null) return "0"
        return try {
            val found = PadDevice.parse(exec("getevent -pi 2>/dev/null"))
            if (found.isEmpty()) return "0"
            val dump = exec("dumpsys input")
            pads = PadInput(listener, found, found.map { d ->
                java.io.File(PadDevice.layout(dump, d.path) ?: "/system/usr/keylayout/Generic.kl").readText()
            }).also { it.hold = hold }
            "${found.size} (${found.joinToString { it.name }})"
        } catch (t: Throwable) {
            "errore: ${t.cause ?: t}"
        }
    }

    override fun holdPad(on: Boolean) { pads?.hold = on }

    override fun focusPhone(taskId: Int): String = when {
        "mInputShown=true" in exec("dumpsys input_method | grep -m1 mInputShown=") -> "scrittura"
        focusTask(taskId) -> "ok"
        else -> "errore: $error"
    }

    override fun injectPinch(displayId: Int, phase: Int, x: Float, y: Float, half: Float, downTime: Long): Boolean {
        val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        return when (phase) {
            0 -> touch(displayId, MotionEvent.ACTION_DOWN, 1, x, y, half, downTime) &&
                touch(displayId, MotionEvent.ACTION_POINTER_DOWN or second, 2, x, y, half, downTime)
            1 -> touch(displayId, MotionEvent.ACTION_MOVE, 2, x, y, half, downTime)
            else -> touch(displayId, MotionEvent.ACTION_POINTER_UP or second, 2, x, y, half, downTime) &&
                touch(displayId, MotionEvent.ACTION_UP, 1, x, y, half, downTime)
        }
    }

    private fun touch(displayId: Int, action: Int, count: Int, x: Float, y: Float, half: Float, downTime: Long): Boolean {
        val props = Array(count) { i ->
            MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER }
        }
        val coords = Array(count) { i ->
            MotionEvent.PointerCoords().apply {
                val at = onScreen(displayId, if (i == 0) x - half else x + half, y)
                this.x = at[0]
                this.y = at[1]
                pressure = 1f
                size = 1f
            }
        }
        val ev = MotionEvent.obtain(
            downTime, SystemClock.uptimeMillis(), action, count, props, coords,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        try {
            return inject(ev, displayId)
        } finally {
            ev.recycle()
        }
    }

    override fun injectTouch(displayId: Int, action: Int, ids: IntArray?, xy: FloatArray?, downTime: Long): Boolean {
        if (ids == null || xy == null || ids.isEmpty() || xy.size < ids.size * 2) return false
        val props = Array(ids.size) { i -> MotionEvent.PointerProperties().apply { id = ids[i]; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(ids.size) { i ->
            MotionEvent.PointerCoords().apply {
                val at = onScreen(displayId, xy[i * 2], xy[i * 2 + 1])
                x = at[0]
                y = at[1]
                pressure = 1f
                size = 1f
            }
        }
        val ev = MotionEvent.obtain(
            downTime, SystemClock.uptimeMillis(), action, ids.size, props, coords,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        try {
            return inject(ev, displayId)
        } finally {
            ev.recycle()
        }
    }

    override fun injectKey(displayId: Int, action: Int, keyCode: Int, metaState: Int): Boolean {
        val now = SystemClock.uptimeMillis()
        val ev = KeyEvent(
            now, now, action, keyCode, 0, metaState,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD,
        )
        return inject(ev, displayId)
    }

    // ---------------------------------------------------------------- finestre

    private val atm: Any? by lazy {
        try {
            Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null)
        } catch (t: Throwable) {
            error = "ActivityTaskManager: $t"
            null
        }
    }

    private fun atmCall(name: String, vararg args: Any?): Any? {
        val service = atm ?: throw IllegalStateException("ActivityTaskManager non disponibile")
        val m = service.javaClass.methods.firstOrNull { it.name == name && it.parameterTypes.size == args.size }
            ?: throw NoSuchMethodException(name)
        return m.invoke(service, *args)
    }

    private fun readField(o: Any, name: String): Any? {
        var c: Class<*>? = o.javaClass
        while (c != null) {
            try {
                val f = c.getDeclaredField(name)
                f.isAccessible = true
                return f.get(o)
            } catch (_: NoSuchFieldException) {
            }
            c = c.superclass
        }
        return null
    }

    private fun callGetter(o: Any, name: String): Any? {
        var c: Class<*>? = o.javaClass
        while (c != null) {
            try {
                val m = c.getDeclaredMethod(name)
                m.isAccessible = true
                return m.invoke(o)
            } catch (_: NoSuchMethodException) {
            }
            c = c.superclass
        }
        return null
    }

    override fun listWindows(displayId: Int): String {
        try {
            val list = atmCall("getAllRootTaskInfosOnDisplay", displayId) as List<*>
            val sb = StringBuilder()
            for (info in list) {
                if (info == null) continue
                val taskId = readField(info, "taskId") as? Int ?: continue
                val bounds = readField(info, "bounds") as? Rect ?: Rect()
                val visible = (readField(info, "visible") ?: readField(info, "isVisible")) as? Boolean ?: true
                val mode = callGetter(info, "getWindowingMode") as? Int ?: 0
                val type = callGetter(info, "getActivityType") as? Int ?: 0
                val top = (readField(info, "topActivity") ?: readField(info, "baseActivity")) as? ComponentName
                sb.append(taskId).append('|').append(mode).append('|').append(type).append('|')
                    .append(if (visible) 1 else 0).append('|')
                    .append(bounds.left).append(',').append(bounds.top).append(',')
                    .append(bounds.right).append(',').append(bounds.bottom).append('|')
                    .append(top?.packageName ?: "").append('|').append(top?.className ?: "").append('\n')
            }
            return sb.toString()
        } catch (t: Throwable) {
            error = "listWindows (riflessione): ${t.cause ?: t}"
            return listWindowsFromDumpsys(displayId)
        }
    }

    /** Ripiego: legge "dumpsys activity activities". */
    private fun listWindowsFromDumpsys(displayId: Int): String {
        val text = exec("dumpsys activity activities")
        val sb = StringBuilder()
        var inDisplay = false
        var pending: String? = null
        var pkg = ""
        val taskRe = Regex("""^ {2}\* Task\{\S+ #(\d+)(?: type=(\w+))?.*?visible=(true|false).*?mode=([\w-]+)""")
        val pkgRe = Regex("""[AI]=(?:\d+:)?([\w.]+)""")
        val boundsRe = Regex("""mBounds=Rect\((-?\d+), (-?\d+) - (-?\d+), (-?\d+)\)""")
        for (line in text.lineSequence()) {
            if (line.startsWith("Display #")) {
                inDisplay = line.startsWith("Display #$displayId ")
                pending = null
                continue
            }
            if (!inDisplay) continue
            val t = taskRe.find(line)
            if (t != null) {
                val mode = when (t.groupValues[4]) {
                    "fullscreen" -> 1; "pinned" -> 2; "freeform" -> 5; "multi-window" -> 6; else -> 0
                }
                val type = when (t.groupValues[2]) {
                    "standard" -> 1; "home" -> 2; "recents" -> 3; "assistant" -> 4; else -> 0
                }
                val vis = if (t.groupValues[3] == "true") 1 else 0
                // la riga si completa quando si trovano i bounds (righe successive)
                pending = "${t.groupValues[1]}|$mode|$type|$vis|"
                pkg = pkgRe.find(line)?.groupValues?.get(1) ?: ""
                continue
            }
            val p = pending ?: continue
            val b = boundsRe.find(line) ?: continue
            sb.append(p).append(b.groupValues[1]).append(',').append(b.groupValues[2]).append(',')
                .append(b.groupValues[3]).append(',').append(b.groupValues[4]).append('|')
                .append(pkg).append('\n')
            pending = null
        }
        return sb.toString()
    }

    override fun resizeTask(taskId: Int, left: Int, top: Int, right: Int, bottom: Int): Boolean {
        return try {
            // 1 = RESIZE_MODE_USER (mantiene la finestra durante il ridimensionamento)
            atmCall("resizeTask", taskId, Rect(left, top, right, bottom), 1) as? Boolean ?: true
        } catch (t: Throwable) {
            error = "resizeTask: ${t.cause ?: t}"
            !exec("am task resize $taskId $left $top $right $bottom").contains("rror")
        }
    }

    override fun setTaskMode(taskId: Int, mode: Int, left: Int, top: Int, right: Int, bottom: Int): Boolean {
        return try {
            applyMode(taskId, mode, Rect(left, top, right, bottom))
            true
        } catch (t: Throwable) {
            error = "setTaskMode: ${t.cause ?: t}"
            false
        }
    }

    override fun focusTask(taskId: Int): Boolean {
        return try {
            atmCall("setFocusedTask", taskId)
            true
        } catch (t: Throwable) {
            error = "setFocusedTask: ${t.cause ?: t}"
            false
        }
    }

    override fun focusDisplay(displayId: Int): Boolean {
        if (displayId < 0) return false
        return try {
            val sm = Class.forName("android.os.ServiceManager")
            val binder = sm.getMethod("getService", String::class.java).invoke(null, "window") as? IBinder ?: return false
            val stub = Class.forName("android.view.IWindowManager\$Stub")
            val wm = stub.getMethod("asInterface", IBinder::class.java).invoke(null, binder) ?: return false
            var ok = false
            for (name in arrayOf("moveDisplayToTop", "setFocusedDisplay")) {
                try {
                    wm.javaClass.getMethod(name, Int::class.java).invoke(wm, displayId)
                    ok = true
                } catch (_: Throwable) {
                }
            }
            ok
        } catch (t: Throwable) {
            error = "focusDisplay: ${t.cause ?: t}"
            false
        }
    }

    override fun removeTask(taskId: Int): Boolean {
        return try {
            atmCall("removeTask", taskId) as? Boolean ?: true
        } catch (t: Throwable) {
            error = "removeTask: ${t.cause ?: t}"
            false
        }
    }

    override fun minimizeTask(taskId: Int): String {
        val errors = ArrayList<String>()
        // 1) com.samsung.android.multiwindow.MultiWindowManager (API usata da DeX)
        try {
            val cls = Class.forName("com.samsung.android.multiwindow.MultiWindowManager")
            val inst = try {
                cls.getMethod("getInstance").invoke(null)
            } catch (_: NoSuchMethodException) {
                cls.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
            }
            val m = cls.methods.firstOrNull { it.name == "minimizeTaskById" && it.parameterTypes.size == 1 }
                ?: throw NoSuchMethodException("minimizeTaskById")
            m.invoke(inst, taskId)
            return "ok"
        } catch (t: Throwable) {
            errors += "MultiWindowManager: ${t.cause ?: t}"
        }
        // 2) direttamente sul binder multitasking dell'ActivityTaskManager
        try {
            val getter = atm?.javaClass?.methods?.firstOrNull { it.name == "getMultiTaskingBinder" && it.parameterTypes.isEmpty() }
                ?: throw NoSuchMethodException("getMultiTaskingBinder")
            val binder = getter.invoke(atm) ?: throw IllegalStateException("binder nullo")
            val m = binder.javaClass.methods.firstOrNull { it.name == "minimizeTaskById" && it.parameterTypes.size == 1 }
                ?: throw NoSuchMethodException("IMultiTaskingBinder.minimizeTaskById")
            m.invoke(binder, taskId)
            return "ok"
        } catch (t: Throwable) {
            errors += "IMultiTaskingBinder: ${t.cause ?: t}"
        }
        // 3) telefoni senza le funzioni di Samsung: la finestra va dietro alla scrivania dell'app
        if (!Build.MANUFACTURER.equals("samsung", ignoreCase = true)) try {
            applyMode(taskId, 0, front = false)
            return "ok"
        } catch (t: Throwable) {
            errors += "in fondo: ${t.cause ?: t}"
        }
        error = errors.joinToString("; ")
        return error
    }

    /**
     * Finestra ↔ schermo intero, portandola davanti. `setTaskWindowingMode` non esiste più: si passa da una transazione delle
     * finestre, e deve essere una **transizione**: con `applyTransaction` SystemUI non se ne accorge e l'immagine resta
     * ritagliata alle misure di prima.
     */
    private fun applyMode(taskId: Int, mode: Int, bounds: Rect = Rect(), front: Boolean = true) {
        val token = token(taskId)
        val type = Class.forName("android.window.WindowContainerTransaction")
        val change = type.getConstructor().newInstance()
        val tokenType = Class.forName("android.window.WindowContainerToken")
        // 0 = resta com'è, cambia solo l'ordine
        if (mode != 0) type.getMethod("setWindowingMode", tokenType, Int::class.java).invoke(change, token, mode)
        // a tutto schermo le misure della finestra non devono restare
        if (mode == 1 || !bounds.isEmpty) {
            type.getMethod("setBounds", tokenType, Rect::class.java).invoke(change, token, if (mode == 1) Rect() else bounds)
        }
        type.getMethod("reorder", tokenType, Boolean::class.java).invoke(change, token, front)
        val organizer = atmCall("getWindowOrganizerController") ?: throw IllegalStateException("WindowOrganizer assente")
        val start = organizer.javaClass.methods.firstOrNull { it.name == "startNewTransition" && it.parameterTypes.size == 2 }
        if (start != null) start.invoke(organizer, TRANSIT_CHANGE, change)
        else organizer.javaClass.methods.first { it.name == "applyTransaction" && it.parameterTypes.size == 1 }.invoke(organizer, change)
    }

    private fun token(taskId: Int): Any {
        val all = try { atmCall("getTasks", 200, false, false, -1) } catch (_: NoSuchMethodException) { atmCall("getTasks", 200, false, false) } // Android 12
        val info = (all as List<*>).firstOrNull { it != null && readField(it, "taskId") == taskId }
            ?: throw IllegalStateException("finestra $taskId assente")
        return readField(info, "token") ?: throw IllegalStateException("finestra $taskId senza token")
    }

    /** Una finestra e il gruppo che la contiene ([root] == [id] se è da sola). */
    private class AppTask(val id: Int, val root: Int, val display: Int, val mode: Int)

    private fun findTask(pkg: String): AppTask? {
        for (info in atmCall("getAllRootTaskInfos") as List<*>) {
            if (info == null) continue
            @Suppress("UNCHECKED_CAST")
            val names = readField(info, "childTaskNames") as? Array<String>
            val id = TaskPick.find(names, readField(info, "childTaskIds") as? IntArray, pkg)
            if (id < 0) continue
            return AppTask(
                id, readField(info, "taskId") as Int,
                (readField(info, "displayId") ?: callGetter(info, "getDisplayId")) as? Int ?: -1,
                callGetter(info, "getWindowingMode") as? Int ?: 0,
            )
        }
        return null
    }

    /**
     * Porta la sola finestra di [pkg] sul display, a tutto schermo. Prima la si toglie dal «Desk» di DeX: spostando il
     * gruppo si trascinavano sugli occhiali anche le altre app, e il video restava in una finestra.
     */
    override fun moveAppToDisplay(pkg: String?, displayId: Int): String {
        if (pkg.isNullOrEmpty()) return "pacchetto vuoto"
        return try {
            var task = findTask(pkg) ?: return "nessuna finestra di $pkg"
            val from = task.display
            var steps = 0
            while (steps < 5 && !(task.root == task.id && task.display == displayId && task.mode == 1)) {
                steps++
                when {
                    task.root != task.id -> exec("dumpsys activity service SystemUIService WMShell desktopmode moveTaskOutOfDesk ${task.id}")
                    task.display != displayId -> atmCall("moveRootTaskToDisplay", task.id, displayId)
                    else -> applyMode(task.id, 1)
                }
                Thread.sleep(400)
                task = findTask(pkg) ?: return "finestra di $pkg chiusa"
            }
            try { atmCall("setFocusedTask", task.id) } catch (_: Throwable) {}
            val full = task.root == task.id && task.mode == 1
            if (task.display != displayId) "errore: rimasta sul display ${task.display}"
            else "ok ${task.id} (dal display $from, $steps passi${if (full) "" else ", in finestra"})"
        } catch (t: Throwable) {
            "errore: ${t.cause ?: t}".also { error = it }
        }
    }

    override fun setDisplayWindowingMode(displayId: Int, mode: Int): String {
        return try {
            val sm = Class.forName("android.os.ServiceManager")
            val binder = sm.getMethod("getService", String::class.java).invoke(null, "window") as IBinder
            val stub = Class.forName("android.view.IWindowManager\$Stub")
            val wm = stub.getMethod("asInterface", IBinder::class.java).invoke(null, binder)
            wm!!.javaClass.getMethod("setWindowingMode", Int::class.java, Int::class.java)
                .invoke(wm, displayId, mode)
            "ok"
        } catch (t: Throwable) {
            "errore: ${t.cause ?: t}"
        }
    }

    // ---------------------------------------------------------------- comandi shell

    override fun exec(command: String?): String {
        if (command.isNullOrBlank()) return ""
        return runProcess(listOf("sh", "-c", command))
    }

    override fun launchComponent(displayId: Int, component: String?, windowingMode: Int): String {
        if (displayId < 0 || component.isNullOrBlank()) return "errore: parametri non validi"
        return runProcess(
            listOf(
                "am", "start",
                "--display", displayId.toString(),
                "--windowingMode", windowingMode.toString(),
                "-n", component,
            ),
        )
    }

    private fun runProcess(argv: List<String>): String {
        return try {
            val p = ProcessBuilder(argv).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor()
            out
        } catch (t: Throwable) {
            "errore: $t"
        }
    }

    companion object {
        private const val SHELL = "com.android.shell"
        private const val TRANSIT_CHANGE = 6  // WindowManager.TRANSIT_CHANGE (nascosto)

        // Valori di DisplayManager.VIRTUAL_DISPLAY_FLAG_* (alcuni sono nascosti nell'SDK).
        private const val PUBLIC = 1
        private const val PRESENTATION = 1 shl 1
        private const val OWN_CONTENT_ONLY = 1 shl 3
        private const val SUPPORTS_TOUCH = 1 shl 6
        private const val ROTATES_WITH_CONTENT = 1 shl 7
        private const val SHOULD_SHOW_SYSTEM_DECORATIONS = 1 shl 9
        private const val TRUSTED = 1 shl 10
        private const val OWN_DISPLAY_GROUP = 1 shl 11
        private const val ALWAYS_UNLOCKED = 1 shl 12
        private const val TOUCH_FEEDBACK_DISABLED = 1 shl 13
        private const val OWN_FOCUS = 1 shl 14

        // Stessi flag con cui DeX è partito nella prova con scrcpy, senza DESTROY_CONTENT_ON_REMOVAL:
        // così chiudendo il desktop le app tornano sul telefono invece di chiudersi.
        private const val BASE = PUBLIC or PRESENTATION or OWN_CONTENT_ONLY or SUPPORTS_TOUCH or
            ROTATES_WITH_CONTENT or SHOULD_SHOW_SYSTEM_DECORATIONS or TRUSTED

        private val FLAG_SETS = intArrayOf(
            BASE or OWN_DISPLAY_GROUP or ALWAYS_UNLOCKED or TOUCH_FEEDBACK_DISABLED or OWN_FOCUS,
            BASE or OWN_DISPLAY_GROUP or ALWAYS_UNLOCKED or TOUCH_FEEDBACK_DISABLED,
            BASE,
        )
    }
}
