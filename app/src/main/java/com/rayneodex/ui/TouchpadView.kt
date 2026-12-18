package com.rayneodex.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.rayneodex.Prefs
import com.rayneodex.desktop.Cursor
import com.rayneodex.desktop.InputSender
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * Touchpad provvisorio (fase 1): un dito muove il cursore, tocco = clic,
 * due dita = rotella, tocco con due dita = clic destro, tieni premuto e muovi = trascina.
 * Il mouse col giroscopio e lo schermo nero arrivano nella fase 3.
 */
class TouchpadView(context: Context) : View(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(120, 255, 255, 255)
        textSize = 40f
        textAlign = Paint.Align.CENTER
    }

    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    private var moved = false
    private var maxPointers = 0
    private var scrollAccum = 0f
    private var lastTwoY = 0f

    private val longPress = Runnable {
        if (!moved && maxPointers == 1) {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            InputSender.dragStart()
        }
    }

    init {
        setBackgroundColor(Color.rgb(18, 18, 22))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawText("touchpad", width / 2f, height / 2f - 30f, paint)
        canvas.drawText("tocco = clic · 2 dita = rotella / clic destro", width / 2f, height / 2f + 30f, paint)
        canvas.drawText("tieni premuto e muovi = trascina", width / 2f, height / 2f + 80f, paint)
    }

    private fun avgY(e: MotionEvent): Float {
        var s = 0f
        for (i in 0 until e.pointerCount) s += e.getY(i)
        return s / e.pointerCount
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x; lastY = e.y; downX = e.x; downY = e.y
                downAt = e.eventTime
                moved = false
                maxPointers = 1
                scrollAccum = 0f
                postDelayed(longPress, 450)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                maxPointers = max(maxPointers, e.pointerCount)
                removeCallbacks(longPress)
                lastTwoY = avgY(e)
            }
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount >= 2) {
                    val y = avgY(e)
                    val dy = y - lastTwoY
                    lastTwoY = y
                    if (abs(dy) > 0.5f) moved = true
                    scrollAccum += dy
                    while (abs(scrollAccum) >= SCROLL_STEP) {
                        val dir = if (scrollAccum > 0) 1f else -1f
                        InputSender.scroll(dir) // dita verso il basso = contenuto verso l'alto
                        scrollAccum -= dir * SCROLL_STEP
                    }
                } else if (maxPointers == 1) {
                    val dx = e.x - lastX
                    val dy = e.y - lastY
                    lastX = e.x; lastY = e.y
                    if (!moved && hypot(e.x - downX, e.y - downY) > slop) {
                        moved = true
                        if (!InputSender.dragging) removeCallbacks(longPress)
                    }
                    if (moved) {
                        Cursor.moveBy(dx * Prefs.touchSensitivity, dy * Prefs.touchSensitivity)
                        InputSender.hover()
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // evita salti quando si alza un dito
                val idx = if (e.actionIndex == 0) 1 else 0
                lastX = e.getX(idx); lastY = e.getY(idx)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                if (InputSender.dragging) {
                    InputSender.dragEnd()
                } else if (e.actionMasked == MotionEvent.ACTION_UP && !moved && e.eventTime - downAt < 300) {
                    if (maxPointers >= 2) InputSender.click(MotionEvent.BUTTON_SECONDARY)
                    else InputSender.click(MotionEvent.BUTTON_PRIMARY)
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                }
            }
        }
        return true
    }

    companion object {
        private const val SCROLL_STEP = 40f
    }
}
