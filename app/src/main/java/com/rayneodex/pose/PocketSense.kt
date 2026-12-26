package com.rayneodex.pose

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import com.rayneodex.usb.GlassesImu
import kotlin.math.sqrt

/** I sensori del telefono in tasca, per [PocketWalk]: si accende da «6DoF camminando», senza camera né permessi. */
object PocketSense : SensorEventListener {
    val walk = PocketWalk()
    @Volatile var on = false
        private set
    /** In tasca e fermo, il centro è stato preso. */
    val placed get() = settle.placed
    @Volatile var status = "spento"
        private set
    private var thread: HandlerThread? = null
    private var sensors: SensorManager? = null
    private var ready: (() -> Unit)? = null
    private val settle = PocketSettle()
    private var force = 9.81f
    private var centred = 0
    private var logAt = 0L

    /** [onReady] = il telefono è in tasca e si sta fermi: è il momento di ricentrare. Arriva dal thread dei sensori. */
    @Synchronized
    fun start(c: Context, onReady: () -> Unit) {
        stop()
        val sm = c.applicationContext.getSystemService(SensorManager::class.java) ?: return
        val th = HandlerThread("tasca", android.os.Process.THREAD_PRIORITY_DISPLAY).apply { start() }
        val h = Handler(th.looper)
        thread = th
        sensors = sm
        ready = onReady
        walk.reset()
        centred = GlassesImu.pose.recenters
        val near = sm.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        settle.reset(System.nanoTime(), near != null)
        for (s in listOfNotNull(sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE), sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER))) sm.registerListener(this, s, 10_000, h)
        near?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL, h) }
        status = "metti il telefono in tasca e resta fermo"
        on = true
    }

    @Synchronized
    fun stop() {
        if (!on) return
        on = false
        sensors?.unregisterListener(this)
        sensors = null
        thread?.quitSafely()
        thread = null
        ready = null
        status = "spento"
        if (!FaceCamera.running) GlassesImu.pose.motion.on = false
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onSensorChanged(e: SensorEvent) {
        if (!on) return
        val v = e.values
        when (e.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> force = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
            Sensor.TYPE_PROXIMITY -> settle.near = v[0] < minOf(e.sensor.maximumRange, 5f)
            Sensor.TYPE_GYROSCOPE -> {
                val t = e.timestamp - (SystemClock.elapsedRealtimeNanos() - System.nanoTime())
                val spin = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
                walk.phone(t, spin, force)
                WalkLog.row('t', t, floatArrayOf(spin, force))
                if (settle.done(t, spin)) { WalkLog.event("a posto"); ready?.invoke() }
                follow()
            }
        }
    }

    private fun follow() {
        val g = GlassesImu.pose
        g.motion.on = true // la camera, spegnendosi, lo toglie
        if (!GlassesImu.isStreaming() || !g.calibrated) {
            status = "aspetto i sensori degli occhiali"
            return
        }
        // il ricentro cambia gli assi: si riparte da zero
        if (g.recenters != centred) { centred = g.recenters; WalkLog.event("ricentro"); walk.reset() }
        val now = System.nanoTime()
        val zone = EyePosition.zone()
        WalkLog.zone(zone)
        walk.run(now, g.motion, zone, EyePosition::neckAt)
        status = if (settle.placed) "ti seguo dalla tasca" else "metti il telefono in tasca e resta fermo"
        if (now - logAt > 5_000_000_000L) {
            logAt = now
            Log.i("RayNeoDesk", "6DoF dalla tasca: spostamento cm ${walk.text()}")
        }
    }
}

/** Si parte col telefono in mano: il centro vale quando è in tasca e non si muove più. Solo conti. */
class PocketSettle {
    @Volatile var near = false
    @Volatile var placed = false
        private set
    private var senses = false
    private var start = 0L
    private var since = 0L

    fun reset(t: Long, hasNear: Boolean) {
        near = false; placed = false; senses = hasNear; start = t; since = 0L
    }

    /** Vero una volta sola. */
    fun done(t: Long, spin: Float): Boolean {
        if (placed) return false
        // un taschino largo può non coprire il sensore: dopo un po' basta stare fermi
        val inside = if (senses && near) t - start > 1_500_000_000L else t - start > 8_000_000_000L
        if (!inside || spin > 0.15f) { since = 0L; return false }
        if (since == 0L) since = t
        if (t - since < 1_500_000_000L) return false
        placed = true
        return true
    }
}
