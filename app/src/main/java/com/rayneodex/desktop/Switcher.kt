package com.rayneodex.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent

/** Alt + Tab: le finestre di tutti gli schermi, dalla più recente. Si sceglie tenendo Alt, si apre rilasciandolo. */
internal object Switcher {
    private val main = Handler(Looper.getMainLooper())
    private var on: ScreenWindows? = null
    private var items: List<Pair<ScreenWindows, DesktopWindows.Win>> = emptyList()
    private var at = 0

    fun step(s: ScreenWindows, by: Int) = main.post {
        if (on == null) {
            // prima quelle dello schermo in uso; dentro ogni schermo l'elenco è già dalla più alta alla più bassa
            val all = listOf(s) + DesktopSession.screens.mapNotNull { DesktopWindows.on(it.displayId) }.filter { it !== s }
            items = all.flatMap { w -> DesktopWindows.tasks(w.displayId).map { w to it } }.take(MAX)
            if (items.isEmpty()) return@post
            on = s
            // quella davanti è già aperta: si parte dalla seconda. Se è ridotta a icona, dalla prima
            at = if (items[0].second.visible) 0 else -1
        }
        at = switchPick(at, by, items.size)
        on?.showSwitcher(items.map { it.second }, at)
    }

    fun choose(i: Int) {
        if (i !in items.indices) return
        at = i
        finish(true)
    }

    fun finish(open: Boolean) = main.post {
        val s = on ?: return@post
        on = null
        s.showSwitcher(null, 0)
        val (w, win) = items.getOrNull(at) ?: return@post
        items = emptyList()
        if (!open) return@post
        w.focus(win.taskId)
        if (w !== s) DesktopSession.screens.firstOrNull { it.displayId == w.displayId }?.let { DesktopWindows.go(it) }
        DesktopWindows.refreshSoon()
    }

    const val MAX = 12
}

/** La prossima di [n] finestre, girando ai due capi; [at] = -1 se nessuna è ancora scelta. */
internal fun switchPick(at: Int, by: Int, n: Int) = if (n == 0) -1 else if (at < 0 && by < 0) n - 1 else Math.floorMod(at + by, n)

/** Icone delle finestre aperte in un riquadro, con il nome di quella scelta. */
@SuppressLint("ViewConstructor")
class SwitcherView(context: Context) : DeskView(context) {
    private class Item(val pkg: String, val label: String, val icon: Drawable?)

    private var items: List<Item> = emptyList()
    private var selected = 0
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(40, 32, 28) }
    private val hl = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 184, 100); style = Paint.Style.STROKE; strokeWidth = 4f }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 24f; textAlign = Paint.Align.CENTER }

    fun set(pkgs: List<String>, at: Int) {
        if (pkgs != items.map { it.pkg }) items = pkgs.map { p ->
            Item(p, appLabel(context, p), try { context.packageManager.getApplicationIcon(p) } catch (_: Throwable) { null })
        }
        selected = at
        invalidate()
    }

    override val look get() = items.joinToString { it.pkg } + "|$selected"

    override fun paint(canvas: Canvas) {
        canvas.drawRoundRect(0f, 0f, lw.toFloat(), lh.toFloat(), 22f, 22f, bg)
        for ((i, it) in items.withIndex()) {
            val x = PAD + (i % ROW) * CELL
            val y = PAD + (i / ROW) * CELL
            it.icon?.let { d ->
                d.setBounds(x + INSET, y + INSET, x + CELL - INSET, y + CELL - INSET)
                d.draw(canvas)
            }
            if (i == selected) canvas.drawRoundRect(x + 5f, y + 5f, x + CELL - 5f, y + CELL - 5f, 18f, 18f, hl)
        }
        items.getOrNull(selected)?.let { canvas.drawText(it.label.take(40), lw / 2f, lh - PAD - 8f, text) }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP) return true
        val col = (e.x / k).toInt().minus(PAD).floorDiv(CELL)
        val row = (e.y / k).toInt().minus(PAD).floorDiv(CELL)
        if (col in 0 until ROW && row >= 0) Switcher.choose(row * ROW + col)
        return true
    }

    companion object {
        private const val CELL = 120
        private const val INSET = 22
        private const val PAD = 20
        private const val ROW = 6

        /** Larghezza e altezza per [n] finestre. */
        fun size(n: Int): Pair<Int, Int> = maxOf(PAD * 2 + minOf(n, ROW) * CELL, 420) to PAD * 2 + (n + ROW - 1) / ROW * CELL + 40
    }
}
