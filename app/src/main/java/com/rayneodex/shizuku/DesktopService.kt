package com.rayneodex.shizuku

import android.content.AttributionSource
import android.content.Context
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
import android.view.Surface
import com.rayneodex.IDesktopService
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
    private var virtualDisplay: VirtualDisplay? = null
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
        releaseDesktop()
        exitProcess(0)
    }

    override fun getUid(): Int = Process.myUid()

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

    override fun createDesktop(surface: Surface?, width: Int, height: Int, dpi: Int, name: String?): Int {
        synchronized(this) {
            releaseLocked()
            val dm: DisplayManager
            try {
                val ctor = DisplayManager::class.java.getDeclaredConstructor(Context::class.java)
                ctor.isAccessible = true
                dm = ctor.newInstance(ShellContext(systemContext()))
            } catch (t: Throwable) {
                error = "DisplayManager: ${t.cause ?: t}"
                return -1
            }
            val errors = StringBuilder()
            for (flags in FLAG_SETS) {
                try {
                    val vd = dm.createVirtualDisplay(name ?: "RayNeoDesk", width, height, dpi, surface, flags)
                    if (vd != null) {
                        virtualDisplay = vd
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

    override fun setSurface(surface: Surface?) {
        synchronized(this) {
            try {
                virtualDisplay?.surface = surface
            } catch (t: Throwable) {
                error = "setSurface: $t"
            }
        }
    }

    override fun releaseDesktop() {
        synchronized(this) { releaseLocked() }
    }

    private fun releaseLocked() {
        try {
            virtualDisplay?.release()
        } catch (_: Throwable) {
        }
        virtualDisplay = null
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
        val props = arrayOf(MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_MOUSE
        })
        val coords = arrayOf(MotionEvent.PointerCoords().apply {
            this.x = x
            this.y = y
            pressure = if (buttonState != 0) 1f else 0f
            size = 1f
            if (vScroll != 0f) setAxisValue(MotionEvent.AXIS_VSCROLL, vScroll)
            if (hScroll != 0f) setAxisValue(MotionEvent.AXIS_HSCROLL, hScroll)
        })
        val ev = MotionEvent.obtain(
            if (downTime > 0) downTime else now, now, action, 1, props, coords,
            0, buttonState, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0,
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

    override fun injectKey(displayId: Int, action: Int, keyCode: Int, metaState: Int): Boolean {
        val now = SystemClock.uptimeMillis()
        val ev = KeyEvent(
            now, now, action, keyCode, 0, metaState,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD,
        )
        return inject(ev, displayId)
    }

    // ---------------------------------------------------------------- comandi shell

    override fun exec(command: String?): String {
        if (command.isNullOrBlank()) return ""
        return try {
            val p = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor()
            out
        } catch (t: Throwable) {
            "errore: $t"
        }
    }

    companion object {
        private const val SHELL = "com.android.shell"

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
