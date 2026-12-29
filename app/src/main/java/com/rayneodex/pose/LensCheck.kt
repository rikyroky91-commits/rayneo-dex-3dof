package com.rayneodex.pose

import android.annotation.SuppressLint
import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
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
import android.view.Surface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/**
 * Quanto è larga davvero l'immagine del grandangolo quando la camera lavora anche con l'obiettivo normale: alcuni telefoni la ritagliano alla vista
 * dell'altro. Si confrontano le due immagini della stessa scena, rimpicciolite, cercando la scala a cui combaciano. Le immagini restano in memoria.
 * `CLASSPATH=<apk> app_process / com.rayneodex.pose.WideEye misura`, come shell, con la camera libera.
 */
internal object LensCheck {
    /** Immagine in grigi [w]x[h]. */
    class Gray(val w: Int, val h: Int, val v: FloatArray) {
        fun at(x: Float, y: Float): Float {
            if (x < 0 || y < 0 || x > w - 1.001f || y > h - 1.001f) return Float.NaN
            val i = x.toInt(); val j = y.toInt(); val a = x - i; val b = y - j
            return (v[j * w + i] * (1 - a) + v[j * w + i + 1] * a) * (1 - b) + (v[(j + 1) * w + i] * (1 - a) + v[(j + 1) * w + i + 1] * a) * b
        }
    }

    /** Scala a cui [wide] combacia con [main] (1 = stessa vista, 0,6 = la scena nel grandangolo è al 60%) e quanto combacia, da -1 a 1. */
    fun scale(main: Gray, wide: Gray): Pair<Float, Float> {
        var best = 0f to -1f
        var s = 0.45f
        while (s < 1.12f) {
            for (dy in -8..8 step 2) for (dx in -8..8 step 2) {
                var n = 0; var a = 0f; var b = 0f; var aa = 0f; var bb = 0f; var ab = 0f
                for (j in 4 until main.h - 4 step 2) for (i in 4 until main.w - 4 step 2) {
                    val q = wide.at(wide.w / 2f + (i - main.w / 2f) * s + dx, wide.h / 2f + (j - main.h / 2f) * s + dy)
                    if (q.isNaN()) continue
                    val p = main.v[j * main.w + i]
                    n++; a += p; b += q; aa += p * p; bb += q * q; ab += p * q
                }
                if (n < 200) continue
                val d = sqrt((aa - a * a / n) * (bb - b * b / n))
                val r = if (d < 1f) -1f else (ab - a * b / n) / d
                if (r > best.second) best = s to r
            }
            s += 0.02f
        }
        return best
    }

    private class Eye(val w: Int, val h: Int, on: Handler) {
        val reader: ImageReader = ImageReader.newInstance(w, h, ImageFormat.YUV_420_888, 3)
        @Volatile var last: Gray? = null
        @Volatile var count = 0
        init {
            reader.setOnImageAvailableListener({ r ->
                r.acquireLatestImage()?.use { img ->
                    count++
                    val p = img.planes[0]; val k = w / 160
                    val g = FloatArray(160 * 120)
                    for (j in 0 until 120) for (i in 0 until 160) {
                        var sum = 0
                        for (y in 0 until k) for (x in 0 until k) sum += p.buffer.get((j * k + y) * p.rowStride + (i * k + x) * p.pixelStride).toInt() and 255
                        g[j * 160 + i] = sum.toFloat() / (k * k)
                    }
                    last = Gray(160, 120, g)
                }
            }, on)
        }
    }

    /** CameraManager per il processo shell, che ha il permesso della camera ma a nome del suo pacchetto. */
    @SuppressLint("PrivateApi", "BlockedPrivateApi", "SoonBlockedPrivateApi", "DiscouragedPrivateApi")
    private fun manager(): CameraManager {
        org.lsposed.hiddenapibypass.HiddenApiBypass.addHiddenApiExemptions("")
        @Suppress("DEPRECATION")
        android.os.Looper.prepareMainLooper()
        val at = Class.forName("android.app.ActivityThread")
        val system = at.getMethod("getSystemContext").invoke(at.getMethod("systemMain").invoke(null)) as Context
        val shell = "com.android.shell"
        val me = object : ContextWrapper(system) {
            override fun getPackageName() = shell
            override fun getOpPackageName() = shell
            override fun getAttributionSource() = AttributionSource.Builder(android.os.Process.myUid()).setPackageName(shell).build()
            override fun getApplicationContext(): Context = this
        }
        return CameraManager::class.java.getDeclaredConstructor(Context::class.java).apply { isAccessible = true }.newInstance(me)
    }

    @SuppressLint("MissingPermission")
    fun run() {
        try {
            val cm = manager()
            val id = "0"
            val lens = checkNotNull(WideEye.find(cm, id)) { "niente grandangolo" }
            val full = cm.getCameraCharacteristics(lens.id).get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)!!
            val normal = cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION)!![0] /
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)!!.width()
            println("se la vista è intera la scala è ${lens.focal / normal}, se è ritagliata 1")
            val h = Handler(HandlerThread("misura").apply { start() }.looper)
            val main = Eye(640, 480, h)
            val wide = Eye(960, 720, h)
            // come ARCore: una texture, l'immagine piccola e la nostra
            val tex = SurfaceTexture(false).apply { setDefaultBufferSize(1920, 1080) }
            val screen = Surface(tex)
            var device: CameraDevice? = null
            val open = CountDownLatch(1)
            cm.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) { device = d; open.countDown() }
                override fun onDisconnected(d: CameraDevice) { println("camera presa da un'altra app"); d.close(); open.countDown() }
                override fun onError(d: CameraDevice, error: Int) { println("errore della camera $error"); d.close(); open.countDown() }
            }, h)
            open.await(4, TimeUnit.SECONDS)
            val d = checkNotNull(device) { "camera non aperta" }
            try {
                var session: CameraCaptureSession? = null
                val ready = CountDownLatch(1)
                d.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(
                    OutputConfiguration(main.reader.surface), OutputConfiguration(wide.reader.surface).apply { setPhysicalCameraId(lens.id) },
                ), { h.post(it) }, object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) { session = s; ready.countDown() }
                    override fun onConfigureFailed(s: CameraCaptureSession) { println("uscite rifiutate"); ready.countDown() }
                }))
                ready.await(4, TimeUnit.SECONDS)
                val s = checkNotNull(session) { "sessione non aperta" }
                fun look(name: String, own: Boolean, set: CaptureRequest.Builder.() -> Unit) = try {
                    val r = (if (own) d.createCaptureRequest(CameraDevice.TEMPLATE_RECORD, setOf(lens.id)) else d.createCaptureRequest(CameraDevice.TEMPLATE_RECORD))
                    r.addTarget(main.reader.surface); r.addTarget(wide.reader.surface); r.set()
                    var got: TotalCaptureResult? = null
                    s.setRepeatingRequest(r.build(), object : CameraCaptureSession.CaptureCallback() {
                        override fun onCaptureCompleted(x: CameraCaptureSession, q: CaptureRequest, t: TotalCaptureResult) { got = t }
                    }, h)
                    Thread.sleep(1_500)
                    val m0 = main.count; val w0 = wide.count
                    Thread.sleep(1_000)
                    val a = main.last; val b = wide.last
                    val fit = if (a != null && b != null) scale(a, b) else null
                    val phys = got?.physicalCameraTotalResults?.get(lens.id)
                    println("$name: scala ${fit?.first}, combacia ${fit?.second}; immagini al secondo ${main.count - m0} e ${wide.count - w0}; " +
                        "ritaglio normale ${got?.get(CaptureResult.SCALER_CROP_REGION)} zoom ${got?.get(CaptureResult.CONTROL_ZOOM_RATIO)}, " +
                        "grandangolo ${phys?.get(CaptureResult.SCALER_CROP_REGION)} zoom ${phys?.get(CaptureResult.CONTROL_ZOOM_RATIO)}")
                } catch (t: Throwable) { println("$name: $t") }
                look("come ora", false) {}
                look("ritaglio intero al grandangolo", true) { setPhysicalCameraKey(CaptureRequest.SCALER_CROP_REGION, full, lens.id) }
                look("zoom 1 e ritaglio intero al grandangolo", true) {
                    setPhysicalCameraKey(CaptureRequest.CONTROL_ZOOM_RATIO, 1f, lens.id); setPhysicalCameraKey(CaptureRequest.SCALER_CROP_REGION, full, lens.id)
                }
                look("di nuovo come ora", false) {}
                look("zoom 0,6 a tutta la camera", false) { set(CaptureRequest.CONTROL_ZOOM_RATIO, 0.6f) }
            } finally {
                d.close()
                screen.release(); tex.release()
            }
        } catch (t: Throwable) {
            t.printStackTrace(System.out)
        }
        System.out.flush()
        Runtime.getRuntime().halt(0)
    }
}
