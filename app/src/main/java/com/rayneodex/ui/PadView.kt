package com.rayneodex.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.rayneodex.Prefs
import com.rayneodex.desktop.AirMouse
import com.rayneodex.desktop.Cursor
import com.rayneodex.desktop.InputSender
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * Superficie del mouse, a tutto schermo e nera.
 * - Mouse aereo: muovi il telefono, il cursore segue (o solo col pollice appoggiato, se scelto nelle impostazioni).
 * - Touchpad: un dito muove il cursore.
 * In entrambi: tocco = clic, doppio tocco e tieni = trascina, due dita = rotella, tocco con due dita = clic destro,
 * tieni 2 dita ferme = ricentra 3DoF + cursore, tocco con tre dita = esci. Nel touchpad anche "tieni premuto e muovi" trascina.
 */
class PadView(
    context: Context,
    private val onExit: () -> Unit,
    private val onRecenter: () -> Unit,
) : View(context) {
    var airMode = true
        set(value) {
            field = value
            shownAt = SystemClock.uptimeMillis()
            invalidate()
        }
    /** Schermo nero (occhiali collegati): le istruzioni svaniscono dopo qualche secondo. */
    var blackScreen = false
        set(value) {
            field = value
            shownAt = SystemClock.uptimeMillis()
            invalidate()
        }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 40f
        textAlign = Paint.Align.CENTER
    }
    private val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 54f
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private var shownAt = SystemClock.uptimeMillis()

    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    private var moved = false
    private var maxPointers = 0
    private var scrollAccum = 0f
    private var lastTwoY = 0f
    private var twoDownY = 0f
    private var downCx = 0f
    private var downCy = 0f
    private var lastTapUp = 0L
    private var lastTapX = 0f
    private var lastTapY = 0f
    private var dragByTap = false
    /** Mouse aereo: secondo dito premuto col pollice già appoggiato = tasto sinistro giù. */
    private var secondPress = false
    /** True se in questo gesto è già scattato il ricentraggio con 2 dita tenute. */
    private var recentered = false

    private val backTapFeedback: () -> Unit = {
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    /** Mouse aereo: la frizione si innesta dopo un attimo, così un tocco veloce non sposta il cursore. */
    private val engage = Runnable {
        if (airMode && maxPointers == 1) {
            AirMouse.touching = true
            if (!Prefs.airAlways) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    private val longPress = Runnable {
        if (!airMode && !moved && maxPointers == 1 && !InputSender.dragging) {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            InputSender.dragStart()
        }
    }

    /** 2 dita ferme sullo schermo nero: ricentra 3DoF + cursore senza uscire dal pad. */
    private val twoFingerRecenter = Runnable {
        if (!moved && maxPointers == 2 && !secondPress && !InputSender.dragging) {
            recentered = true
            onRecenter()
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            postDelayed({ performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }, 80L)
        }
    }

    init {
        setBackgroundColor(Color.BLACK)
        isHapticFeedbackEnabled = true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        AirMouse.onBackTap = backTapFeedback
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(engage)
        removeCallbacks(longPress)
        removeCallbacks(twoFingerRecenter)
        if (AirMouse.onBackTap === backTapFeedback) AirMouse.onBackTap = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val age = SystemClock.uptimeMillis() - shownAt
        val alpha = if (!blackScreen) 1f else (1f - (age - 5000f) / 1500f).coerceIn(0f, 1f)
        if (alpha <= 0f) return
        val a = (alpha * 255).toInt()
        title.color = Color.argb(a, 200, 200, 200)
        text.color = Color.argb((alpha * 150).toInt(), 200, 200, 200)
        val lines = if (airMode) (if (Prefs.airAlways) listOf(
            "Muovi il telefono: il cursore segue.",
        ) else listOf(
            "Tieni il pollice sullo schermo",
            "e muovi il telefono: il cursore segue.",
            "Alza il pollice per fermarlo.",
        )) + listOf(
            "",
            "tocco = clic · doppio tocco e tieni = trascina",
            "2 dita = rotella · tocco 2 dita = clic destro",
            "tieni 2 dita = ricentra 3DoF e cursore",
            "Volume − = clic (tienilo = trascina)",
            "Volume + = clic destro",
        ) + (if (Prefs.secondFingerClick) listOf("pollice giù + secondo dito = clic (tienilo = trascina)") else emptyList()) +
            (if (Prefs.backTapLevel > 0) listOf("colpetto sul retro del telefono = clic") else emptyList()) +
            listOf("", "3 dita o Indietro = esci")
        else listOf(
            "Un dito muove il cursore.",
            "",
            "tocco = clic · tieni premuto e muovi = trascina",
            "2 dita = rotella · tocco 2 dita = clic destro",
            "tieni 2 dita = ricentra 3DoF e cursore",
            "",
            "3 dita o Indietro = esci",
        )
        val lh = 58f
        var y = height / 2f - (lines.size * lh) / 2f
        canvas.drawText(if (airMode) "Mouse aereo" else "Touchpad", width / 2f, y - 36f, title)
        y += 36f
        for (l in lines) {
            canvas.drawText(l, width / 2f, y, text)
            y += lh
        }
        if (blackScreen) postInvalidateDelayed(100)
    }

    private fun avgY(e: MotionEvent): Float {
        var s = 0f
        for (i in 0 until e.pointerCount) s += e.getY(i)
        return s / e.pointerCount
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_MOVE) AirMouse.noteInput()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x; lastY = e.y; downX = e.x; downY = e.y
                downAt = e.eventTime
                downCx = Cursor.x; downCy = Cursor.y
                moved = false
                maxPointers = 1
                scrollAccum = 0f
                dragByTap = false
                secondPress = false
                recentered = false
                removeCallbacks(twoFingerRecenter)
                // doppio tocco e tieni = trascina
                if (e.eventTime - lastTapUp < 300 && hypot(e.x - lastTapX, e.y - lastTapY) < slop * 4) {
                    dragByTap = true
                    InputSender.dragStart()
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                }
                if (airMode) postDelayed(engage, if (dragByTap) 0L else 90L)
                else postDelayed(longPress, 450)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // pollice appoggiato da un po' + secondo dito = tasto sinistro (clic, o trascina se lo tieni)
                if (airMode && Prefs.secondFingerClick && e.pointerCount == 2 && maxPointers == 1 &&
                    e.eventTime - downAt > 200 && !InputSender.dragging
                ) {
                    secondPress = true
                    removeCallbacks(engage)
                    removeCallbacks(twoFingerRecenter)
                    AirMouse.freeze(120)
                    AirMouse.touching = true
                    InputSender.dragStart()
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    return true
                }
                if (secondPress) return true
                maxPointers = max(maxPointers, e.pointerCount)
                removeCallbacks(longPress)
                removeCallbacks(engage)
                AirMouse.touching = false // con due dita si scorre, il cursore sta fermo
                AirMouse.twoFingers = true
                lastTwoY = avgY(e)
                twoDownY = lastTwoY
                if (maxPointers == 2 && !moved) {
                    removeCallbacks(twoFingerRecenter)
                    postDelayed(twoFingerRecenter, 550L)
                } else {
                    removeCallbacks(twoFingerRecenter)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (secondPress || recentered) return true
                if (e.pointerCount >= 2) {
                    val y = avgY(e)
                    val dy = y - lastTwoY
                    lastTwoY = y
                    if (abs(y - twoDownY) > slop) {
                        moved = true
                        removeCallbacks(twoFingerRecenter)
                    }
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
                    val limit = if (airMode) slop * 3 else slop
                    if (!moved && hypot(e.x - downX, e.y - downY) > limit) {
                        moved = true
                        if (!InputSender.dragging) removeCallbacks(longPress)
                    }
                    if (!airMode && moved) {
                        Cursor.moveBy(dx * Prefs.touchSensitivity, dy * Prefs.touchSensitivity)
                        InputSender.hover()
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                removeCallbacks(twoFingerRecenter)
                if (secondPress) {
                    // rilascio del tasto; il dito rimasto continua a fare da frizione
                    secondPress = false
                    AirMouse.freeze(100)
                    InputSender.dragEnd()
                    AirMouse.touching = true
                }
                // evita salti quando si alza un dito (con guardia sul numero di puntatori)
                if (e.pointerCount > 1) {
                    val idx = if (e.actionIndex == 0) 1 else 0
                    lastX = e.getX(idx); lastY = e.getY(idx)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                removeCallbacks(engage)
                removeCallbacks(twoFingerRecenter)
                AirMouse.touching = false
                AirMouse.twoFingers = false
                secondPress = false
                val up = e.actionMasked == MotionEvent.ACTION_UP
                val tap = up && !moved && !recentered && e.eventTime - downAt < 250
                recentered = false
                if (InputSender.dragging) {
                    InputSender.dragEnd()
                } else if (tap) {
                    when {
                        maxPointers >= 3 -> onExit()
                        maxPointers == 2 -> InputSender.click(MotionEvent.BUTTON_SECONDARY)
                        else -> {
                            if (airMode) {
                                // un tocco può far tremare il telefono: clic dove era il cursore
                                Cursor.x = downCx; Cursor.y = downCy
                                InputSender.hover()
                            }
                            InputSender.click(MotionEvent.BUTTON_PRIMARY)
                            lastTapUp = e.eventTime
                            lastTapX = e.x; lastTapY = e.y
                        }
                    }
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                }
                if (!tap || maxPointers != 1) lastTapUp = 0L
            }
        }
        return true
    }

    companion object {
        private const val SCROLL_STEP = 40f
    }
}
