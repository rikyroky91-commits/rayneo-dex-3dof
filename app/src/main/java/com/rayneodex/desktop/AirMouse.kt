package com.rayneodex.desktop

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.rayneodex.Prefs
import com.rayneodex.math.OneEuro
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Mouse aereo: il giroscopio del telefono muove il cursore del desktop, come un puntatore laser.
 * Funziona in qualunque modo si tenga il telefono (piatto, dritto, inclinato): la gravità dice dov'è "su",
 * la rotazione attorno alla verticale muove il cursore a destra/sinistra, quella attorno all'asse orizzontale
 * (perpendicolare a dove punta il telefono) lo muove su/giù.
 * Il cursore segue sempre il telefono; con [Prefs.airAlways] spento si muove solo con la "frizione" innestata:
 * pollice appoggiato sullo schermo o tasto volume tenuto.
 *
 * Colpetto sul retro (opzionale): l'accelerometro vede un picco breve verso lo schermo (+Z) → clic sinistro.
 * Un tocco sullo schermo spinge nel verso opposto (-Z) e viene ignorato, come i picchi vicini a tocchi o tasti.
 */
object AirMouse : SensorEventListener {
    private const val RAD2DEG = 57.29578f
    private const val DEAD_ZONE = 0.7f // gradi/s: sotto non si muove (tremolio della mano)

    private val main = Handler(Looper.getMainLooper())
    private var sm: SensorManager? = null
    @Volatile var running = false
        private set

    /** In pausa (es. mentre la tastiera a schermo è aperta: evita movimenti e falsi colpetti). */
    @Volatile var paused = false
        set(value) {
            field = value
            if (value) {
                touching = false
                buttonHeld = false
                lpReady = false
            }
        }

    /** Pollice sullo schermo. */
    @Volatile var touching = false
    /** Tasto volume tenuto (clic o trascinamento in corso). */
    @Volatile var buttonHeld = false
    /** Due dita sullo schermo (rotella, ricentra): cursore fermo. */
    @Volatile var twoFingers = false
    /** Mentre si trascina si continua anche a tastiera aperta: selezionando in un campo di testo il puntatore si bloccava. */
    val engaged get() = (!paused || InputSender.dragging) && (buttonHeld || touching || (Prefs.airAlways && !twoFingers))

    @Volatile var rateHz = 0f
        private set

    private val up = floatArrayOf(0f, 0f, 1f)
    private var lastTs = 0L
    private var countTs = 0L
    private var count = 0
    private val fYaw = OneEuro(minCutoff = 1.5f, beta = 0.02f)
    private val fPitch = OneEuro(minCutoff = 1.5f, beta = 0.02f)
    private var wasEngaged = false

    // tutti i clock di confronto usano SystemClock.elapsedRealtimeNanos() per coerenza tra sensori e UI
    @Volatile private var freezeUntilNs = 0L

    // colpetto sul retro
    private val lowPass = FloatArray(3)
    private var lpReady = false
    private var tapQuietUntilNs = 0L
    @Volatile private var lastInputNs = 0L
    @Volatile var backTaps = 0
        private set
    /** Per la vibrazione di conferma (invocato sempre sul thread principale). */
    @Volatile var onBackTap: (() -> Unit)? = null
    // posizioni recenti del cursore, per annullare lo scatto dovuto al colpetto
    private val histT = LongArray(64)
    private val histX = FloatArray(64)
    private val histS = arrayOfNulls<DesktopSession.Screen>(64)
    private val histY = FloatArray(64)
    private var histN = 0

    fun freeze(ms: Long) {
        freezeUntilNs = SystemClock.elapsedRealtimeNanos() + ms * 1_000_000L
    }

    /** Tocchi e tasti: per non scambiarli per un colpetto sul retro. */
    fun noteInput() {
        lastInputNs = SystemClock.elapsedRealtimeNanos()
    }

    fun start(context: Context) {
        if (running) return
        val m = context.getSystemService(SensorManager::class.java) ?: return
        val gyro = m.getDefaultSensor(Sensor.TYPE_GYROSCOPE) ?: return
        sm = m
        m.registerListener(this, gyro, 5000) // ~200 Hz
        m.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let { m.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            // ~400 Hz (serve HIGH_SAMPLING_RATE_SENSORS); se il sistema rifiuta, 200 Hz
            try {
                m.registerListener(this, it, 2500)
            } catch (_: SecurityException) {
                m.registerListener(this, it, 5000)
            }
        }
        lpReady = false
        histN = 0
        lastTs = 0L
        countTs = 0L
        count = 0
        running = true
    }

    fun stop() {
        if (!running) return
        sm?.unregisterListener(this)
        sm = null
        running = false
        touching = false
        buttonHeld = false
        twoFingers = false
        rateHz = 0f
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onSensorChanged(e: SensorEvent) {
        when (e.sensor.type) {
            Sensor.TYPE_GRAVITY -> {
                val n = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2])
                if (n > 1f) for (i in 0..2) up[i] = e.values[i] / n
            }
            Sensor.TYPE_GYROSCOPE -> onGyro(e)
            Sensor.TYPE_ACCELEROMETER -> onAccel(e)
        }
    }

    private fun onAccel(e: SensorEvent) {
        if (paused) return
        val nowNs = SystemClock.elapsedRealtimeNanos()
        if (!lpReady) {
            for (i in 0..2) lowPass[i] = e.values[i]
            lpReady = true
            return
        }
        // passa-alto: tolta la parte lenta (gravità e movimenti della mano) resta lo scatto
        val hx = e.values[0] - lowPass[0]
        val hy = e.values[1] - lowPass[1]
        val hz = e.values[2] - lowPass[2]
        for (i in 0..2) lowPass[i] += 0.04f * (e.values[i] - lowPass[i])

        val level = Prefs.backTapLevel
        if (level <= 0 || nowNs < tapQuietUntilNs) return
        val thr = when (level) { 1 -> 3.5f; 2 -> 5.5f; else -> 8f }
        val az = abs(hz)
        if (az < thr || abs(hx) > 0.7f * az || abs(hy) > 0.7f * az) return
        // dopo il primo picco ignora il rimbalzo
        tapQuietUntilNs = nowNs + 300_000_000L
        if (hz < 0) return // spinta dal lato dello schermo: è un tocco, non un colpetto sul retro
        if (abs(nowNs - lastInputNs) < 200_000_000L) return // vicino a un tocco o a un tasto
        backTaps++
        // Congela subito il giroscopio prima di riportare il cursore indietro, evitando corse con onGyro.
        freeze(150)
        restoreBefore(nowNs - 70_000_000L)
        InputSender.click()
        onBackTap?.let { cb -> main.post { cb() } }
    }

    private fun remember(nowNs: Long) {
        val i = histN % histT.size
        histT[i] = nowNs; histX[i] = Cursor.x; histY[i] = Cursor.y; histS[i] = DesktopSession.active
        histN++
    }

    /** Rimette il cursore dov'era prima dello scatto. */
    private fun restoreBefore(t: Long) {
        val n = minOf(histN, histT.size)
        var best = -1
        for (k in 0 until n) {
            val i = (histN - 1 - k) % histT.size
            if (histT[i] <= t) { best = i; break }
        }
        if (best < 0) return
        // l'ultima posizione prima dello scatto è anche quella attuale se il cursore non si muoveva
        if (t - histT[best] > 1_000_000_000L && histN > 0) return
        histS[best]?.let { if (it in DesktopSession.screens) DesktopSession.active = it }
        Cursor.x = histX[best]
        Cursor.y = histY[best]
        InputSender.hover()
    }

    private fun onGyro(e: SensorEvent) {
        val ts = e.timestamp
        // frequenza, per la diagnostica
        count++
        if (countTs == 0L) countTs = ts
        if (ts - countTs >= 1_000_000_000L) {
            rateHz = count * 1e9f / (ts - countTs)
            count = 0
            countTs = ts
        }
        val dt = if (lastTs == 0L) 0f else ((ts - lastTs) / 1e9f).coerceIn(0f, 0.05f)
        lastTs = ts

        val engagedNow = engaged
        if (!engagedNow) {
            if (wasEngaged) {
                fYaw.reset(); fPitch.reset()
            }
            wasEngaged = false
            return
        }
        wasEngaged = true
        if (dt <= 0f) return

        val wx = e.values[0] * RAD2DEG
        val wy = e.values[1] * RAD2DEG
        val wz = e.values[2] * RAD2DEG
        val ux = up[0]; val uy = up[1]; val uz = up[2]

        // rotazione attorno alla verticale = destra/sinistra
        val yaw = wx * ux + wy * uy + wz * uz

        // dove punta il telefono, in orizzontale: il lato alto (+Y) o il dorso (-Z), quello più orizzontale
        val yDotU = uy
        var fx = -yDotU * ux; var fy = 1f - yDotU * uy; var fz = -yDotU * uz
        val zDotU = -uz
        val gx = -zDotU * ux; val gy = -zDotU * uy; val gz = -1f - zDotU * uz
        if (gx * gx + gy * gy + gz * gz > fx * fx + fy * fy + fz * fz) {
            fx = gx; fy = gy; fz = gz
        }
        // asse orizzontale a destra = avanti × su
        var rx = fy * uz - fz * uy
        var ry = fz * ux - fx * uz
        var rz = fx * uy - fy * ux
        val rn = sqrt(rx * rx + ry * ry + rz * rz)
        if (rn < 1e-3f) return
        rx /= rn; ry /= rn; rz /= rn
        // rotazione attorno all'asse destro = su/giù
        val pitch = wx * rx + wy * ry + wz * rz

        val sYaw = deadZone(fYaw.filter(yaw, dt))
        val sPitch = deadZone(fPitch.filter(pitch, dt))
        if (sYaw == 0f && sPitch == 0f) return
        val nowNs = SystemClock.elapsedRealtimeNanos()
        if (nowNs < freezeUntilNs) return
        remember(nowNs)

        // accelerazione del puntatore: lento = preciso, veloce = attraversa lo schermo
        val speed = hypot(sYaw, sPitch)
        val mult = 0.55f + min(1f, speed / 90f)
        val gain = Prefs.airGain * mult * dt
        Cursor.moveBy(-sYaw * gain, -sPitch * gain)
        InputSender.hover()
    }

    private fun deadZone(v: Float): Float {
        val a = abs(v) - DEAD_ZONE
        return if (a <= 0f) 0f else if (v > 0) a else -a
    }
}
