package com.rayneodex.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.rayneodex.desktop.TapDrag
import com.rayneodex.R
import com.rayneodex.tr
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** La scrivania finta: quello che si vedrebbe negli occhiali. */
@SuppressLint("ViewConstructor")
class TourScreen(context: Context, private val game: TourGame) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    private val box = RectF()
    private val arrow = Path().apply {
        moveTo(0f, 0f); lineTo(0f, 62f); lineTo(15f, 48f); lineTo(26f, 72f); lineTo(38f, 66f); lineTo(27f, 43f); lineTo(46f, 43f); close()
    }
    /** Da quando è riuscito: serve alle animazioni. */
    private var doneAt = 0L

    override fun onMeasure(w: Int, h: Int) =
        super.onMeasure(w, MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(w) * 9 / 16, MeasureSpec.EXACTLY))

    private fun rect(c: Canvas, cx: Float, cy: Float, w: Float, h: Float, r: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
        box.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
        c.drawRoundRect(box, r, r, paint)
    }

    private fun edge(c: Canvas, cx: Float, cy: Float, w: Float, h: Float, r: Float, color: Int, width: Float = 6f) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width
        paint.color = color
        box.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
        c.drawRoundRect(box, r, r, paint)
        paint.style = Paint.Style.FILL
    }

    private fun words(c: Canvas, s: String, x: Float, y: Float, size: Float, room: Float, color: Int = Color.WHITE) {
        text.textSize = size
        text.color = color
        val w = text.measureText(s)
        if (w > room) text.textSize = size * room / w
        c.drawText(s, x, y, text)
    }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        if (game.done && doneAt == 0L) doneAt = now
        val since = if (doneAt == 0L) 0f else ((now - doneAt) / 450f).coerceAtMost(1f)
        val pulse = (sin(now / 1000.0 * 2 * PI / 1.4) * 0.5 + 0.5).toFloat()
        val k = width / TourGame.W
        c.save()
        // gli occhiali vedono solo il riquadro: lo schermo ci si muove dentro
        box.set(0f, 0f, width.toFloat(), height.toFloat())
        val clip = Path().apply { addRoundRect(box, 8f * k, 8f * k, Path.Direction.CW) }
        c.clipPath(clip)
        c.drawColor(Color.rgb(5, 6, 10))
        c.scale(k, k)
        when (game.lesson) {
            Lesson.RECENTER -> {
                val off = 1f - since * since * (3 - 2 * since)
                c.translate(430f * off, 90f * off)
                c.rotate(9f * off, TourGame.W / 2, TourGame.H / 2)
                c.scale(0.86f, 0.86f, TourGame.W / 2, TourGame.H / 2)
            }
            Lesson.SCREENS -> {
                val s = 0.7f * game.zoom
                c.scale(s, s, TourGame.W / 2, TourGame.H / 2)
            }
            else -> Unit
        }
        desktop(c)
        when (game.lesson) {
            Lesson.MOVE -> {
                val r = TourGame.DOT_R
                paint.color = if (game.done) Kit.GOOD else Color.argb((70 + 90 * pulse).toInt(), 255, 184, 46)
                c.drawCircle(TourGame.DOT_X, TourGame.DOT_Y, r * (0.85f + 0.2f * pulse), paint)
                paint.color = if (game.done) Kit.GOOD else Kit.WARN
                c.drawCircle(TourGame.DOT_X, TourGame.DOT_Y, r * 0.45f, paint)
            }
            Lesson.CLICK -> {
                val lit = game.onButton()
                rect(c, TourGame.CX, TourGame.CY, TourGame.BUTTON_W, TourGame.BUTTON_H, 60f, if (game.done) Kit.GOOD else if (game.pressed && lit) Color.rgb(78, 36, 12) else Kit.ACCENT)
                if (lit && !game.done) edge(c, TourGame.CX, TourGame.CY, TourGame.BUTTON_W + 22f, TourGame.BUTTON_H + 22f, 68f, Color.WHITE)
                words(c, if (game.done) "✓" else tr("Cliccami", "Click me"), TourGame.CX, TourGame.CY + 26f, 74f, TourGame.BUTTON_W - 50f)
            }
            Lesson.DRAG -> {
                rect(c, TourGame.ZONE_X, TourGame.ZONE_Y, TourGame.ZONE_W, TourGame.ZONE_H, 44f, Color.argb(130, 20, 9, 4))
                edge(c, TourGame.ZONE_X, TourGame.ZONE_Y, TourGame.ZONE_W, TourGame.ZONE_H, 44f, if (game.done) Kit.GOOD else Color.argb((130 + 125 * pulse).toInt(), 255, 184, 46), 8f)
                if (!game.done) words(c, tr("Qui", "Here"), TourGame.ZONE_X, TourGame.ZONE_Y + 24f, 68f, TourGame.ZONE_W - 40f, Color.rgb(210, 214, 226))
                val grow = if (game.grabbed) 1.08f else 1f
                rect(c, game.cardX, game.cardY, TourGame.CARD_W * grow, TourGame.CARD_H * grow, 34f, if (game.done) Kit.GOOD else Kit.ACCENT)
                if (game.grabbed) edge(c, game.cardX, game.cardY, TourGame.CARD_W * grow, TourGame.CARD_H * grow, 34f, Color.WHITE)
                words(c, if (game.done) "✓" else tr("Scheda", "Card"), game.cardX, game.cardY + 22f, 62f, TourGame.CARD_W - 40f)
            }
            Lesson.SCROLL -> page(c)
            Lesson.RIGHT -> {
                rect(c, TourGame.CX, TourGame.CY - 20f, 170f, 210f, 24f, Color.rgb(232, 236, 246))
                for (i in 0..3) rect(c, TourGame.CX - (if (i == 3) 25f else 0f), TourGame.CY - 80f + i * 38f, if (i == 3) 60f else 110f, 14f, 7f, Color.rgb(150, 160, 185))
                if (game.done) {
                    val names = listOf(tr("Copia", "Copy"), tr("Incolla", "Paste"), tr("Cancella", "Delete"))
                    rect(c, TourGame.CX + 250f, TourGame.CY + 110f, 400f, 330f, 34f, Kit.SOFT)
                    for ((i, n) in names.withIndex()) words(c, n, TourGame.CX + 250f, TourGame.CY + 25f + i * 100f, 54f, 350f)
                }
            }
            Lesson.RECENTER -> words(c, if (game.done) tr("Dritto davanti a te", "Straight ahead") else tr("Sono finito di lato", "I drifted to the side"), TourGame.CX, TourGame.CY + 20f, 80f, 1000f)
            Lesson.SCREENS -> words(c, if (game.done) tr("Più vicino", "Closer") else tr("Avvicinami", "Bring me closer"), TourGame.CX, TourGame.CY + 20f, 90f, 1000f)
            Lesson.MENU -> if (game.done) {
                rect(c, TourGame.CX, 560f, 1120f, 330f, 60f, Color.rgb(24, 13, 8))
                edge(c, TourGame.CX, 560f, 1120f, 330f, 60f, Kit.ACCENT_EDGE, 4f)
                words(c, "Holo Desk", TourGame.CX, 470f, 48f, 900f, Kit.MUTED)
                for ((i, s) in listOf("⌂", "↩", "⌨", "◎", "＋").withIndex()) {
                    paint.color = if (i == 3) Kit.ACCENT else Color.rgb(72, 54, 44)
                    c.drawCircle(TourGame.CX - 400f + i * 200f, 590f, 68f, paint)
                    words(c, s, TourGame.CX - 400f + i * 200f, 614f, 70f, 120f)
                }
            } else words(c, tr("Dov'è il menu?", "Where is the menu?"), TourGame.CX, TourGame.CY + 20f, 80f, 1000f)
        }
        if (game.lesson !in setOf(Lesson.RECENTER, Lesson.SCREENS, Lesson.MENU, Lesson.SCROLL)) pointer(c)
        c.restore()
        postInvalidateOnAnimation()
    }

    private var sky: LinearGradient? = null

    private fun desktop(c: Canvas) {
        val g = sky ?: LinearGradient(0f, 0f, TourGame.W, TourGame.H, Color.rgb(22, 38, 84), Color.rgb(52, 92, 128), Shader.TileMode.CLAMP).also { sky = it }
        paint.shader = g
        box.set(0f, 0f, TourGame.W, TourGame.H)
        c.drawRoundRect(box, 8f, 8f, paint)
        paint.shader = null
        rect(c, TourGame.CX, 850f, TourGame.W, 100f, 0f, Color.argb(200, 20, 11, 7))
        for (i in 0..5) rect(c, TourGame.CX - 225f + i * 90f, 850f, 58f, 58f, 17f, ICONS[i])
    }

    private fun page(c: Canvas) {
        c.save()
        rect(c, TourGame.CX, 415f, 1080f, 720f, 36f, Color.rgb(238, 241, 248))
        c.clipRect(TourGame.CX - 540f, 125f, TourGame.CX + 540f, 775f)
        c.translate(0f, -game.scrolled)
        for (i in 0..11) {
            val top = 200f + i * 120f
            rect(c, TourGame.CX - 420f, top, 90f, 80f, 20f, ICONS[i % ICONS.size])
            rect(c, TourGame.CX + 80f, top - 18f, 780f, 22f, 11f, Color.rgb(120, 130, 155))
            rect(c, TourGame.CX - 20f, top + 22f, 580f, 18f, 9f, Color.rgb(186, 193, 210))
        }
        rect(c, TourGame.CX, 1610f, 560f, 110f, 44f, if (game.done) Kit.GOOD else Kit.WARN)
        words(c, tr("Fine della pagina", "End of the page"), TourGame.CX, 1626f, 48f, 500f)
        c.restore()
        rect(c, TourGame.CX + 520f, 200f + 430f * game.scrolled / TourGame.SCROLL_END, 12f, 130f, 6f, Color.rgb(150, 158, 180))
    }

    private fun pointer(c: Canvas) {
        c.save()
        c.translate(game.x, game.y)
        c.scale(1.25f, 1.25f)
        paint.color = Color.WHITE
        c.drawPath(arrow, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f
        paint.color = Color.rgb(20, 22, 30)
        c.drawPath(arrow, paint)
        paint.style = Paint.Style.FILL
        c.restore()
    }

    private companion object {
        val ICONS = intArrayOf(Color.rgb(255, 122, 89), Color.rgb(76, 195, 110), Color.rgb(255, 196, 66), Color.rgb(72, 150, 255), Color.rgb(196, 110, 240), Color.rgb(70, 206, 206))
    }
}

/**
 * Il telefono che fa da touchpad, solo per allenarsi: stessi gesti e stessi tempi di [PadView], ma comanda [game].
 * Finché non lo si tocca, dei puntini mostrano il gesto da fare.
 */
@SuppressLint("ViewConstructor")
class TourPad(context: Context, private val game: TourGame, private val changed: () -> Unit) : View(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tapDrag = TapDrag(game::press, game::release) { game.click() }
    private val tapOver = Runnable { tapDrag.timeout(); after() }
    private val longPress = Runnable {
        if (moved || fingers != 1 || game.pressed) return@Runnable
        game.press()
        holding = true
        buzz(HapticFeedbackConstants.LONG_PRESS)
        after()
    }
    private val twoStill = Runnable {
        if (moved || fingers != 2) return@Runnable
        used = true
        game.hold()
        buzz(HapticFeedbackConstants.LONG_PRESS)
        after()
    }
    private val touches = ArrayList<FloatArray>()
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    private var tapX = 0f
    private var tapY = 0f
    private var fingers = 0
    private var moved = false
    private var holding = false
    private var used = false
    private var wasDone = false
    private var idleSince = SystemClock.uptimeMillis()

    init {
        contentDescription = tr("Area per allenarsi", "Practice area")
        isHapticFeedbackEnabled = true
    }

    private fun buzz(kind: Int) = performHapticFeedback(kind)

    private fun after() {
        if (game.done && !wasDone) {
            wasDone = true
            buzz(HapticFeedbackConstants.CONFIRM)
        }
        changed()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tapOver); removeCallbacks(longPress); removeCallbacks(twoStill)
        super.onDetachedFromWindow()
    }

    private fun mid(e: MotionEvent, axis: Int): Float {
        var s = 0f
        for (i in 0 until e.pointerCount) s += if (axis == 0) e.getX(i) else e.getY(i)
        return s / e.pointerCount
    }

    private fun anchor(e: MotionEvent) {
        lastX = mid(e, 0); lastY = mid(e, 1)
        downX = lastX; downY = lastY
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        touches.clear()
        val end = e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL
        if (!end) for (i in 0 until e.pointerCount)
            if (e.actionMasked != MotionEvent.ACTION_POINTER_UP || i != e.actionIndex) touches += floatArrayOf(e.getX(i), e.getY(i))
        idleSince = SystemClock.uptimeMillis()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                fingers = 1; moved = false; holding = false; used = false
                downAt = e.eventTime
                anchor(e)
                if (tapDrag.down(hypot(e.x - tapX, e.y - tapY) < slop * 4)) buzz(HapticFeedbackConstants.LONG_PRESS)
                else postDelayed(longPress, 450)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                tapDrag.finish()
                removeCallbacks(longPress); removeCallbacks(twoStill)
                fingers = max(fingers, e.pointerCount)
                anchor(e)
                if (fingers == 2 && !moved) postDelayed(twoStill, 550)
            }
            MotionEvent.ACTION_MOVE -> if (e.pointerCount == fingers && !used) {
                val x = mid(e, 0); val y = mid(e, 1)
                if (!moved && hypot(x - downX, y - downY) > slop) {
                    moved = true
                    lastX = x; lastY = y
                    removeCallbacks(longPress); removeCallbacks(twoStill)
                }
                if (moved) {
                    val dx = x - lastX; val dy = y - lastY
                    lastX = x; lastY = y
                    when (fingers) {
                        1 -> game.move(dx * SPEED * TourGame.W / width, dy * SPEED * TourGame.W / width)
                        2 -> game.scroll(dy * 2f * TourGame.W / width)
                        3 -> game.zoomBy(exp(-dy / (260f * density)))
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress); removeCallbacks(twoStill)
                val quick = !end || (e.actionMasked == MotionEvent.ACTION_UP && !moved && !used && e.eventTime - downAt < 250)
                when {
                    tapDrag.up(quick && e.eventTime - downAt < 180) -> buzz(HapticFeedbackConstants.VIRTUAL_KEY)
                    holding -> game.release()
                    quick -> {
                        buzz(HapticFeedbackConstants.VIRTUAL_KEY)
                        when {
                            fingers >= 4 -> game.menu()
                            fingers == 2 -> game.rightClick()
                            fingers == 1 -> {
                                tapX = e.x; tapY = e.y
                                tapDrag.tap()
                                removeCallbacks(tapOver)
                                postDelayed(tapOver, TapDrag.HOLD_MS)
                            }
                        }
                    }
                }
                holding = false
            }
        }
        after()
        invalidate()
        return true
    }

    override fun onDraw(c: Canvas) {
        val r = 4f * density
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(110, 20, 9, 4)
        c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * density
        paint.color = if (game.done) Kit.GOOD else Kit.ACCENT_EDGE
        val m = density
        c.drawRoundRect(m, m, width - m, height - m, r, r, paint)
        paint.style = Paint.Style.FILL
        if (touches.isNotEmpty()) for (t in touches) finger(c, t[0], t[1], 1f, true)
        else if (!game.done && SystemClock.uptimeMillis() - idleSince > 700) demo(c)
        postInvalidateOnAnimation()
    }

    private fun finger(c: Canvas, x: Float, y: Float, press: Float, real: Boolean) {
        val base = if (real) Kit.GLOW else Color.rgb(255, 226, 180)
        paint.color = Color.argb((50 * press).toInt() + 14, Color.red(base), Color.green(base), Color.blue(base))
        c.drawCircle(x, y, 34f * density, paint)
        paint.color = Color.argb((190 * press).toInt() + 30, Color.red(base), Color.green(base), Color.blue(base))
        c.drawCircle(x, y, (15f + 5f * press) * density, paint)
    }

    /** Il gesto, ripetuto: [p] va da 0 a 1 in due secondi. */
    private fun demo(c: Canvas) {
        val p = (SystemClock.uptimeMillis() % 2200) / 2200f
        val cx = width / 2f
        val cy = height / 2f
        val gap = 56f * density
        fun ease(v: Float) = v.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
        /** Tocco veloce tra [a] e [b]. */
        fun tapped(a: Float, b: Float) = if (p in a..b) 1f else 0f
        when (game.lesson) {
            Lesson.MOVE -> finger(c, cx + (ease(p * 1.3f) - 0.5f) * width * 0.45f, cy - (ease(p * 1.3f) - 0.5f) * height * 0.3f, if (p < 0.85f) 1f else 0f, false)
            Lesson.CLICK -> finger(c, cx, cy, tapped(0.35f, 0.5f), false)
            // tocca, torna giù, muove
            Lesson.DRAG -> finger(c, cx + (ease((p - 0.35f) / 0.45f) - 0.5f) * width * 0.4f, cy, if (p in 0.08f..0.16f || p in 0.24f..0.88f) 1f else 0f, false)
            Lesson.SCROLL -> for (i in 0..1) finger(c, cx + (i - 0.5f) * gap, cy - (ease(p * 1.3f) - 0.5f) * height * 0.45f, if (p < 0.85f) 1f else 0f, false)
            Lesson.RIGHT -> for (i in 0..1) finger(c, cx + (i - 0.5f) * gap, cy, tapped(0.35f, 0.5f), false)
            Lesson.RECENTER -> for (i in 0..1) finger(c, cx + (i - 0.5f) * gap, cy, tapped(0.15f, 0.8f), false)
            Lesson.SCREENS -> for (i in 0..2) finger(c, cx + (i - 1) * gap, cy - (ease(p * 1.3f) - 0.5f) * height * 0.45f + abs(i - 1) * 14f * density, if (p < 0.85f) 1f else 0f, false)
            Lesson.MENU -> for (i in 0..3) finger(c, cx + (i - 1.5f) * gap, cy + (if (i == 0 || i == 3) 16f else 0f) * density, tapped(0.35f, 0.5f), false)
        }
    }

    private companion object {
        const val SPEED = 1.5f
    }
}

/** Il salotto dietro all'esercizio: la tv della foto finisce sotto alla scrivania finta, il tavolino sotto al touchpad. */
class TourRoom(context: Context) : View(context) {
    private val image = BitmapFactory.decodeResource(resources, R.drawable.room_lesson, BitmapFactory.Options().apply { inScaled = false; inPreferredConfig = Bitmap.Config.RGB_565 })
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dark = Paint()
    private val to = RectF()

    fun place(left: Int, top: Int, width: Int) {
        val u = width / TV_W
        val x = left - TV_X * u
        val y = top - TV_Y * u
        to.set(x, y, x + PHOTO_W * u, y + PHOTO_W * u * image.height / image.width)
        val b = Kit.BACK
        dark.shader = LinearGradient(0f, top - 60 * u, 0f, top.toFloat(), b, Color.argb(0, Color.red(b), Color.green(b), Color.blue(b)), Shader.TileMode.CLAMP)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Kit.BACK)
        if (to.isEmpty) return
        c.drawBitmap(image, null, to, paint)
        // i testi in alto restano leggibili
        c.drawRect(0f, 0f, width.toFloat(), to.top + TV_Y * to.width() / PHOTO_W, dark)
    }

    private companion object {
        // dove sta la tv nella foto, larga 390
        const val PHOTO_W = 390f
        const val TV_X = 27f
        const val TV_Y = 164f
        const val TV_W = 337f
    }
}

/** Buio su tutto tranne un riquadro: la parte della pagina di cui si sta parlando. */
class TourLight(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path().apply { fillType = Path.FillType.EVEN_ODD }
    val hole = RectF()

    override fun onDraw(c: Canvas) {
        val r = 5f * resources.displayMetrics.density
        path.rewind()
        path.fillType = Path.FillType.EVEN_ODD
        path.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
        if (!hole.isEmpty) path.addRoundRect(hole, r, r, Path.Direction.CW)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(205, 10, 5, 3)
        c.drawPath(path, paint)
        if (hole.isEmpty) return
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.5f * resources.displayMetrics.density
        paint.color = Kit.ACCENT_TEXT
        c.drawRoundRect(hole, r, r, paint)
    }
}
