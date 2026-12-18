package com.rayneodex.pose

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.rayneodex.math.Mat3

/**
 * Posa dai sensori del telefono: serve per provare il 3DoF senza occhiali
 * (l'anteprima sul telefono si comporta come una finestra sul desktop virtuale).
 */
class PhonePose(context: Context) : SensorEventListener, PoseSource {
    private val sm = context.getSystemService(SensorManager::class.java)
    @Volatile private var rot: FloatArray? = null
    @Volatile private var ref: FloatArray? = null
    @Volatile private var wantRecenter = true
    @Volatile var running = false
        private set

    fun start() {
        if (running) return
        val sensor = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: return
        sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        wantRecenter = true
        running = true
    }

    fun stop() {
        if (!running) return
        sm.unregisterListener(this)
        running = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        val m = FloatArray(9)
        SensorManager.getRotationMatrixFromVector(m, event.values)
        rot = m
        if (wantRecenter) {
            ref = m
            wantRecenter = false
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun recenter() {
        wantRecenter = true
    }

    override fun computeHead(nowNanos: Long, out: FloatArray): Boolean {
        val r = rot ?: return false
        val r0 = ref ?: return false
        Mat3.mulAtB(r0, r, out)
        return true
    }
}
