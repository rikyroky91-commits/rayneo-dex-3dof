package com.rayneodex.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

private fun appLabel(context: Context, pkg: String): String {
    if (pkg.isEmpty()) return ""
    return try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Throwable) {
        pkg.substringAfterLast('.')
    }
}

/** Barra del titolo: nome dell'app, massimizza/ripristina, chiudi. Si trascina per spostare la finestra. */
@SuppressLint("ViewConstructor")
class TitleBarView(context: Context, private val taskId: Int) : View(context) {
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
    private var downRawX = 0f
    private var downRawY = 0f
    private var startBounds: Rect? = null
    private var target: Rect? = null
    private var moved = false
    private var lastTitleDown = 0L

    fun update(pkg: String, focused: Boolean, maximized: Boolean) {
        if (pkg != this.pkg) {
            this.pkg = pkg
            label = appLabel(context, pkg)
        }
        if (focused != this.focused || maximized != this.maximized) {
            this.focused = focused
            this.maximized = maximized
        }
        invalidate()
    }

    private val btnW get() = DesktopWindows.BAR_H + 8

    private fun zoneAt(x: Float): Int = when {
        x >= width - btnW -> ZONE_CLOSE
        x >= width - 2 * btnW -> ZONE_MAX
        else -> ZONE_TITLE
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        bg.color = if (focused) Color.rgb(52, 56, 66) else Color.rgb(36, 38, 44)
        canvas.drawRoundRect(RectF(0f, 0f, w, h + 12f), 10f, 10f, bg)

        val closeL = w - btnW
        val maxL = w - 2 * btnW
        if (hoverZone == ZONE_CLOSE) {
            hoverPaint.color = Color.rgb(196, 43, 28)
            canvas.drawRect(closeL, 0f, w, h, hoverPaint)
        } else if (hoverZone == ZONE_MAX) {
            hoverPaint.color = Color.argb(60, 255, 255, 255)
            canvas.drawRect(maxL, 0f, closeL, h, hoverPaint)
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

        val maxText = maxL - 28f
        var t = label
        while (t.isNotEmpty() && text.measureText(t) > maxText) t = t.dropLast(1)
        canvas.drawText(t, 16f, cy + 7f, text)
    }

    override fun onHoverEvent(e: MotionEvent): Boolean {
        val z = if (e.actionMasked == MotionEvent.ACTION_HOVER_EXIT) ZONE_NONE else zoneAt(e.x)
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
                pressZone = zoneAt(e.x)
                downRawX = e.rawX
                downRawY = e.rawY
                moved = false
                target = null
                DesktopWindows.focus(taskId)
                if (pressZone == ZONE_TITLE) {
                    if (e.eventTime - lastTitleDown < 350) {
                        lastTitleDown = 0L
                        pressZone = ZONE_NONE
                        DesktopWindows.toggleMaximize(taskId)
                        return true
                    }
                    lastTitleDown = e.eventTime
                    startBounds = DesktopWindows.boundsOf(taskId)
                    if (startBounds != null) DesktopWindows.beginDrag()
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val sb = startBounds
                if (pressZone == ZONE_TITLE && sb != null) {
                    val dx = (e.rawX - downRawX).toInt()
                    val dy = (e.rawY - downRawY).toInt()
                    if (!moved && (kotlin.math.abs(dx) > 4 || kotlin.math.abs(dy) > 4)) moved = true
                    if (moved) {
                        val r = DesktopWindows.clampBounds(Rect(sb).apply { offset(dx, dy) })
                        target = r
                        DesktopWindows.showOutline(r)
                        DesktopWindows.moveBar(taskId, r)
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val up = e.actionMasked == MotionEvent.ACTION_UP
                when (pressZone) {
                    ZONE_TITLE -> if (startBounds != null) DesktopWindows.endDrag(taskId, if (up && moved) target else null)
                    ZONE_CLOSE -> if (up && zoneAt(e.x) == ZONE_CLOSE) DesktopWindows.close(taskId)
                    ZONE_MAX -> if (up && zoneAt(e.x) == ZONE_MAX) DesktopWindows.toggleMaximize(taskId)
                }
                pressZone = ZONE_NONE
                startBounds = null
            }
        }
        return true
    }

    companion object {
        private const val ZONE_NONE = 0
        private const val ZONE_TITLE = 1
        private const val ZONE_MAX = 2
        private const val ZONE_CLOSE = 3
    }
}

/** Maniglia in basso a destra per ridimensionare. */
@SuppressLint("ViewConstructor")
class ResizeGripView(context: Context, private val taskId: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2.5f }
    private var hover = false
    private var downRawX = 0f
    private var downRawY = 0f
    private var startBounds: Rect? = null
    private var target: Rect? = null

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        paint.color = if (hover) Color.rgb(120, 180, 255) else Color.argb(170, 200, 200, 200)
        for (i in 1..3) {
            val o = i * 7f
            canvas.drawLine(w - o, h - 3f, w - 3f, h - o, paint)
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
            MotionEvent.ACTION_DOWN -> {
                downRawX = e.rawX
                downRawY = e.rawY
                target = null
                startBounds = DesktopWindows.boundsOf(taskId)
                if (startBounds != null) {
                    DesktopWindows.focus(taskId)
                    DesktopWindows.beginDrag()
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val sb = startBounds ?: return true
                val r = Rect(sb)
                r.right = sb.right + (e.rawX - downRawX).toInt()
                r.bottom = sb.bottom + (e.rawY - downRawY).toInt()
                val c = DesktopWindows.clampBounds(r)
                target = c
                DesktopWindows.showOutline(c)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (startBounds != null) {
                    DesktopWindows.endDrag(taskId, if (e.actionMasked == MotionEvent.ACTION_UP) target else null)
                }
                startBounds = null
            }
        }
        return true
    }
}

/** Contorno mostrato durante spostamento e ridimensionamento. */
class OutlineView(context: Context) : View(context) {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 4f; color = Color.rgb(120, 180, 255)
    }
    private val fill = Paint().apply { color = Color.argb(40, 120, 180, 255) }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
        canvas.drawRect(2f, 2f, width - 2f, height - 2f, stroke)
    }
}

/** Striscia sottile in alto: per le app a schermo intero, al passaggio del mouse mostra i comandi. */
class TopStripView(context: Context) : View(context) {
    override fun onHoverEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_HOVER_EXIT) DesktopWindows.showPill()
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) DesktopWindows.showPill()
        return true
    }
}

/** Comandi per un'app a schermo intero: "In finestra" e chiudi. */
class FullscreenPillView(context: Context) : View(context) {
    var taskId = -1
    private var label = ""
    private var hoverZone = 0
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(44, 47, 56) }
    private val hl = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 18f }

    fun update(pkg: String) {
        label = appLabel(context, pkg)
        invalidate()
    }

    private fun zoneAt(x: Float) = if (x > width * 0.62f) 2 else 1

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRoundRect(RectF(0f, 0f, w, h), h / 2f, h / 2f, bg)
        if (hoverZone == 1) {
            hl.color = Color.argb(60, 255, 255, 255)
            canvas.drawRoundRect(RectF(0f, 0f, w * 0.62f, h), h / 2f, h / 2f, hl)
        } else if (hoverZone == 2) {
            hl.color = Color.rgb(196, 43, 28)
            canvas.drawRoundRect(RectF(w * 0.62f, 0f, w, h), h / 2f, h / 2f, hl)
        }
        canvas.drawText("⧉ In finestra", 22f, h / 2f + 6f, text)
        canvas.drawText("✕ Chiudi", w * 0.62f + 20f, h / 2f + 6f, text)
    }

    override fun onHoverEvent(e: MotionEvent): Boolean {
        DesktopWindows.keepPill()
        val z = if (e.actionMasked == MotionEvent.ACTION_HOVER_EXIT) 0 else zoneAt(e.x)
        if (z != hoverZone) {
            hoverZone = z
            invalidate()
        }
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP && taskId >= 0) {
            if (zoneAt(e.x) == 1) DesktopWindows.makeWindowed(taskId)
            else DesktopWindows.close(taskId)
            DesktopWindows.hidePill()
        }
        return true
    }
}
