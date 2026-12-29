package com.rayneodex.pose

import android.app.Activity
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.Image
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import com.google.ar.core.ArCoreApk
import com.google.ar.core.CameraConfig
import com.google.ar.core.CameraConfigFilter
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.UnavailableException
import java.util.EnumSet

/** «Google Play Services per AR» su questo telefono: c'è, manca o non è previsto. */
object ArCore {
    enum class State { READY, MISSING, NO, UNKNOWN }

    fun state(c: Context): State = try {
        val a = ArCoreApk.getInstance().checkAvailability(c.applicationContext)
        when {
            a == ArCoreApk.Availability.SUPPORTED_INSTALLED -> State.READY
            a.isSupported -> State.MISSING
            a.isTransient || a.isUnknown -> State.UNKNOWN
            else -> State.NO
        }
    } catch (t: Throwable) {
        Log.w("RayNeoDesk", "ARCore: $t")
        State.NO
    }

    /**
     * Fa comparire sul telefono la richiesta di Google per installarlo o aggiornarlo: solo dalla schermata dell'app, mai dai comandi negli
     * occhiali. [State.READY] = non serve niente, [State.MISSING] = Google lo sta chiedendo, [State.NO] = non si può, o chi
     * usa il telefono ha detto di no. Con [first] falso non chiede di nuovo: dice com'è andata.
     */
    fun install(a: Activity, first: Boolean): State = try {
        if (ArCoreApk.getInstance().requestInstall(a, first) == ArCoreApk.InstallStatus.INSTALLED) State.READY else State.MISSING
    } catch (t: Throwable) {
        Log.w("RayNeoDesk", "ARCore, installazione: $t")
        State.NO
    }
}

/** Chi sa dov'è il telefono nella stanza: ARCore, o [FakeBody] nelle prove senza telefono. */
interface RoomBody {
    fun start()
    fun stop()
}

/**
 * Dov'è il telefono nella stanza, secondo ARCore: la camera posteriore e i sensori insieme, quindi in metri e senza deriva. La camera è una
 * sola: con le mani accese le immagini per [com.rayneodex.hands.HandTracker] arrivano da qui.
 *
 * ARCore usa l'obiettivo normale, e al petto la mano ci sta solo a metà: nella prova del 2026-12-29 era intera nel 6% delle immagini, e le dita fuori
 * dall'immagine la rete le inventa. Quindi, se il telefono lo permette, le mani si guardano col grandangolo nello stesso momento ([WideEye]).
 *
 * Tutto su un suo thread: `update()` aspetta l'immagine, e chiudere la sessione può richiedere più di un secondo.
 */
class ArBody(context: Context, private val withImages: Boolean, private val on: Handler, private val listen: Listener) : RoomBody {
    interface Listener {
        /** Prima immagine: giro del sensore, focale in pixel dell'immagine, orario di elapsedRealtime o no. Arriva su [on]. */
        fun opened(orientation: Int, focalPx: Float, realtime: Boolean)
        /** [rot] = telefono → mondo (3x3 a righe), [pos] in metri, mondo con Z verso l'alto. Dal thread di ARCore. */
        fun moved(rot: FloatArray, pos: FloatArray, stamp: Long)
        /** Non sa dov'è. Dal thread di ARCore. */
        fun blind(why: String)
        /** Su [on]; l'immagine si chiude da sola. */
        fun image(img: Image, stamp: Long)
        /** Su [on]. Dopo non arriva più niente. */
        fun failed(why: String)
        /** Telefono caldo e camera a 60: riaprendola andrà a 30. Una volta sola, dal thread di ARCore. */
        fun tooFast() {}
    }

    private val app = context.applicationContext
    @Volatile private var alive = true
    @Volatile private var pending = false

    override fun start() {
        owner = this
        stoppedAt = 0L
        Thread({ run() }, "arcore").start()
    }

    override fun stop() {
        if (owner === this && alive) stoppedAt = SystemClock.elapsedRealtime()
        alive = false
    }

    private fun run() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY)
        var gl: OffScreen? = null
        var s: Session? = null
        var eye: WideEye? = null
        try {
            gl = OffScreen()
            if (withImages && !noWide) {
                val both = try { WideEye.open(app, on, ::configure) } catch (t: Throwable) { Log.w(TAG, "grandangolo", t); null }
                if (both != null) {
                    eye = both
                    s = both.session
                    s.setCameraTextureName(gl.texture)
                    val ok = alive && try { both.start { alive }; watch(s, s.cameraConfig, both) } catch (t: Throwable) { Log.w(TAG, "grandangolo", t); false }
                    if (!alive || ok) return
                    // andava e si è fermato: si riapre tutto da capo, di nuovo col grandangolo
                    check(both.seenAt == 0L) { "il grandangolo si è fermato" }
                    both.close()
                    eye = null
                    s.close()
                    s = null
                }
                // non si riprova a ogni apertura: ogni tentativo ferma le mani per qualche secondo
                noWide = true
                Log.w(TAG, "ARCore: niente grandangolo insieme, le mani si guardano con l'obiettivo normale")
            }
            s = Session(app)
            val c = pick(s)
            s.cameraConfig = c
            configure(s, withImages)
            s.setCameraTextureName(gl.texture)
            resume(s)
            Log.i(TAG, "ARCore: camera ${c.cameraId}, ${c.imageSize}, ${c.fpsRange}")
            watch(s, c, null)
        } catch (t: Throwable) {
            Log.w(TAG, "ARCore", t)
            val why = when (t) {
                is CameraNotAvailableException -> "camera presa da un'altra app"
                is UnavailableException -> NOT_READY
                else -> "ARCore si è fermato"
            }
            if (alive) on.post { if (alive) listen.failed(why) }
        } finally {
            // la rete delle mani può star ancora leggendo l'ultima immagine
            var n = 0
            while (pending && n++ < 100) SystemClock.sleep(10)
            try { s?.pause() } catch (_: Throwable) {}
            eye?.close()
            try { s?.close() } catch (_: Throwable) {}
            gl?.close()
            if (owner === this) owner = null
        }
    }

    /** [near] = le mani si guardano con questo obiettivo. */
    private fun configure(s: Session, near: Boolean) = s.configure(Config(s).apply {
        updateMode = Config.UpdateMode.BLOCKING
        // serve solo la posizione: tutto il resto costa calore
        planeFindingMode = Config.PlaneFindingMode.DISABLED
        lightEstimationMode = Config.LightEstimationMode.DISABLED
        depthMode = Config.DepthMode.DISABLED
        instantPlacementMode = Config.InstantPlacementMode.DISABLED
        // fuoco fisso = posizione più precisa; le mani però stanno a 40 cm
        focusMode = if (near) Config.FocusMode.AUTO else Config.FocusMode.FIXED
    })

    /** La camera di prima può metterci un attimo a chiudersi. */
    private fun resume(s: Session) {
        var tries = 0
        while (true) try {
            return s.resume()
        } catch (e: CameraNotAvailableException) {
            if (!alive || ++tries > 6) throw e
            SystemClock.sleep(300)
        }
    }

    private fun pick(s: Session): CameraConfig {
        val f = CameraConfigFilter(s).setFacingDirection(CameraConfig.FacingDirection.BACK)
            .setDepthSensorUsage(EnumSet.of(CameraConfig.DepthSensorUsage.DO_NOT_USE))
        val all = s.getSupportedCameraConfigs(f).ifEmpty { s.supportedCameraConfigs }
        // le mani vanno in fretta: 60 al secondo se si può; per la sola posizione ne bastano 30
        val fps = if (withImages && !com.rayneodex.Heat.hot) 60 else 30
        return all.minWithOrNull(
            compareBy<CameraConfig> { kotlin.math.abs(it.fpsRange.upper - fps) }
                .thenBy { if (it.imageSize.width >= 640) it.imageSize.width * it.imageSize.height else Int.MAX_VALUE }
                .thenBy { it.textureSize.width * it.textureSize.height },
        ) ?: s.cameraConfig
    }

    /** Falso = il grandangolo [eye] non dà (più) immagini: si ricomincia con l'obiettivo normale. */
    private fun watch(s: Session, c: CameraConfig, eye: WideEye?): Boolean {
        val began = SystemClock.elapsedRealtime()
        val m = FloatArray(16)
        val rot = FloatArray(9)
        val pos = FloatArray(3)
        var last = 0L
        var told = false
        var cool = c.fpsRange.upper <= 30
        while (alive) {
            if (eye != null && SystemClock.elapsedRealtime() - maxOf(began, eye.seenAt) > 4_000) return false
            val f = s.update()
            val stamp = f.androidCameraTimestamp
            if (stamp == 0L || stamp == last) {
                SystemClock.sleep(3)
                continue
            }
            last = stamp
            if (!cool && com.rayneodex.Heat.hot) { cool = true; listen.tooFast() }
            val cam = f.camera
            if (!told && (eye == null || eye.seenAt != 0L)) {
                told = true
                val ch = app.getSystemService(CameraManager::class.java).getCameraCharacteristics(c.cameraId)
                val turn = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
                val real = ch.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE) == CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME
                val focal = eye?.focal ?: cam.imageIntrinsics.focalLength[0]
                on.post { if (alive) { listen.opened(turn, focal, real); eye?.ready = { img -> if (alive) listen.image(img, img.timestamp) } } }
            }
            if (cam.trackingState == TrackingState.TRACKING) {
                f.androidSensorPose.toMatrix(m, 0)
                toZUp(m, rot, pos)
                listen.moved(rot, pos, stamp)
            } else listen.blind(when (cam.trackingFailureReason) {
                TrackingFailureReason.INSUFFICIENT_LIGHT -> "troppo buio per capire dove sei"
                TrackingFailureReason.EXCESSIVE_MOTION -> "movimento troppo veloce per la camera"
                TrackingFailureReason.INSUFFICIENT_FEATURES -> "la camera è coperta o vede solo una parete vuota"
                TrackingFailureReason.CAMERA_UNAVAILABLE -> "camera presa da un'altra app"
                else -> "guardo la stanza, muoviti un po'"
            })
            if (withImages && eye == null && !pending) {
                val img = try { f.acquireCameraImage() } catch (_: Exception) { null } ?: continue
                pending = true
                val sent = on.post {
                    try { if (alive) listen.image(img, stamp) } finally { img.close(); pending = false }
                }
                if (!sent) { img.close(); pending = false }
            }
        }
        return true
    }

    /** ARCore vuole un contesto OpenGL per dare l'immagine: uno minuscolo, che non disegna niente. */
    private class OffScreen {
        private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        private val context: android.opengl.EGLContext
        private val surface: android.opengl.EGLSurface
        val texture: Int

        init {
            val v = IntArray(2)
            check(EGL14.eglInitialize(display, v, 0, v, 1)) { "EGL" }
            val configs = arrayOfNulls<EGLConfig>(1)
            val n = IntArray(1)
            EGL14.eglChooseConfig(display, intArrayOf(
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_NONE,
            ), 0, configs, 0, 1, n, 0)
            check(n[0] > 0) { "EGL" }
            context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            surface = EGL14.eglCreatePbufferSurface(display, configs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "EGL ${EGL14.eglGetError()}" }
            GLES20.glGenTextures(1, v, 0)
            texture = v[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
            for (p in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p, GLES20.GL_LINEAR)
        }

        fun close() {
            // il display EGL è lo stesso degli altri disegni dell'app: eglTerminate li chiuderebbe tutti
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, context)
            EGL14.eglReleaseThread()
        }
    }

    companion object {
        private const val TAG = "RayNeoDesk"
        const val NOT_READY = "installa «Google Play Services per AR» dal telefono"

        /** Questo telefono non dà il grandangolo insieme ad ARCore (fino al prossimo avvio dell'app). */
        @Volatile private var noWide = false

        @Volatile private var owner: ArBody? = null
        @Volatile private var stoppedAt = 0L
        /**
         * Una sessione è aperta o si sta ancora chiudendo: la camera non è libera. Se la chiusura si pianta non si aspetta per sempre: al
         * peggio la prossima apertura fallisce e si riprova.
         */
        val busy get() = owner != null && (stoppedAt == 0L || SystemClock.elapsedRealtime() - stoppedAt < 15_000)

        /** Matrice di ARCore (4x4 a colonne, Y verso l'alto) → [rot] a righe e [pos], con Z verso l'alto come i sensori del telefono. */
        fun toZUp(m: FloatArray, rot: FloatArray, pos: FloatArray) {
            for (c in 0..2) {
                rot[c] = m[c * 4]
                rot[3 + c] = -m[c * 4 + 2]
                rot[6 + c] = m[c * 4 + 1]
            }
            pos[0] = m[12]; pos[1] = -m[14]; pos[2] = m[13]
        }
    }
}
