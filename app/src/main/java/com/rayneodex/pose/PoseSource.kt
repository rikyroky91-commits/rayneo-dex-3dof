package com.rayneodex.pose

import com.rayneodex.Prefs
import com.rayneodex.usb.GlassesImu
import kotlin.math.asin
import kotlin.math.atan2

/** Qualcosa che sa dove guarda la testa. */
interface PoseSource {
    /** M = orientamento della testa rispetto al riferimento (righe, 3x3). */
    fun computeHead(nowNanos: Long, out: FloatArray): Boolean
    fun recenter()
}

object PoseHub {
    @Volatile var phone: PhonePose? = null

    fun active(): PoseSource? {
        val g = GlassesImu.pose
        if (GlassesImu.isStreaming() && g.calibrated) return g
        val p = phone
        if (Prefs.phoneFallback && p != null && p.running) return p
        return null
    }

    fun sourceName(): String = when (active()) {
        null -> "nessuno (schermo fisso)"
        GlassesImu.pose -> "occhiali"
        else -> "sensori del telefono"
    }

    fun computeHead(nowNanos: Long, out: FloatArray): Boolean =
        active()?.computeHead(nowNanos, out) ?: false

    fun recenter() {
        GlassesImu.pose.recenter()
        phone?.recenter()
    }

    /** Imbardata e beccheggio in gradi, per la diagnostica. */
    fun angles(): FloatArray? {
        val m = FloatArray(9)
        if (!computeHead(System.nanoTime(), m)) return null
        // direzione dello sguardo = M * (0,0,-1)
        val fx = -m[2]; val fy = -m[5]; val fz = -m[8]
        val yaw = Math.toDegrees(atan2(fx.toDouble(), (-fz).toDouble())).toFloat()
        val pitch = Math.toDegrees(asin(fy.coerceIn(-1f, 1f).toDouble())).toFloat()
        val roll = Math.toDegrees(atan2(m[3].toDouble(), m[4].toDouble())).toFloat()
        return floatArrayOf(yaw, pitch, roll)
    }
}
