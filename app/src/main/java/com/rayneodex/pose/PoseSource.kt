package com.rayneodex.pose

import com.rayneodex.Prefs
import com.rayneodex.desktop.AirMouse
import com.rayneodex.hands.HandInput
import com.rayneodex.math.Mat3
import com.rayneodex.math.Quat
import com.rayneodex.usb.GlassesImu
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.sqrt

/** Qualcosa che sa dove guarda la testa. */
interface PoseSource {
    /** M = orientamento della testa rispetto al riferimento (righe, 3x3). */
    fun computeHead(nowNanos: Long, out: FloatArray): Boolean
    fun recenter()
}

object PoseHub {
    private const val FOLLOW_RATE = 2.4f // 1/s: velocità con cui lo schermo segue la testa in Smooth Follow

    @Volatile var phone: PhonePose? = null
    /** Occhiali collegati (display o USB): la testa la sanno solo loro, mai il telefono. */
    @Volatile var glassesPresent = false

    /** Solo per i video dimostrativi: finché c'è, la testa vera non conta. */
    @Volatile var tour: HeadTour? = null

    private val followLock = Any()
    private val followAnchor = Quat()
    private var followInit = false
    private var lastFollowNs = 0L
    private val followMatA = FloatArray(9)
    private val followMatH = FloatArray(9)

    /**
     * «Lo schermo mi segue», ma non mentre si usano le mani o il 6DoF: tutti e due hanno senso solo con gli schermi fermi
     * nello spazio. Con lo schermo che seguiva la testa la mira delle mani scappava e il 6DoF era azzerato (2026-12-22).
     */
    val follows get() = Prefs.smoothFollow && !Prefs.inRoom && !HandInput.enabled && !com.rayneodex.desktop.PadMouse.on && !(Prefs.seatLevel > 0 && FaceCamera.following) && !PocketSense.on

    fun active(): PoseSource? {
        val g = GlassesImu.pose
        if (GlassesImu.isStreaming() && g.calibrated) return g
        // Col telefono in mano come mouse lo schermo non deve seguirlo: i due movimenti si annullerebbero.
        if (glassesPresent || AirMouse.running) return null
        val p = phone
        if (Prefs.phoneFallback && p != null && p.running) return p
        return null
    }

    fun sourceName(): String = when (active()) {
        null -> "nessuno (schermo fisso)"
        GlassesImu.pose -> "occhiali"
        else -> "sensori del telefono"
    }

    fun computeHead(nowNanos: Long, out: FloatArray, advanceFollow: Boolean = true): Boolean {
        tour?.let { if (it.head(nowNanos, out)) return true else tour = null }
        val ok = active()?.computeHead(nowNanos, out) ?: false
        if (!ok) {
            if (advanceFollow) resetFollow()
            return false
        }
        if (follows) {
            applySmoothFollow(nowNanos, out, advanceFollow)
        } else if (advanceFollow && followInit) {
            resetFollow()
        }
        if (Prefs.lockRoll) {
            removeRoll(out)
        }
        return true
    }

    fun recenter() {
        HandInput.beforeRecenter()
        resetFollow()
        GlassesImu.pose.recenter()
        phone?.recenter()
        FaceCamera.recenter()
    }

    private fun resetFollow() {
        synchronized(followLock) {
            followInit = false
            lastFollowNs = 0L
            followAnchor.w = 1f; followAnchor.x = 0f; followAnchor.y = 0f; followAnchor.z = 0f
        }
    }

    private fun applySmoothFollow(nowNanos: Long, m: FloatArray, advance: Boolean) {
        synchronized(followLock) {
            val qHead = Quat.fromMatrix(m)
            if (advance) {
                if (!followInit) {
                    followAnchor.set(qHead)
                    followInit = true
                    lastFollowNs = nowNanos
                } else {
                    val dt = ((nowNanos - lastFollowNs) / 1e9f).coerceIn(0f, 0.1f)
                    lastFollowNs = nowNanos
                    val alpha = 1f - exp(-dt * FOLLOW_RATE)
                    followAnchor.set(Quat.slerp(followAnchor, qHead, alpha))
                }
            }
            if (!followInit) return
            // M_rel = M_anchor^T * M_head
            System.arraycopy(m, 0, followMatH, 0, 9)
            followAnchor.toMatrix(followMatA)
            Mat3.mulAtB(followMatA, followMatH, m)
        }
    }

    /** Elimina il rollio mantenendo la direzione dello sguardo orizzontale rispetto al mondo. */
    private fun removeRoll(m: FloatArray) {
        val bx = m[2]; val by = m[5]; val bz = m[8] // back = -forward
        if (abs(by) > 0.985f) return // vicino allo zenit/nadir: evita rotazione brusca
        // right = forward × upWorld = (-bx, -by, -bz) × (0, 1, 0) = (bz, 0, -bx)
        var rx = bz; var ry = 0f; var rz = -bx
        val rn = sqrt(rx * rx + rz * rz)
        if (rn < 1e-4f) return
        rx /= rn; rz /= rn
        // up = back × right
        val ux = by * rz - bz * ry
        val uy = bz * rx - bx * rz
        val uz = bx * ry - by * rx
        m[0] = rx; m[1] = ux; m[2] = bx
        m[3] = ry; m[4] = uy; m[5] = by
        m[6] = rz; m[7] = uz; m[8] = bz
    }

    /** Imbardata, beccheggio e rollio in gradi, per la diagnostica. */
    fun angles(): FloatArray? {
        val m = FloatArray(9)
        if (!computeHead(System.nanoTime(), m, advanceFollow = false)) return null
        // direzione dello sguardo = M * (0,0,-1)
        val fx = -m[2]; val fy = -m[5]; val fz = -m[8]
        val yaw = Math.toDegrees(atan2(fx.toDouble(), (-fz).toDouble())).toFloat()
        val pitch = Math.toDegrees(asin(fy.coerceIn(-1f, 1f).toDouble())).toFloat()
        val roll = Math.toDegrees(atan2(m[3].toDouble(), m[4].toDouble())).toFloat()
        return floatArrayOf(yaw, pitch, roll)
    }
}
