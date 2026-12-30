package com.rayneodex.shizuku

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.graphics.Rect
import android.os.HandlerThread
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Dove sono icone e pulsanti su uno schermo, come li vede chi usa l'accessibilità. Collegato solo mentre servono le mani
 * (niente servizio da attivare nelle impostazioni di Android) e si leggono solo i riquadri, mai i testi; unica eccezione
 * l'indirizzo della pagina, quando la si vuole aprire nei Siti XR ([address]).
 */
internal class ScreenTargets {
    private var ui: UiAutomation? = null
    private var thread: HandlerThread? = null

    private fun connect(): UiAutomation {
        ui?.let { return it }
        val th = HandlerThread("bersagli").apply { start() }
        val link = Class.forName("android.app.UiAutomationConnection").getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        val u = UiAutomation::class.java
            .getDeclaredConstructor(Looper::class.java, Class.forName("android.app.IUiAutomationConnection"))
            .apply { isAccessible = true }.newInstance(th.looper, link) as UiAutomation
        UiAutomation::class.java.getDeclaredMethod("connect", Int::class.javaPrimitiveType).apply { isAccessible = true }
            .invoke(u, UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        u.serviceInfo = u.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
            eventTypes = AccessibilityEvent.TYPE_WINDOWS_CHANGED or AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        }
        ui = u
        thread = th
        return u
    }

    fun close() {
        val u = ui ?: return
        ui = null
        try {
            UiAutomation::class.java.getDeclaredMethod("disconnect").apply { isAccessible = true }.invoke(u)
        } catch (_: Throwable) {
        }
        thread?.quitSafely()
        thread = null
    }

    /** l, t, r, b di ogni cosa cliccabile su [display], in pixel dello schermo. */
    fun read(display: Int): IntArray {
        val u = connect()
        // senza eventi la copia locale resterebbe vecchia
        try { UiAutomation::class.java.getMethod("clearCache").invoke(u) } catch (_: Throwable) {}
        val until = System.nanoTime() + 600_000_000L
        val out = ArrayList<Int>()
        val above = ArrayList<Rect>()
        for (w in (u.windowsOnAllDisplays.get(display) ?: return IntArray(0)).sortedByDescending { it.layer }) {
            val root = w.root ?: continue
            walk(root, above, out, until)
            if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION) above += Rect().also { w.getBoundsInScreen(it) }
        }
        return out.toIntArray()
    }

    fun address(display: Int): String? {
        val u = connect()
        try { UiAutomation::class.java.getMethod("clearCache").invoke(u) } catch (_: Throwable) {}
        val app = (u.windowsOnAllDisplays.get(display) ?: return null).filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.maxByOrNull { it.layer }
        val root = app?.root ?: return null
        for (id in BARS) root.findAccessibilityNodeInfosByViewId(id).firstOrNull()?.text?.let { return it.toString() }
        return null
    }

    private companion object {
        val BARS = listOf("com.android.chrome:id/url_bar", "com.sec.android.app.sbrowser:id/location_bar_edit_text", "com.microsoft.emmx:id/url_bar", "com.brave.browser:id/url_bar")
    }

    private fun walk(root: AccessibilityNodeInfo, above: List<Rect>, out: ArrayList<Int>, until: Long) {
        val todo = ArrayDeque<AccessibilityNodeInfo>()
        todo += root
        val r = Rect()
        var seen = 0
        while (todo.isNotEmpty() && seen++ < 1200 && out.size < 4 * 400 && System.nanoTime() < until) {
            val n = todo.removeFirst()
            if (!n.isVisibleToUser) continue
            if (n.isEnabled && (n.isClickable || n.isLongClickable || n.isCheckable)) {
                n.getBoundsInScreen(r)
                if (r.width() > 0 && r.height() > 0 && above.none { it.contains(r.centerX(), r.centerY()) }) {
                    out += r.left; out += r.top; out += r.right; out += r.bottom
                }
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { todo += it }
        }
    }
}
