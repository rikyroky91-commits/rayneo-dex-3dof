package com.rayneodex.desktop

import android.util.Log
import com.rayneodex.shizuku.ShizukuBridge
import java.util.concurrent.ConcurrentHashMap

/**
 * «＋ Schermo» e «－ Schermo» sul desktop: nella barra di DeX, accanto a Recenti/Home/Indietro, e in Recenti sopra al
 * «＋ Desktop» di Samsung, che aggiunge un desktop di DeX e non uno schermo negli occhiali.
 * Li disegna il servizio sopra a tutto; i clic li intercetta [InputSender] prima di mandarli al desktop.
 */
object ScreenButtons {
    class Button(val x: Int, val y: Int, val w: Int, val h: Int, val label: String, val delta: Int) {
        fun contains(px: Float, py: Float) = px >= x && px < x + w && py >= y && py < y + h
    }

    private class Shown(val spec: String, val list: List<Button>)

    private val shown = ConcurrentHashMap<Int, Shown>()

    /** Chi aggiunge o toglie davvero lo schermo (delta +1 / -1). */
    @Volatile var onPress: ((Int) -> Unit)? = null

    /** Chiamato a ogni lettura delle finestre. [visible] falso = app a tutto schermo, niente pulsanti. */
    fun update(displayId: Int, visible: Boolean, recents: Boolean) {
        val list = if (visible) layout(DesktopSession.screens.size, recents) else emptyList()
        val spec = list.joinToString("\n") { "${it.x}|${it.y}|${it.w}|${it.h}|${it.label}" }
        if ((shown[displayId]?.spec ?: "") == spec) return
        DesktopWindows.worker.execute {
            val r = try { ShizukuBridge.service?.showButtons(displayId, spec) } catch (t: Throwable) { "errore: $t" }
            if (r != "ok") {
                Log.w("RayNeoDesk", "pulsanti sul desktop: $r")
                return@execute
            }
            shown[displayId] = Shown(spec, list)
        }
    }

    fun forget(displayId: Int) {
        shown.remove(displayId)
    }

    fun hit(displayId: Int, x: Float, y: Float): Button? =
        if (Cinema.active) null else shown[displayId]?.list?.firstOrNull { it.contains(x, y) }

    /** Posizioni misurate su DeX a 1920x1080, 240 dpi. */
    fun layout(screens: Int, recents: Boolean): List<Button> {
        val add = screens < DesktopSession.MAX_SCREENS
        val out = ArrayList<Button>()
        var x = BAR_X
        if (add) {
            out += Button(x, BAR_Y, BAR_W, BAR_H, "＋ Schermo", 1)
            x += BAR_W + 10
        }
        if (screens > 1) out += Button(x, BAR_Y, BAR_W, BAR_H, "－ Schermo", -1)
        if (recents) out += Button(1576, 38, 184, 72, if (add) "＋ Schermo" else "－ Schermo", if (add) 1 else -1)
        return out
    }

    private const val BAR_X = 190
    private const val BAR_Y = 1032
    private const val BAR_W = 150
    private const val BAR_H = 40
}
