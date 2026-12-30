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
import com.rayneodex.desktop.Cinema
import com.rayneodex.desktop.Cursor
import com.rayneodex.desktop.DesktopSession
import com.rayneodex.desktop.HoloDesk
import com.rayneodex.desktop.InputSender
import com.rayneodex.desktop.TapDrag
import com.rayneodex.hands.CameraSpot
import com.rayneodex.render.CinemaSpatial
import com.rayneodex.tr
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max

/**
 * Superficie del mouse, a tutto schermo e nera.
 * - Mouse aereo: muovi il telefono, il cursore segue (o solo col pollice appoggiato, se scelto nelle impostazioni).
 * - Touchpad: un dito muove il cursore.
 * In entrambi: tocco = clic, doppio tocco e tieni = trascina, due dita = scorri, pizzico = zoom, tocco con due dita = clic destro,
 * tre dita su/giù = avvicina/allontana tutti gli schermi,
 * tieni 2 dita ferme = ricentra 3DoF + cursore, tocco con tre dita = esci. Nel touchpad anche "tieni premuto e muovi" trascina.
 */
class PadView(
    context: Context,
    private val onExit: () -> Unit,
    private val onRecenter: () -> Unit,
    private val onMenu: () -> Unit,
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

    /** Comandano le mani: qui restano solo le istruzioni e il touchpad di riserva. */
    var hands = false
        set(value) {
            field = value
            shownAt = SystemClock.uptimeMillis()
            invalidate()
        }

    /** Telefono addosso: la stoffa tocca lo schermo, quindi contano solo il tocco con tre dita per uscire e due dita ferme per ricentrare. */
    var locked = false
        set(value) {
            field = value
            shownAt = SystemClock.uptimeMillis()
            invalidate()
        }
    /** Addosso, ma in tasca. */
    var pocket = false
    private var lockedPointers = 0

    private fun lockedTouch(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lockedPointers = 1; downAt = e.eventTime }
            MotionEvent.ACTION_POINTER_DOWN -> lockedPointers = max(lockedPointers, e.pointerCount)
            MotionEvent.ACTION_UP -> {
                val ms = e.eventTime - downAt
                if (lockedPointers == 3 && ms < 250) onExit()
                else if (lockedPointers == 2 && ms in 500..2500) onRecenter()
            }
        }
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
    private var lastTwoY = 0f
    private var twoDownY = 0f
    private var twoDownSpan = 0f
    /** Due dita: 0 = non ancora deciso, 1 = scorrimento, 2 = zoom (pizzico). */
    private var twoMode = 0
    /** Tre dita: ultimo scatto di vibrazione, in larghezza dello schermo. */
    private var zoomTick = 0f
    private var downCx = 0f
    private var downScreen = DesktopSession.active
    private var downCy = 0f
    private var lastTapX = 0f
    private var lastTapY = 0f
    private var dragByTap = false
    private val tapDrag = TapDrag(InputSender::dragStart, InputSender::dragEnd) {
        // meno di 40 ms dopo il rilascio Android non lo riconosce come doppio clic
        postDelayed({ InputSender.click() }, 60)
    }
    private val tapOver = Runnable { tapDrag.timeout() }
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
        removeCallbacks(tapOver)
        tapDrag.finish()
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
        val common = listOf(
            tr("tocco = clic · doppio tocco e tieni = trascina", "tap = click · double tap and hold = drag"),
            tr("2 dita = scorri · pizzica = zoom · tocco = clic destro", "2 fingers = scroll · pinch = zoom · tap = right click"),
            tr("2 dita ferme = ricentra", "2 fingers held still = recenter"),
            tr("3 dita su o giù = schermi più vicini o lontani", "3 fingers up or down = screens closer or farther"),
            tr("tocco con 4 dita = menu Holo Desk", "tap with 4 fingers = Holo Desk menu"),
            "",
            tr("tocco con 3 dita o Indietro = esci", "tap with 3 fingers or Back = exit"),
        )
        val lines = when {
            hands -> listOf(
                when (Prefs.cameraSpot) {
                    CameraSpot.BODY -> tr("Telefono addosso, camera posteriore in avanti.", "Phone on you, rear camera facing forward.")
                    CameraSpot.REAR -> tr("Telefono davanti a te, camera posteriore verso di te.", "Phone in front of you, rear camera facing you.")
                    else -> tr("Telefono davanti a te, a mezzo metro.", "Phone in front of you, half a metre away.")
                },
                tr("In verticale o in orizzontale è uguale.", "Upright or sideways, both work."),
                tr("Alza una mano e muovila come un mouse.", "Raise a hand and move it like a mouse."),
                "",
                tr("indice = puntatore · pizzico = tocco", "index finger = pointer · pinch = touch"),
                tr("V = menu contestuale, tenuta = ricentra · tre dita = indietro", "V = context menu, held = recenter · three fingers = back"),
                tr("pugno fermo = Holo Desk · due pugni = riallinea", "still fist = Holo Desk · two fists = realign"),
                "",
                tr("tocco con 3 dita sul telefono = esci", "tap the phone with 3 fingers = exit"),
            )
            pocket -> listOf(
                tr("Metti il telefono in tasca, guarda dritto e resta fermo.", "Put the phone in your pocket, look straight ahead and stand still."),
                tr("Quando vibra sei al centro: da lì puoi camminare.", "When it vibrates you are centred: from there you can walk."),
                tr("Il puntatore va dove guardi.", "The pointer goes where you look."),
                tr("Volume − = clic · Volume + = clic destro, tenuto = menu", "Volume − = click · Volume + = right click, held = menu"),
                tr("Guarda sempre dove metti i piedi.", "Always watch where you step."),
                "",
                tr("tocco con 3 dita sul telefono = esci", "tap the phone with 3 fingers = exit"),
            )
            locked -> listOf(
                tr("Metti il telefono al petto, camera posteriore libera e in avanti.", "Wear the phone on your chest, rear camera clear and facing forward."),
                tr("Guarda dritto e resta fermo: quando vibra sei al centro.", "Look straight ahead and stand still: when it vibrates you are centred."),
                tr("Poi fai dei passi: gli schermi restano nella stanza.", "Then walk: the screens stay in the room."),
                tr("Guarda sempre dove metti i piedi.", "Always watch where you step."),
                "",
                tr("2 dita ferme = ricentra", "2 fingers held still = recenter"),
                tr("tocco con 3 dita sul telefono = esci", "tap the phone with 3 fingers = exit"),
            )
            airMode -> listOf(
                if (Prefs.airAlways) tr("Muovi il telefono: il puntatore segue.", "Move the phone: the pointer follows.")
                else tr("Tieni il pollice sullo schermo e muovi il telefono.", "Keep your thumb on the screen and move the phone."),
                "",
            ) + common + listOf("", tr("Volume − = clic · Volume + = clic destro", "Volume − = click · Volume + = right click"))
            else -> listOf(tr("Un dito muove il puntatore.", "One finger moves the pointer."), "") + common
        }
        val lh = 58f
        var y = height / 2f - (lines.size * lh) / 2f
        canvas.drawText(if (hands) tr("Mani", "Hands") else if (locked) tr("6DoF camminando", "Walk-around 6DoF") else if (airMode) tr("Mouse aereo", "Air mouse") else "Touchpad", width / 2f, y - 36f, title)
        y += 36f
        for (l in lines) {
            text.textSize = 40f
            text.measureText(l).let { if (it > width - 60f) text.textSize *= (width - 60f) / it }
            canvas.drawText(l, width / 2f, y, text)
            y += lh
        }
        if (blackScreen) postInvalidateDelayed(100)
    }

    /** Distanza tra le prime due dita. */
    private fun span(e: MotionEvent) =
        if (e.pointerCount < 2) twoDownSpan else hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0))

    private fun avgY(e: MotionEvent): Float {
        var s = 0f
        for (i in 0 until e.pointerCount) s += e.getY(i)
        return s / e.pointerCount
    }

    /** Tre dita: su = tutti gli schermi (o quello del Cinema) più vicini, giù = più lontani. */
    private fun zoomAll(y: Float) {
        if (lastTwoY.isNaN()) lastTwoY = y
        if (twoMode != 4) {
            if (abs(y - twoDownY) < slop || (Cinema.active && !CinemaSpatial.active)) return
            twoMode = 4
            moved = true
            lastTwoY = y
        }
        Prefs.zoomAll(exp((lastTwoY - y) / ZOOM_STEP))
        lastTwoY = y
        if (abs(Prefs.shownDeg - zoomTick) > zoomTick * 0.1f) {
            zoomTick = Prefs.shownDeg
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (locked) {
            lockedTouch(e)
            return true
        }
        if (e.actionMasked != MotionEvent.ACTION_MOVE) AirMouse.noteInput()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x; lastY = e.y; downX = e.x; downY = e.y
                downAt = e.eventTime
                downCx = Cursor.x; downCy = Cursor.y; downScreen = DesktopSession.active
                moved = false
                maxPointers = 1
                twoMode = 0
                dragByTap = false
                secondPress = false
                recentered = false
                removeCallbacks(twoFingerRecenter)
                // doppio tocco e tieni = trascina, con la pressione del primo tocco
                if (tapDrag.down(hypot(e.x - lastTapX, e.y - lastTapY) < slop * 4)) {
                    dragByTap = true
                    if (airMode) AirMouse.freeze(90) // un doppio clic veloce non deve spostare niente
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                }
                if (airMode) postDelayed(engage, if (dragByTap) 0L else 90L)
                else if (!dragByTap) postDelayed(longPress, 450)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                tapDrag.finish()
                // pollice appoggiato da un po' + secondo dito = tasto sinistro (clic, o trascina se lo tieni).
                // Solo con la "frizione": se il cursore segue sempre, due dita devono poter scorrere e fare zoom.
                if (airMode && Prefs.secondFingerClick && !Prefs.airAlways && e.pointerCount == 2 && maxPointers == 1 &&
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
                if (maxPointers >= 3) {
                    if (twoMode == 2) InputSender.pinch(span(e) / twoDownSpan.coerceAtLeast(1f), end = true)
                    twoMode = 0
                    zoomTick = Prefs.shownDeg
                }
                lastTwoY = avgY(e)
                twoDownY = lastTwoY
                twoDownSpan = span(e)
                if (maxPointers == 2 && !moved) {
                    removeCallbacks(twoFingerRecenter)
                    postDelayed(twoFingerRecenter, 550L)
                } else {
                    removeCallbacks(twoFingerRecenter)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (secondPress || recentered) return true
                if (maxPointers >= 3) {
                    if (e.pointerCount >= 3) zoomAll(avgY(e))
                } else if (e.pointerCount >= 2) {
                    val y = avgY(e)
                    val dy = if (lastTwoY.isNaN()) 0f else y - lastTwoY
                    lastTwoY = y
                    if (twoMode == 0) {
                        val open = abs(span(e) - twoDownSpan)
                        val slide = abs(y - twoDownY)
                        if (open > slop * 2 && open > slide * 1.5f) twoMode = 2
                        else if (slide > slop && slide > open * 0.7f) twoMode = 1
                        if (twoMode != 0) {
                            moved = true
                            removeCallbacks(twoFingerRecenter)
                            if (twoMode == 2) twoDownSpan = span(e)
                        }
                    }
                    when (twoMode) {
                        1 -> InputSender.scroll(dy / SCROLL_STEP) // dita verso il basso = contenuto verso il basso
                        2 -> {
                            val now = span(e).coerceAtLeast(1f)
                            if (CinemaSpatial.active) {
                                // nel Cinema il pizzico allarga lo schermo: ai lettori video non serve
                                Prefs.zoomAll(now / twoDownSpan.coerceAtLeast(1f))
                                twoDownSpan = now
                            } else InputSender.pinch(now / twoDownSpan.coerceAtLeast(1f))
                        }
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
                lastTwoY = Float.NaN // la media delle dita sta per saltare
                if (twoMode == 2) {
                    if (CinemaSpatial.active) Prefs.save() else InputSender.pinch(span(e) / twoDownSpan.coerceAtLeast(1f), end = true)
                    twoMode = 3 // finito: serve un gesto nuovo
                }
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
                if (twoMode == 2) { if (CinemaSpatial.active) Prefs.save() else InputSender.pinch(1f, end = true) }
                if (twoMode == 4) Prefs.save()
                twoMode = 0
                secondPress = false
                val up = e.actionMasked == MotionEvent.ACTION_UP
                val tap = up && !moved && !recentered && e.eventTime - downAt < 250
                recentered = false
                val pressing = tapDrag.up(tap && maxPointers == 1 && e.eventTime - downAt < 180)
                if (pressing) {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                } else if (InputSender.dragging) {
                    InputSender.dragEnd()
                } else if (tap) {
                    when {
                        maxPointers >= 4 -> onMenu()
                        maxPointers == 3 -> onExit()
                        maxPointers == 2 -> InputSender.click(MotionEvent.BUTTON_SECONDARY)
                        else -> {
                            if (airMode) {
                                // un tocco può far tremare il telefono: clic dove era il cursore
                                if (downScreen in DesktopSession.screens) DesktopSession.active = downScreen
                                Cursor.x = downCx; Cursor.y = downCy
                                InputSender.hover()
                            }
                            // nel Cinema e nei nostri menu non c'è niente da trascinare: clic subito
                            if (Cinema.active || HoloDesk.modal) InputSender.click(MotionEvent.BUTTON_PRIMARY)
                            else {
                                if (airMode) AirMouse.freeze(TapDrag.HOLD_MS)
                                tapDrag.tap()
                                removeCallbacks(tapOver)
                                postDelayed(tapOver, TapDrag.HOLD_MS)
                            }
                            lastTapX = e.x; lastTapY = e.y
                        }
                    }
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                }
            }
        }
        return true
    }

    companion object {
        private const val SCROLL_STEP = 40f
        /** Pixel di trascinamento con tre dita per ingrandire di e (2,7 volte). */
        private const val ZOOM_STEP = 900f
    }
}
