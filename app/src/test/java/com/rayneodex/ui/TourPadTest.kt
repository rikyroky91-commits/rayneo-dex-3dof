package com.rayneodex.ui

import android.app.Activity
import android.app.Application
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.widget.FrameLayout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.time.Duration

/** I gesti spiegati nel tutorial, fatti con dita vere (finte) sull'area di prova: se la lezione non riesce, chi impara resta bloccato. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class TourPadTest {
    private lateinit var a: Activity
    private lateinit var game: TourGame
    private lateinit var pad: TourPad
    private var down = 0L

    @Before
    fun prepara() {
        a = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    private fun open(l: Lesson) {
        game = TourGame(l)
        pad = TourPad(a, game) {}
        a.setContentView(FrameLayout(a).apply { addView(pad, FrameLayout.LayoutParams(740, 700)) })
        pause(50)
    }

    private fun pause(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun send(action: Int, vararg p: Pair<Float, Float>) {
        if (action == MotionEvent.ACTION_DOWN) down = SystemClock.uptimeMillis()
        val props = Array(p.size) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val at = Array(p.size) { i -> MotionEvent.PointerCoords().apply { x = p[i].first; y = p[i].second; pressure = 1f; size = 1f } }
        val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, p.size, props, at, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        pad.dispatchTouchEvent(e)
        e.recycle()
    }

    private fun fingers(n: Int, y: Float) = Array(n) { i -> 200f + i * 110f to y }

    private fun land(n: Int, y: Float = 350f) {
        send(MotionEvent.ACTION_DOWN, *fingers(1, y))
        for (i in 2..n) { pause(8); send(MotionEvent.ACTION_POINTER_DOWN or ((i - 1) shl 8), *fingers(i, y)) }
    }

    private fun lift(n: Int, y: Float = 350f) {
        for (i in n downTo 2) { send(MotionEvent.ACTION_POINTER_UP or ((i - 1) shl 8), *fingers(i, y)); pause(8) }
        send(MotionEvent.ACTION_UP, *fingers(1, y))
    }

    private fun slide(n: Int, from: Float, to: Float) {
        for (i in 1..20) { pause(8); send(MotionEvent.ACTION_MOVE, *fingers(n, from + (to - from) * i / 20)) }
    }

    /** Un dito che porta la freccia a [x],[y], in più passate se serve. */
    private fun aim(x: Float, y: Float, lift: Boolean = true, start: Boolean = true) {
        var px = 370f
        var py = 350f
        if (start) send(MotionEvent.ACTION_DOWN, px to py)
        repeat(400) {
            val dx = (x - game.x).coerceIn(-20f, 20f)
            val dy = (y - game.y).coerceIn(-20f, 20f)
            if (dx * dx + dy * dy < 9f) return@repeat
            pause(8)
            px += dx / 3; py += dy / 3
            send(MotionEvent.ACTION_MOVE, px to py)
        }
        if (lift) { send(MotionEvent.ACTION_UP, px to py); pause(400) }
    }

    private fun tap(x: Float = 370f, y: Float = 350f) {
        send(MotionEvent.ACTION_DOWN, x to y); pause(60); send(MotionEvent.ACTION_UP, x to y)
    }

    @Test
    fun muovi() {
        open(Lesson.MOVE)
        aim(TourGame.DOT_X, TourGame.DOT_Y)
        assertTrue(game.done)
    }

    @Test
    fun clicca() {
        open(Lesson.CLICK)
        aim(TourGame.CX, TourGame.CY)
        assertFalse(game.done)
        tap(); pause(300)
        assertTrue(game.done)
    }

    @Test
    fun trascinaColTocco() {
        open(Lesson.DRAG)
        aim(TourGame.CARD_X, TourGame.CARD_Y)
        tap(); pause(90)
        send(MotionEvent.ACTION_DOWN, 370f to 350f)
        assertTrue(game.grabbed)
        pause(300)
        aim(TourGame.ZONE_X, TourGame.ZONE_Y, start = false)
        assertTrue(game.done)
    }

    @Test
    fun trascinaTenendoFermo() {
        open(Lesson.DRAG)
        aim(TourGame.CARD_X, TourGame.CARD_Y)
        send(MotionEvent.ACTION_DOWN, 370f to 350f)
        pause(500)
        assertTrue(game.grabbed)
        aim(TourGame.ZONE_X, TourGame.ZONE_Y, start = false)
        assertTrue(game.done)
    }

    @Test
    fun scorri() {
        open(Lesson.SCROLL)
        repeat(3) { land(2, 600f); slide(2, 600f, 200f); lift(2, 200f); pause(100) }
        assertTrue(game.done)
    }

    @Test
    fun clicDestro() {
        open(Lesson.RIGHT)
        tap(); pause(300)
        assertFalse(game.done)
        land(2); pause(60); lift(2)
        assertTrue(game.done)
    }

    @Test
    fun ricentra() {
        open(Lesson.RECENTER)
        land(2); pause(60); lift(2) // troppo breve
        pause(600)
        assertFalse(game.done)
        land(2); pause(600)
        assertTrue(game.done)
        lift(2)
    }

    @Test
    fun avvicina() {
        open(Lesson.SCREENS)
        repeat(2) { land(3, 600f); slide(3, 600f, 200f); lift(3, 200f); pause(100) }
        assertTrue(game.done)
    }

    @Test
    fun menu() {
        open(Lesson.MENU)
        land(3); pause(50); lift(3); pause(100)
        assertFalse(game.done)
        land(4); pause(50); lift(4)
        assertTrue(game.done)
    }
}
