package com.rayneodex.pose

import android.annotation.SuppressLint
import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.graphics.ImageFormat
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/**
 * Quanto è larga davvero l'immagine del grandangolo quando la camera lavora anche con l'obiettivo normale: alcuni telefoni la ritagliano alla vista
 * dell'altro. Si confrontano le due immagini della stessa scena, rimpicciolite, cercando la scala a cui combaciano. Le immagini restano in memoria.
 * `CLASSPATH=<apk> app_process / com.rayneodex.pose.WideEye misura riavvio-accettato`, come shell, con la camera libera.
 * **Può riavviare il telefono**: è successo il 2026-12-29 su un S26 Plus, non si sa con quale combinazione. Mai senza chiederlo.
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

    /** Un'uscita della camera: tiene solo l'ultima immagine, a 160x120, e l'ora dello scatto. [lens] = obiettivo fisico, null = decide la camera. */
    private class Eye(val name: String, w: Int, h: Int, val lens: String?, on: Handler, format: Int = ImageFormat.YUV_420_888) {
        val reader: ImageReader = ImageReader.newInstance(w, h, format, 3)
        val out get() = OutputConfiguration(reader.surface).apply { lens?.let { setPhysicalCameraId(it) } }
        @Volatile var last: Gray? = null
        @Volatile var count = 0
        @Volatile var at = 0L
        init {
            reader.setOnImageAvailableListener({ r ->
                r.acquireLatestImage()?.use { img ->
                    count++; at = img.timestamp
                    if (format == ImageFormat.PRIVATE) return@use
                    // il sensore grezzo ha 2 byte per punto e un colore ogni due: passi pari
                    val raw = format == ImageFormat.RAW_SENSOR
                    val p = img.planes[0]; val kx = w / 160f; val ky = h / 120f; val n = if (raw) 4 else kx.toInt(); val step = if (raw) 2 else 1
                    val g = FloatArray(160 * 120)
                    for (j in 0 until 120) for (i in 0 until 160) {
                        var sum = 0
                        val x0 = (i * kx).toInt() and -2; val y0 = (j * ky).toInt() and -2
                        for (y in 0 until n) for (x in 0 until n) {
                            val o = (y0 + y * step) * p.rowStride + (x0 + x * step) * p.pixelStride
                            sum += p.buffer.get(o).toInt() and 255
                            if (raw) sum += (p.buffer.get(o + 1).toInt() and 255) shl 8
                        }
                        g[j * 160 + i] = sum.toFloat() / (n * n)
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
            val normal = cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION)!![0] /
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)!!.width()
            println("vista intera del grandangolo = scala ${lens.focal / normal}, vista dell'obiettivo normale = 1")
            val h = Handler(HandlerThread("misura").apply { start() }.looper)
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
                // tutto si confronta con la prima immagine dell'obiettivo normale: il telefono deve stare fermo
                var first: Gray? = null
                fun look(name: String, zoom: Float, vararg eyes: Eye) {
                    try {
                        var session: CameraCaptureSession? = null
                        val ready = CountDownLatch(1)
                        d.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, eyes.map { it.out }, { h.post(it) },
                            object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(s: CameraCaptureSession) { session = s; ready.countDown() }
                                override fun onConfigureFailed(s: CameraCaptureSession) = ready.countDown()
                            }))
                        ready.await(3, TimeUnit.SECONDS)
                        val s = session ?: return println("$name: uscite rifiutate")
                        val r = d.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
                        for (e in eyes) r.addTarget(e.reader.surface)
                        r.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom)
                        r.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, android.util.Range(30, 30))
                        val times = java.util.concurrent.ConcurrentLinkedQueue<Long>()
                        var got: TotalCaptureResult? = null
                        s.setRepeatingRequest(r.build(), object : CameraCaptureSession.CaptureCallback() {
                            override fun onCaptureCompleted(x: CameraCaptureSession, q: CaptureRequest, t: TotalCaptureResult) {
                                got = t; t.get(CaptureResult.SENSOR_TIMESTAMP)?.let { times.add(it) }
                            }
                        }, h)
                        Thread.sleep(1_100)
                        val n = eyes.map { it.count }
                        Thread.sleep(1_000)
                        val fps = eyes.mapIndexed { i, e -> e.count - n[i] }
                        println("$name: zoom ${got?.get(CaptureResult.CONTROL_ZOOM_RATIO)}, comanda l'obiettivo ${got?.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID)}")
                        Thread.sleep(150) // l'esito dell'ultimo scatto arriva dopo l'immagine
                        eyes.forEachIndexed { i, e ->
                            val seen = e.last; val shot = e.at
                            if (first == null) first = seen
                            val fit = if (seen != null) scale(first!!, seen) else null
                            // ARCore abbina immagini e dati dello scatto con l'ora: dev'essere la stessa
                            val gap = times.minOfOrNull { kotlin.math.abs(it - shot) }
                            println("  ${e.name} (${e.lens ?: "camera"}): ${fps[i]} al secondo, scala ${fit?.first}, combacia ${fit?.second}, ora diversa di ${gap?.div(1000)} us")
                        }
                        s.close()
                    } catch (t: Throwable) { println("$name: $t") }
                }
                val five = cm.getCameraCharacteristics(id).physicalCameraIds.first { p ->
                    p != lens.id && cm.getCameraCharacteristics(p).get(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION)?.get(0) ==
                        cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION)!![0]
                }
                val yuv = Eye("piccola", 640, 480, null, h); val yuv5 = Eye("piccola", 640, 480, five, h)
                val wide = Eye("mani", 960, 720, lens.id, h)
                look("come ora", 1f, yuv, yuv5, wide)
                look("tutto a 0,6", 0.6f, yuv, yuv5, wide)
                look("come con ARCore a 0,6", 0.6f, Eye("grande", 1920, 1080, five, h, ImageFormat.PRIVATE), yuv5, wide)
                look("come con ARCore a 0,6, metà vincolate", 0.6f, Eye("grande", 1920, 1080, five, h, ImageFormat.PRIVATE), yuv, wide)
                val big = cm.getCameraCharacteristics(lens.id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                    ?.getOutputSizes(ImageFormat.RAW_SENSOR)?.maxByOrNull { it.width }
                println("sensore grezzo del grandangolo: $big")
                if (big != null) look("sensore grezzo a zoom 1", 1f, Eye("grande", 1920, 1080, null, h, ImageFormat.PRIVATE), yuv,
                    Eye("grezza", big.width, big.height, lens.id, h, ImageFormat.RAW_SENSOR))
            } finally {
                d.close()
            }
        } catch (t: Throwable) {
            t.printStackTrace(System.out)
        }
        System.out.flush()
        Runtime.getRuntime().halt(0)
    }
}
