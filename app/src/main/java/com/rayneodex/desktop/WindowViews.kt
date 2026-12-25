package com.rayneodex.desktop

import com.rayneodex.tr
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

internal fun appLabel(context: Context, pkg: String): String {
    if (pkg.isEmpty()) return ""
    return try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Throwable) {
        pkg.substringAfterLast('.')
    }
}

/** Vista sul desktop virtuale: disegna e riceve il mouse in misure logiche, qualunque sia la risoluzione vera. */
abstract class DeskView(context: Context) : View(context) {
    protected val k = DesktopSession.scale
    protected val lw get() = DesktopSession.logical(width)
    protected val lh get() = DesktopSession.logical(height)

    final override fun onDraw(canvas: Canvas) {
        canvas.scale(k, k)
        paint(canvas)
    }

    protected open fun paint(canvas: Canvas) {}

    /** Cambia quando cambia il disegno. */
    open val look = ""
    /** Da disegnare anche quando le barre le mostra il servizio ([ScreenWindows.syncLayers]). */
    open val seen = true
    /** Pulsanti a cui si aggancia la mano, in misure logiche dentro alla vista. */
    open fun targets(): List<Rect> = emptyList()

    /** Disegno su un'immagine, senza passare dalla finestra (che Android può tenere nascosta). */
    fun shot(w: Int, h: Int): Bitmap {
        fit(w, h)
        return Bitmap.createBitmap(DesktopSession.span(w), DesktopSession.span(h), Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }
    }

    /** Una vista aggiunta mentre Android nasconde le finestre può non avere ancora misure. */
    fun fit(w: Int, h: Int) {
        val pw = DesktopSession.span(w)
        val ph = DesktopSession.span(h)
        if (width == pw && height == ph) return
        measure(MeasureSpec.makeMeasureSpec(pw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ph, MeasureSpec.EXACTLY))
        layout(0, 0, pw, ph)
    }
}

/** Barra del titolo: nome dell'app, schermo intero, riduci a icona, massimizza/ripristina, chiudi. Si trascina per spostare. */
@SuppressLint("ViewConstructor")
class TitleBarView(context: Context, private val windows: ScreenWindows, private val taskId: Int) : DeskView(context) {
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 19f }
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; strokeWidth = 2.2f; style = Paint.Style.STROKE
    }
    private val hoverPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var label = ""
    private var pkg = ""
    private var focused = false
    private var maximized = false
    private var hoverZone = ZONE_NONE
    private var pressZone = ZONE_NONE
    private var lastTitleDown = 0L
    /** Secondo clic ravvicinato sul titolo: ingrandisce se si rilascia senza spostarsi. */
    private var twice = false
    private var downX = 0f
    private var downY = 0f

    fun update(pkg: String, focused: Boolean, maximized: Boolean) {
        if (pkg != this.pkg) {
            this.pkg = pkg
            label = appLabel(context, pkg)
            invalidate()
        }
        if (focused != this.focused || maximized != this.maximized || drawnNext != windows.nextDirection()) {
            this.focused = focused
            this.maximized = maximized
            invalidate()
        }
    }

    /** Con più schermi compare il pulsante che porta la finestra su quello accanto. */
    private val multi get() = drawnNext != null
    private var drawnNext: Float? = null
    private val btnW get() = DesktopWindows.BAR_H + 8

    override val look get() = "$label|$focused|$maximized|$hoverZone|${windows.nextDirection()}"

    override fun targets() = (1..if (multi) 5 else 4).map { Rect(lw - it * btnW, 0, lw - (it - 1) * btnW, lh) }

    private fun zoneAt(x: Float): Int = when {
        x >= lw - btnW -> ZONE_CLOSE
        x >= lw - 2 * btnW -> ZONE_MAX
        x >= lw - 3 * btnW -> ZONE_MIN
        x >= lw - 4 * btnW -> ZONE_FULL
        multi && x >= lw - 5 * btnW -> ZONE_NEXT
        else -> ZONE_TITLE
    }

    override fun paint(canvas: Canvas) {
        val w = lw.toFloat()
        val h = lh.toFloat()
        bg.color = if (focused) Color.rgb(66, 48, 38) else Color.rgb(40, 32, 28)
        canvas.drawRoundRect(RectF(0f, 0f, w, h + 12f), 10f, 10f, bg)

        val closeL = w - btnW
        val maxL = w - 2 * btnW
        val minL = w - 3 * btnW
        val fullL = w - 4 * btnW
        val nextL = w - 5 * btnW
        drawnNext = windows.nextDirection()
        when (hoverZone) {
            ZONE_CLOSE -> {
                hoverPaint.color = Color.rgb(196, 43, 28)
                canvas.drawRect(closeL, 0f, w, h, hoverPaint)
            }
            ZONE_MAX, ZONE_MIN, ZONE_FULL, ZONE_NEXT -> {
                hoverPaint.color = Color.argb(60, 255, 255, 255)
                val l = when (hoverZone) { ZONE_MAX -> maxL; ZONE_MIN -> minL; ZONE_FULL -> fullL; else -> nextL }
                canvas.drawRect(l, 0f, l + btnW, h, hoverPaint)
            }
        }

        val cy = h / 2f
        val s = 7f
        // chiudi: X
        val cx = closeL + btnW / 2f
        canvas.drawLine(cx - s, cy - s, cx + s, cy + s, icon)
        canvas.drawLine(cx - s, cy + s, cx + s, cy - s, icon)
        // massimizza: quadrato, ripristina: due quadrati
        val mx = maxL + btnW / 2f
        if (maximized) {
            canvas.drawRect(mx - s + 3, cy - s, mx + s, cy + s - 3, icon)
            canvas.drawRect(mx - s, cy - s + 3, mx + s - 3, cy + s, icon)
        } else {
            canvas.drawRect(mx - s, cy - s, mx + s, cy + s, icon)
        }
        // riduci a icona: trattino
        val nx = minL + btnW / 2f
        canvas.drawLine(nx - s, cy + 1, nx + s, cy + 1, icon)

        // schermo intero: quattro angoli
        val fx = fullL + btnW / 2f
        for (sx in intArrayOf(-1, 1)) for (sy in intArrayOf(-1, 1)) {
            canvas.drawLine(fx + sx * (s + 1), cy + sy * (s + 1), fx + sx * 3f, cy + sy * (s + 1), icon)
            canvas.drawLine(fx + sx * (s + 1), cy + sy * (s + 1), fx + sx * (s + 1), cy + sy * 3f, icon)
        }

        // allo schermo accanto: freccia
        drawnNext?.let { angle ->
            val ax = nextL + btnW / 2f
            canvas.save()
            canvas.rotate(angle, ax, cy)
            canvas.drawLine(ax - s - 1, cy, ax + s + 1, cy, icon)
            canvas.drawLine(ax + s - 4, cy - 5, ax + s + 1, cy, icon)
            canvas.drawLine(ax + s - 4, cy + 5, ax + s + 1, cy, icon)
            canvas.restore()
        }

        val maxText = (if (multi) nextL else fullL) - 28f
        var t = label
        while (t.isNotEmpty() && text.measureText(t) > maxText) t = t.dropLast(1)
        canvas.drawText(t, 16f, cy + 7f, text)
    }

    override fun onHoverEvent(e: MotionEvent): Boolean {
        val z = if (e.actionMasked == MotionEvent.ACTION_HOVER_EXIT) ZONE_NONE else zoneAt(e.x / k)
        if (z != hoverZone) {
            hoverZone = z
            invalidate()
        }
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressZone = zoneAt(e.x / k)
                if (pressZone == ZONE_TITLE) {
                    // il secondo clic ingrandisce solo al rilascio e da fermo: col touchpad «doppio tocco e tieni» è un trascinamento
                    twice = e.eventTime - lastTitleDown < 500
                    lastTitleDown = if (twice) 0L else e.eventTime
                    downX = e.rawX; downY = e.rawY
                    windows.dragBegin(taskId, 0, e.rawX / k, e.rawY / k, e.x / k, e.y / k, lw)
                } else {
                    windows.focus(taskId)
                }
            }
            MotionEvent.ACTION_MOVE -> if (pressZone == ZONE_TITLE) {
                if (kotlin.math.hypot(e.rawX - downX, e.rawY - downY) > 12 * k) twice = false
                windows.dragMove(e.rawX / k, e.rawY / k)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val up = e.actionMasked == MotionEvent.ACTION_UP
                when (pressZone) {
                    ZONE_TITLE -> {
                        windows.dragEnd(up && !twice, e.rawX / k, e.rawY / k)
                        if (up && twice) windows.toggleMaximize(taskId)
                    }
                    ZONE_CLOSE -> if (up && zoneAt(e.x / k) == ZONE_CLOSE) windows.close(taskId)
                    ZONE_MAX -> if (up && zoneAt(e.x / k) == ZONE_MAX) windows.toggleMaximize(taskId)
                    ZONE_MIN -> if (up && zoneAt(e.x / k) == ZONE_MIN) windows.minimize(taskId)
                    ZONE_FULL -> if (up && zoneAt(e.x / k) == ZONE_FULL) windows.makeFullscreen(taskId)
                    ZONE_NEXT -> if (up && zoneAt(e.x / k) == ZONE_NEXT) windows.toNextScreen(taskId)
                }
                pressZone = ZONE_NONE
            }
        }
        return true
    }

    companion object {
        private const val ZONE_NONE = 0
        private const val ZONE_TITLE = 1
        private const val ZONE_MIN = 2
        private const val ZONE_MAX = 3
        private const val ZONE_CLOSE = 4
        private const val ZONE_NEXT = 5
        private const val ZONE_FULL = 6
    }
}

/** Bordo o angolo per ridimensionare. Invisibile, si illumina al passaggio del mouse; l'angolo in basso a destra ha le righine. */
@SuppressLint("ViewConstructor")
class ResizeEdgeView(context: Context, private val windows: ScreenWindows, private val taskId: Int, private val mask: Int) : DeskView(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2.5f }
    private val glow = Paint().apply { color = Color.argb(110, 255, 184, 100) }
    private var hover = false

    override val look get() = "$hover"
    override val seen get() = hover || mask == (DesktopWindows.EDGE_R or DesktopWindows.EDGE_B)

    override fun paint(canvas: Canvas) {
        val w = lw.toFloat()
        val h = lh.toFloat()
        if (hover) canvas.drawRect(0f, 0f, w, h, glow)
        if (mask == DesktopWindows.EDGE_R or DesktopWindows.EDGE_B) {
            // righine nell'angolo della finestra (che finisce 10 px prima del bordo della vista)
            paint.color = if (hover) Color.rgb(255, 184, 100) else Color.argb(170, 200, 200, 200)
            val ex = w - 10f
            val ey = h - 10f
            for (i in 1..3) {
                val o = i * 6f
                canvas.drawLine(ex - o, ey - 2f, ex - 2f, ey - o, paint)
            }
        }
    }

    override fun onHoverEvent(e: MotionEvent): Boolean {
        val h = e.actionMasked != MotionEvent.ACTION_HOVER_EXIT
        if (h != hover) {
            hover = h
            invalidate()
        }
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> windows.dragBegin(taskId, mask, e.rawX / k, e.rawY / k, e.x / k, e.y / k, lw)
            MotionEvent.ACTION_MOVE -> windows.dragMove(e.rawX / k, e.rawY / k)
            MotionEvent.ACTION_UP -> windows.dragEnd(true, e.rawX / k, e.rawY / k)
            MotionEvent.ACTION_CANCEL -> windows.dragEnd(false)
        }
        return true
    }
}

/** Contorno mostrato durante spostamento, ridimensionamento e aggancio. */
class OutlineView(context: Context) : DeskView(context) {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 4f; color = Color.rgb(255, 184, 100)
    }
    private val fill = Paint().apply { color = Color.argb(40, 255, 184, 100) }

    override fun paint(canvas: Canvas) {
        canvas.drawRect(0f, 0f, lw.toFloat(), lh.toFloat(), fill)
        canvas.drawRect(2f, 2f, lw - 2f, lh - 2f, stroke)
    }
}

/** Striscia sottile in alto: per le app a schermo intero, al passaggio del mouse mostra i comandi. */
@SuppressLint("ViewConstructor")
class TopStripView(context: Context, private val windows: ScreenWindows) : DeskView(context) {
    override val seen = false

    override fun onHoverEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_HOVER_EXIT) windows.showPill()
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) windows.showPill()
        return true
    }
}

/** Comandi per un'app a schermo intero: "In finestra" e chiudi. */
@SuppressLint("ViewConstructor")
class FullscreenPillView(context: Context, private val windows: ScreenWindows) : DeskView(context) {
    var taskId = -1
    private var label = ""
    private var hoverZone = 0
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(44, 34, 29) }
    private val hl = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 18f }

    fun update(pkg: String) {
        label = appLabel(context, pkg)
        invalidate()
    }

    private fun zoneAt(x: Float) = if (x > lw * 0.62f) 2 else 1

    override val look get() = "$label|$hoverZone"
    override fun targets() = (lw * 0.62f).toInt().let { listOf(Rect(0, 0, it, lh), Rect(it, 0, lw, lh)) }

    override fun paint(canvas: Canvas) {
        val w = lw.toFloat()
        val h = lh.toFloat()
        canvas.drawRoundRect(RectF(0f, 0f, w, h), h / 2f, h / 2f, bg)
        if (hoverZone == 1) {
            hl.color = Color.argb(60, 255, 255, 255)
            canvas.drawRoundRect(RectF(0f, 0f, w * 0.62f, h), h / 2f, h / 2f, hl)
        } else if (hoverZone == 2) {
            hl.color = Color.rgb(196, 43, 28)
            canvas.drawRoundRect(RectF(w * 0.62f, 0f, w, h), h / 2f, h / 2f, hl)
        }
        canvas.drawText(tr("⧉ In finestra", "⧉ Window"), 22f, h / 2f + 6f, text)
        canvas.drawText(tr("✕ Chiudi", "✕ Close"), w * 0.62f + 20f, h / 2f + 6f, text)
    }

    override fun onHoverEvent(e: MotionEvent): Boolean {
        windows.keepPill()
        val z = if (e.actionMasked == MotionEvent.ACTION_HOVER_EXIT) 0 else zoneAt(e.x / k)
        if (z != hoverZone) {
            hoverZone = z
            invalidate()
        }
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP && taskId >= 0) {
            if (zoneAt(e.x / k) == 1) windows.makeWindowed(taskId)
            else windows.close(taskId)
            windows.hidePill()
        }
        return true
    }
}
