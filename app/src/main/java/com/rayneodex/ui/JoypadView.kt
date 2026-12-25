package com.rayneodex.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.rayneodex.Prefs
import com.rayneodex.desktop.Cinema
import com.rayneodex.desktop.DesktopSession
import com.rayneodex.desktop.Gamepad
import com.rayneodex.desktop.TouchPad
import com.rayneodex.shizuku.ShizukuBridge
import com.rayneodex.tr
import kotlin.math.sqrt

/**
 * Il telefono, di traverso, fa da joypad ([TouchPad]). Al gioco arriva un joypad vero: lo crea il servizio, legato allo schermo dove si
 * gioca. La schermata resta in verticale e il disegno si gira da solo secondo come si tiene il telefono.
 */
@SuppressLint("ViewConstructor")
class JoypadView(context: Context, private val onExit: () -> Unit) : View(context), SensorEventListener {
    private var pad = TouchPad(2.1f)
    /** 1 = bordo alto del telefono a sinistra, -1 = a destra. */
    @Volatile private var side = 1
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = resources.getFont(com.rayneodex.R.font.familjen_bold) }
    private val thread = HandlerThread("joypad", android.os.Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val worker = Handler(thread.looper)
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val lock = Any()

    /** Lo schermo a cui è collegato adesso, -1 = nessuno. */
    private var on = -1
    @Volatile private var problem: String? = null

    // giroscopio
    private val gravity = floatArrayOf(9.8f, 0f, 0f)
    private var yaw = 0f
    private var pitch = 0f
    private var gyroAt = 0L
    private val out = FloatArray(6)
    private var sentAt = 0L

    private val exit = Runnable {
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onExit()
    }
    private var middle = -1
    private var middleGyro = false

    init {
        setBackgroundColor(Color.BLACK)
        isHapticFeedbackEnabled = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = "Joypad"
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        worker.post(watch)
        sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { sensors.registerListener(this, it, 5000, worker) }
        sensors.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME, worker) }
    }

    override fun onDetachedFromWindow() {
        sensors.unregisterListener(this)
        removeCallbacks(exit)
        worker.removeCallbacks(watch)
        worker.post {
            try { ShizukuBridge.service?.gamepad(-1) } catch (_: Throwable) {}
            thread.quitSafely()
        }
        super.onDetachedFromWindow()
    }

    /** Il gioco può passare dal desktop al Cinema, o il servizio ripartire: il joypad lo segue. */
    private val watch = object : Runnable {
        override fun run() {
            val svc = ShizukuBridge.service
            val to = if (Cinema.active) Cinema.displayId else DesktopSession.activeId
            if (svc == null) on = -1
            else if (to >= 0 && to != on) try {
                val r = svc.gamepad(to)
                on = to
                problem = if (r.startsWith("ok")) null else r
                Log.i("RayNeoDesk", "joypad del telefono sullo schermo $to: $r")
                send(true)
                post { Gamepad.handOver("joypad sul telefono") }
                postInvalidate()
            } catch (t: Throwable) { Log.w("RayNeoDesk", "joypad del telefono: $t") }
            worker.postDelayed(this, 700)
        }
    }

    /** Dal thread [worker]. */
    private fun send(now: Boolean) {
        val t = System.nanoTime()
        if (!now && t - sentAt < 7_000_000L) return
        sentAt = t
        val b: Int; val x: Int; val y: Int
        synchronized(lock) {
            val gyro = Prefs.padGyro == 2 || (Prefs.padGyro == 1 && pad.sticks[4] > 0f)
            if (gyro && t - gyroAt < 100_000_000L) pad.aimed(yaw, pitch, Prefs.padGyroSpeed, out) else pad.sticks.copyInto(out)
            b = pad.buttons; x = pad.crossX; y = pad.crossY
        }
        try { ShizukuBridge.service?.moveGamepad(out, b, x, y) } catch (_: Throwable) {}
    }

    override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}

    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type == Sensor.TYPE_GRAVITY) {
            e.values.copyInto(gravity, 0, 0, 3)
            val now = if (gravity[0] > 5f) 1 else if (gravity[0] < -5f) -1 else side
            if (now != side && synchronized(lock) { !pad.busy }) { side = now; postInvalidate() }
            return
        }
        if (Prefs.padGyro == 0) return
        val g = sqrt(gravity[0] * gravity[0] + gravity[1] * gravity[1] + gravity[2] * gravity[2]).coerceAtLeast(1f)
        // girarsi di lato = ruotare attorno alla verticale, comunque sia inclinato il telefono; su e giù = attorno al suo lato lungo
        val turn = -(e.values[0] * gravity[0] + e.values[1] * gravity[1] + e.values[2] * gravity[2]) / g
        val k = 57.29578f
        val a = 0.5f
        yaw += a * (turn * k - yaw)
        pitch += a * (-side * e.values[1] * k - pitch)
        gyroAt = System.nanoTime()
        send(false)
    }

    // ------------------------------------------------------------------ dita

    private fun size() { if (width > 0 && height > 0) { val w = height.toFloat() / width; if (pad.w != w) synchronized(lock) { pad = TouchPad(w) } } }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = size()

    /** Dal vetro in verticale al joypad di traverso. */
    private fun px(x: Float, y: Float) = if (side > 0) y / width else (height - y) / width
    private fun py(x: Float, y: Float) = if (side > 0) 1 - x / width else x / width

    /** Un bit per ogni cosa premuta, croce e grilletti compresi. */
    private fun keys(): Int {
        fun bit(on: Boolean, n: Int) = if (on) 1 shl n else 0
        return pad.buttons or bit(pad.crossX < 0, 12) or bit(pad.crossX > 0, 13) or bit(pad.crossY < 0, 14) or bit(pad.crossY > 0, 15) or
            bit(pad.sticks[4] > 0f, 16) or bit(pad.sticks[5] > 0f, 17)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val i = e.actionIndex
        val id = e.getPointerId(i)
        val before = keys()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val x = px(e.getX(i), e.getY(i))
                val y = py(e.getX(i), e.getY(i))
                val aside = x - pad.w / 2
                if (kotlin.math.abs(aside) < 0.2f && y > 0.3f && y < 0.62f && middle < 0) {
                    middle = id
                    middleGyro = y < 0.46f
                    if (!middleGyro) postDelayed(exit, 500)
                    invalidate()
                    return true
                }
                synchronized(lock) { pad.down(id, x, y, e.eventTime) }
            }
            MotionEvent.ACTION_MOVE -> synchronized(lock) { for (k in 0 until e.pointerCount) pad.move(e.getPointerId(k), px(e.getX(k), e.getY(k)), py(e.getX(k), e.getY(k))) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (id == middle) {
                middle = -1
                removeCallbacks(exit)
                if (middleGyro) {
                    Prefs.padGyro = (Prefs.padGyro + 1) % 3
                    Prefs.save()
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                }
            } else synchronized(lock) { pad.up(id, e.eventTime) }
            MotionEvent.ACTION_CANCEL -> { middle = -1; removeCallbacks(exit); synchronized(lock) { pad.clear() } }
        }
        val after = keys()
        // si sente ogni pulsante premuto: il telefono non si guarda
        if (after and before.inv() != 0) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        val step = e.actionMasked != MotionEvent.ACTION_MOVE || after != before
        worker.post { send(step) }
        invalidate()
        return true
    }

    // ------------------------------------------------------------------ disegno

    override fun onDraw(c: Canvas) {
        size()
        val u = width.toFloat()
        c.save()
        if (side > 0) { c.translate(u, 0f); c.rotate(90f) } else { c.translate(0f, height.toFloat()); c.rotate(-90f) }
        c.scale(u, u)
        line.strokeWidth = 0.004f
        fun circle(x: Float, y: Float, r: Float, on: Boolean, name: String?, size: Float = r) {
            line.color = if (on) Kit.GLOW else Kit.LINE
            if (on) { fill.color = Kit.ACCENT; c.drawCircle(x, y, r, fill) }
            c.drawCircle(x, y, r, line)
            if (name != null) label(c, name, x, y, size, if (on) Kit.TEXT else Kit.OFF)
        }
        fun bar(b: FloatArray, on: Boolean, name: String) {
            line.color = if (on) Kit.GLOW else Kit.LINE
            if (on) { fill.color = Kit.ACCENT; c.drawRoundRect(b[0] + 0.02f, 0.02f, b[2] - 0.02f, b[3], 0.04f, 0.04f, fill) }
            c.drawRoundRect(b[0] + 0.02f, 0.02f, b[2] - 0.02f, b[3], 0.04f, 0.04f, line)
            label(c, name, (b[0] + b[2]) / 2, b[3] / 2 + 0.01f, 0.06f, if (on) Kit.TEXT else Kit.OFF)
        }
        fun pressed(bit: Int) = pad.buttons shr bit and 1 == 1
        bar(pad.lt, pad.sticks[4] > 0, "LT"); bar(pad.lb, pressed(com.rayneodex.shizuku.HidPad.LB), "LB")
        bar(pad.rb, pressed(com.rayneodex.shizuku.HidPad.RB), "RB"); bar(pad.rt, pad.sticks[5] > 0, "RT")
        for (k in pad.faces) circle(k.x, k.y, k.r, pressed(k.bit), k.name, 0.08f)
        for (k in pad.small) circle(k.x, k.y, k.r, pressed(k.bit), k.name, 0.06f)
        // croce
        for ((dx, dy) in listOf(0 to -1, 1 to 0, 0 to 1, -1 to 0)) {
            val lit = (dx != 0 && pad.crossX == dx) || (dy != 0 && pad.crossY == dy)
            circle(pad.hatX + dx * 0.1f, pad.hatY + dy * 0.1f, 0.045f, lit, null)
        }
        for (right in listOf(false, true)) {
            val s = pad.stick(right)
            val rest = if (right) pad.restRight else pad.restLeft
            val x = s?.get(0) ?: rest[0]; val y = s?.get(1) ?: rest[1]
            circle(x, y, TouchPad.STICK, false, null)
            circle(s?.get(2)?.coerceIn(x - TouchPad.STICK, x + TouchPad.STICK) ?: x, s?.get(3)?.coerceIn(y - TouchPad.STICK, y + TouchPad.STICK) ?: y, 0.07f, s != null, null)
        }
        val gyro = when (Prefs.padGyro) { 0 -> tr("Giroscopio: spento", "Gyro: off"); 1 -> tr("Giroscopio: con LT", "Gyro: with LT"); else -> tr("Giroscopio: sempre", "Gyro: always") }
        label(c, gyro, pad.w / 2, 0.38f, 0.045f, if (middle >= 0 && middleGyro) Kit.TEXT else Kit.MUTED, 0.42f)
        label(c, tr("Tieni premuto: esci", "Hold: exit"), pad.w / 2, 0.54f, 0.045f, if (middle >= 0 && !middleGyro) Kit.TEXT else Kit.MUTED, 0.42f)
        problem?.let { label(c, tr("Il joypad non parte", "The gamepad does not start"), pad.w / 2, 0.68f, 0.045f, Kit.HOT, 0.42f) }
        c.restore()
    }

    private fun label(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, room: Float = 0.3f) {
        // i caratteri vogliono misure in pixel, non in frazioni
        val k = 1000f
        text.textSize = size * k
        text.color = color
        val wide = text.measureText(s)
        if (wide > room * k) text.textSize *= room * k / wide
        c.save()
        c.translate(x, y)
        c.scale(1 / k, 1 / k)
        c.drawText(s, 0f, -(text.ascent() + text.descent()) / 2, text)
        c.restore()
    }
}
