package com.rayneodex.desktop

import com.rayneodex.tr
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.util.Log
import com.rayneodex.shizuku.ShizukuBridge
import java.util.concurrent.ConcurrentHashMap

/**
 * «＋ Schermo» e «－ Schermo» sul desktop: nella barra di DeX, accanto a Recenti/Home/Indietro, e in Recenti sopra al
 * «＋ Desktop» di Samsung, che aggiunge un desktop di DeX e non uno schermo negli occhiali.
 * «＋ Schermo» apre la scelta del lato; «－ Schermo» toglie lo schermo in cui si trova (dal centro, l'ultimo aggiunto).
 * Li disegna il servizio sopra a tutto; i clic li intercetta [InputSender] prima di mandarli al desktop.
 */
object ScreenButtons {
    sealed interface Action
    /** Apre la scelta del lato ([recents]: dal pulsante in Recenti, altrimenti da quello nella barra). */
    data class Pick(val recents: Boolean) : Action
    data object Cancel : Action
    /** Apre l'Holo Desk. */
    data object Menu : Action
    data class Add(val place: Place) : Action
    /** null = l'ultimo aggiunto. */
    data class Remove(val place: Place?) : Action

    class Button(val x: Int, val y: Int, val w: Int, val h: Int, val label: String, val action: Action) {
        fun contains(px: Float, py: Float) = px >= x && px < x + w && py >= y && py < y + h
    }

    private class Shown(val spec: String, val list: List<Button>)
    private class State(val visible: Boolean, val recents: Boolean)
    private class Picking(val displayId: Int, val pick: Pick, val until: Long)

    private val shown = ConcurrentHashMap<Int, Shown>()
    private val states = ConcurrentHashMap<Int, State>()
    @Volatile private var picking: Picking? = null

    /** Chi aggiunge o toglie davvero lo schermo. */
    @Volatile var onPress: ((Action) -> Unit)? = null

    /** Clic su un pulsante del desktop in cui si trova il cursore. */
    fun press(b: Button) {
        val id = DesktopSession.activeId
        val a = b.action
        picking = if (a is Pick) Picking(id, a, SystemClock.uptimeMillis() + PICK_MS) else null
        if (a is Menu) return HoloDesk.show()
        if (a is Add || a is Remove) onPress?.invoke(a)
        states[id]?.let { update(id, it.visible, it.recents) }
    }

    /** Chiamato a ogni lettura delle finestre. [visible] falso = app a tutto schermo, niente pulsanti. */
    fun update(displayId: Int, visible: Boolean, recents: Boolean) {
        states[displayId] = State(visible, recents)
        val p = picking?.takeIf { it.displayId == displayId && SystemClock.uptimeMillis() < it.until }
        val screens = DesktopSession.screens
        val here = screens.firstOrNull { it.displayId == displayId }?.place ?: Place.CENTER
        val list = if (visible) layout(screens.map { it.place }, here, recents, p?.pick).let { it + menuButton(it) } else emptyList()
        val spec = list.joinToString("\n") { "${it.x}|${it.y}|${it.w}|${it.h}|${it.label}" }
        if ((shown[displayId]?.spec ?: "") == spec) return
        DesktopWindows.worker.execute {
            val r = try {
                ShizukuBridge.service?.showButtons(
                    displayId,
                    list.flatMap { listOf(DesktopSession.px(it.x), DesktopSession.px(it.y)) }.toIntArray(),
                    list.map { draw(it) }.toTypedArray(),
                )
            } catch (t: Throwable) { "errore: $t" }
            if (r != "ok") {
                Log.w("RayNeoDesk", "pulsanti sul desktop: $r")
                return@execute
            }
            shown[displayId] = Shown(spec, list)
        }
    }

    private fun draw(b: Button): Bitmap {
        val k = DesktopSession.scale
        val image = Bitmap.createBitmap(DesktopSession.span(b.w), DesktopSession.span(b.h), Bitmap.Config.ARGB_8888)
        val c = Canvas(image).apply { scale(k, k) }
        val r = b.h / 2f
        c.drawRoundRect(1f, 1f, b.w - 1f, b.h - 1f, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8A4818.toInt() })
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = if (b.h > 50) b.h * 0.375f else b.h * 0.55f
            typeface = Typeface.DEFAULT_BOLD
        }
        val room = b.w - 14f
        p.measureText(b.label).let { if (it > room) p.textSize *= room / it }
        c.drawText(b.label, b.w / 2f, b.h / 2f - (p.ascent() + p.descent()) / 2f, p)
        return image
    }

    fun forget(displayId: Int) {
        shown.remove(displayId)
        states.remove(displayId)
    }

    fun hit(displayId: Int, x: Float, y: Float): Button? =
        if (Cinema.active) null else shown[displayId]?.list?.firstOrNull { it.contains(x, y) }

    fun boxes(displayId: Int): List<SnapTargets.Box> = if (Cinema.active) emptyList() else shown[displayId]?.list?.map {
        SnapTargets.Box(it.x.toFloat(), it.y.toFloat(), (it.x + it.w).toFloat(), (it.y + it.h).toFloat())
    } ?: emptyList()

    /** ☰ subito dopo gli altri pulsanti della barra. */
    fun menuButton(bar: List<Button>): Button {
        val last = bar.filter { it.h == BAR_H }.maxBy { it.x }
        return Button(last.x + last.w + 10, last.y, BAR_H * 3 / 2, BAR_H, "☰", Menu)
    }

    /**
     * Posizioni misurate su DeX dai bordi dello schermo ([w] x [h] logici). La barra non dipende da [dpi]; in Recenti il
     * «＋ Desktop» di Samsung cresce con [dpi] e il suo centro sta al 6,85% dell'altezza. [here] = schermo su cui si
     * disegna, [pick] = scelta aperta.
     */
    fun layout(
        places: List<Place>, here: Place, recents: Boolean, pick: Pick?,
        w: Int = DesktopSession.WIDTH, h: Int = DesktopSession.HEIGHT, dpi: Int = DesktopSession.dpi,
    ): List<Button> {
        val barY = h - BAR_UP
        val topH = 72 * dpi / 240
        val topW = 194 * dpi / 240
        val topX = w - 346 * dpi / 240
        val topY = h * 74 / 1080 - topH / 2
        // con meno pixel la lente di ricerca di DeX è più vicina
        val pickW = if (w < 1920) 96 else PICK_W
        val free = Place.EXTRA.filter { it !in places }
        val remove = Remove(here.takeIf { it != Place.CENTER })
        val out = ArrayList<Button>()
        if (pick?.recents == false) {
            for ((i, p) in free.withIndex()) {
                out += Button(BAR_X + i * (pickW + 8), barY, pickW, BAR_H, "${p.arrow} ${p.label}", Add(p))
            }
            out += Button(BAR_X + free.size * (pickW + 8), barY, BAR_H, BAR_H, "✕", Cancel)
        } else {
            var x = BAR_X
            if (free.isNotEmpty()) {
                out += Button(x, barY, BAR_W, BAR_H, tr("＋ Schermo", "＋ Screen"), Pick(false))
                x += BAR_W + 10
            }
            if (places.size > 1) out += Button(x, barY, BAR_W, BAR_H, tr("－ Schermo", "－ Screen"), remove)
        }
        if (recents) {
            if (pick?.recents == true) {
                out += Button(topX, topY, topW, topH, "✕ Annulla", Cancel)
                for ((i, p) in free.withIndex()) {
                    out += Button(topX, topY + (i + 1) * (topH + 8), topW, topH, "${p.arrow} ${p.label}", Add(p))
                }
            } else if (free.isNotEmpty()) {
                out += Button(topX, topY, topW, topH, tr("＋ Schermo", "＋ Screen"), Pick(true))
            } else {
                out += Button(topX, topY, topW, topH, tr("－ Schermo", "－ Screen"), remove)
            }
        }
        return out
    }

    private const val PICK_MS = 10_000L
    // la barra di DeX in 2K è tre quarti e in 4K la metà ([DesktopWindows.TASKBAR_H]): i pulsanti la seguono, accanto a Indietro
    private fun fit(normal: Int, in2k: Int, in4k: Int) = when {
        DesktopSession.scale >= 2f -> in4k
        DesktopWindows.TASKBAR_H < 56 -> in2k
        else -> normal
    }
    private val PICK_W get() = fit(128, 112, 88)
    private val BAR_X get() = fit(190, 148, 104)
    private val BAR_UP get() = fit(48, 38, 27)
    private val BAR_W get() = fit(150, 128, 100)
    private val BAR_H get() = fit(40, 34, 26)
}
