package com.rayneodex.pose

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.util.Range
import com.rayneodex.hands.HandInput
import com.rayneodex.hands.HandTracker
import kotlin.math.cos
import kotlin.math.sin

/**
 * Camera frontale del telefono, per il 6DoF da seduti e per le mani. Il viso lo trova la camera stessa (statistiche di
 * Camera2) e l'app riceve solo un rettangolo; le immagini si leggono soltanto con le mani accese ([HandTracker]), sul
 * telefono, senza salvarle né mandarle.
 */
object FaceCamera : SensorEventListener {
    private const val TAG = "RayNeoDesk"
    /** Larghezza media del rettangolo di un viso, metri. Se è sbagliata cambia solo quanto è ampio il movimento. */
    private const val FACE_WIDTH = 0.155f
    private const val RING = 64

    val tracker = SeatTracker()
    @Volatile var running = false
        private set
    /** Accesa anche per il 6DoF, non solo per le mani. */
    val following get() = running && forSeat
    @Volatile var status = "spenta"
        private set
    /** Quota di fotogrammi col viso, negli ultimi secondi. */
    @Volatile var seen = 0f
        private set
    @Volatile var distance = 0f
        private set

    private var hands = false
    @Volatile private var forSeat = false
    private var handNet: HandTracker? = null
    /** Dopo un errore non si riprova subito. */
    private var retryAt = 0L
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var sensors: SensorManager? = null
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var focalPx = 0f
    private var cx = 0f
    private var cy = 0f
    private var orientation = 270
    private var realtime = false

    // rotazione del telefono negli ultimi istanti: il fotogramma arriva in ritardo
    private val rotT = LongArray(RING)
    private val rot = Array(RING) { FloatArray(9) }
    private var rotN = 0
    private val neck = FloatArray(3)

    fun allowed(c: Context) = c.checkSelfPermission(android.Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    @Synchronized
    fun start(context: Context, seat: Boolean, withHands: Boolean) {
        if (running && (withHands != hands || seat != forSeat)) stop()
        hands = withHands
        forSeat = seat
        if (running || SystemClock.elapsedRealtime() < retryAt || !allowed(context)) return
        val cm = context.getSystemService(CameraManager::class.java) ?: return
        val sm = context.getSystemService(SensorManager::class.java) ?: return
        val th = HandlerThread("viso").apply { start() }
        val h = Handler(th.looper)
        thread = th
        handler = h
        running = true
        seen = 0f
        rotN = 0
        tracker.reset()
        try {
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
            } ?: return fail("camera frontale assente")
            val ch = cm.getCameraCharacteristics(id)
            val mode = ch.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES)?.maxOrNull() ?: 0
            // per le mani il viso serve solo ad affinare la mira
            if (mode == 0 && !withHands) return fail("questa camera non riconosce i visi")
            val active = ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)!!
            val size = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)!!
            val focal = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)!!.first()
            focalPx = focal / size.width * active.width()
            cx = active.exactCenterX()
            cy = active.exactCenterY()
            orientation = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270
            realtime = ch.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE) == CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME
            val fps = ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                ?.filter { it.upper == 30 }?.minByOrNull { it.lower } ?: Range(15, 30)
            val out = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)!!.getOutputSizes(ImageFormat.YUV_420_888)
                .filter { it.width >= (if (withHands) 640 else 320) }.minByOrNull { it.width * it.height }!!
            // la camera vuole una destinazione: i fotogrammi si buttano senza leggerli
            val r = ImageReader.newInstance(out.width, out.height, ImageFormat.YUV_420_888, 3)
            if (withHands) {
                // l'immagine è il ritaglio centrale del sensore, rimpicciolito
                val shrink = minOf(active.width().toFloat() / out.width, active.height().toFloat() / out.height)
                handNet = HandTracker(context.applicationContext, orientation, focalPx / shrink)
            }
            r.setOnImageAvailableListener({ from ->
                try {
                    from.acquireLatestImage()?.use { img -> handNet?.frame(img, toNano(img.timestamp)) }
                } catch (t: Throwable) {
                    Log.w(TAG, "immagine della camera: $t")
                }
            }, h)
            reader = r
            sensors = sm
            sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)?.let { sm.registerListener(this, it, 10_000, h) }
                ?: return fail("sensore di rotazione assente")
            status = "apertura"
            cm.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) {
                    if (!running || handler !== h) { d.close(); return }
                    camera = d
                    open(d, r, h, mode, fps)
                }

                override fun onDisconnected(d: CameraDevice) {
                    d.close()
                    if (handler === h) fail("camera presa da un'altra app")
                }

                override fun onError(d: CameraDevice, error: Int) {
                    d.close()
                    if (handler === h) fail("errore della camera $error")
                }
            }, h)
        } catch (t: Throwable) {
            Log.w(TAG, "camera frontale", t)
            fail("camera: ${t.message}")
        }
    }

    private fun open(d: CameraDevice, r: ImageReader, h: Handler, mode: Int, fps: Range<Int>) {
        try {
            val req = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(r.surface)
                set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, mode)
                set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fps)
            }.build()
            d.createCaptureSession(SessionConfiguration(
                SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(r.surface)), { h.post(it) },
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) {
                        if (!running || handler !== h) return
                        session = s
                        status = "cerco il viso"
                        try {
                            s.setRepeatingRequest(req, results, h)
                        } catch (t: Throwable) {
                            fail("camera: ${t.message}")
                        }
                    }

                    override fun onConfigureFailed(s: CameraCaptureSession) = fail("camera non configurata")
                },
            ))
        } catch (t: Throwable) {
            fail("camera: ${t.message}")
        }
    }

    private val results = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(s: CameraCaptureSession, q: CaptureRequest, r: TotalCaptureResult) {
            val f = r.get(CaptureResult.STATISTICS_FACES)?.maxByOrNull { it.bounds.width() }?.bounds
            seen += ((if (f != null) 1f else 0f) - seen) * 0.02f
            if (f == null || f.width() < 8) {
                if (seen < 0.05f) status = "viso non visto: inclina il telefono verso di te"
                return
            }
            val stamp = r.get(CaptureResult.SENSOR_TIMESTAMP) ?: return
            val t = toNano(stamp)
            val m = rotationAt(t) ?: return
            val sx = (f.exactCenterX() - cx) / focalPx
            val sy = (f.exactCenterY() - cy) / focalPx
            // immagine raddrizzata: si gira in senso orario di [orientation]
            val a = Math.toRadians(orientation.toDouble())
            val ix = (sx * cos(a) - sy * sin(a)).toFloat()
            val iy = (sx * sin(a) + sy * cos(a)).toFloat()
            // con la testa di lato il rettangolo può essere girato rispetto al sensore: conta il lato «orizzontale» del viso
            val w = minOf(f.width(), f.height()) // vale anche col telefono in orizzontale
            val z = focalPx * FACE_WIDTH / w
            distance = z
            status = "viso visto"
            if (hands) HandInput.onEyes(-ix * z, -iy * z, z)
            if (!forSeat) return
            EyePosition.neckAt(t, neck)
            tracker.sample(m, ix, iy, z, t, neck)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onSensorChanged(e: SensorEvent) {
        val i = rotN % RING
        SensorManager.getRotationMatrixFromVector(rot[i], e.values)
        rotT[i] = e.timestamp - (SystemClock.elapsedRealtimeNanos() - System.nanoTime())
        rotN++
        latest = rot[i].copyOf()
    }

    /** Orario della camera → System.nanoTime. */
    private fun toNano(stamp: Long) = if (realtime) stamp - (SystemClock.elapsedRealtimeNanos() - System.nanoTime()) else stamp

    @Volatile private var latest: FloatArray? = null

    /** Rotazione attuale del telefono (telefono → mondo). */
    fun rotation(): FloatArray? = latest

    /** Solo dal thread della camera, lo stesso dei sensori. */
    private fun rotationAt(t: Long): FloatArray? {
        val n = minOf(rotN, RING)
        var best = -1
        for (k in 0 until n) if (best < 0 || kotlin.math.abs(rotT[k] - t) < kotlin.math.abs(rotT[best] - t)) best = k
        return if (best < 0) null else rot[best]
    }

    private fun fail(why: String) {
        stop()
        retryAt = SystemClock.elapsedRealtime() + 10_000
        status = why
        Log.w(TAG, "6DoF da seduti: $why")
    }

    @Synchronized
    fun stop() {
        if (!running) return
        running = false
        status = "spenta"
        sensors?.unregisterListener(this)
        sensors = null
        try { session?.close() } catch (_: Throwable) {}
        try { camera?.close() } catch (_: Throwable) {}
        try { reader?.close() } catch (_: Throwable) {}
        session = null; camera = null; reader = null
        handNet?.let { t ->
            handNet = null
            // sul suo thread: può star leggendo un'immagine
            if (handler?.post { t.close() } != true) t.close()
        }
        handler = null
        thread?.quitSafely()
        thread = null
    }
}
