package com.rayneodex.pose

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.util.Size
import com.google.ar.core.CameraConfig
import com.google.ar.core.CameraConfigFilter
import com.google.ar.core.Session
import java.util.EnumSet
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Due obiettivi insieme: ARCore guarda la stanza con quello normale, le mani si leggono col grandangolo. Stessa camera logica, condivisa con ARCore
 * (`SharedCamera`), con un'uscita in più legata all'obiettivo fisico. Google garantisce solo un'uscita in più dello stesso obiettivo: questa si chiede al
 * telefono e, se dice di no o non arrivano immagini, [ArBody] torna all'obiettivo normale.
 */
internal class WideEye private constructor(
    private val app: Context, private val on: Handler, val session: Session, private val lens: Lens,
) {
    /** Il grandangolo [id] dentro alla camera logica; [focal] = focale divisa per la larghezza dell'immagine. */
    internal class Lens(val id: String, val focal: Float, val sizes: List<Size>)

    private val thread = HandlerThread("grandangolo").apply { start() }
    private val h = Handler(thread.looper)
    private val shut = CountDownLatch(1)
    @Volatile private var device: CameraDevice? = null
    private var reader: ImageReader? = null
    @Volatile private var closed = false
    @Volatile private var why: String? = null

    /** Ultima immagine arrivata (elapsedRealtime), 0 = nessuna. */
    @Volatile var seenAt = 0L
        private set
    /** Focale in pixel delle immagini. */
    @Volatile var focal = 0f
        private set
    /** Chi legge le immagini, su [on]: si chiudono da sole. */
    @Volatile var ready: ((Image) -> Unit)? = null

    /** Apre camera e ARCore. Se non riesce lancia un'eccezione. */
    fun start(alive: () -> Boolean) {
        var tries = 0
        while (true) {
            why = null
            try { begin(alive) } catch (t: android.hardware.camera2.CameraAccessException) { why = t.toString() }
            val bad = why ?: break
            // la camera di prima può metterci un attimo a chiudersi
            check(device == null && alive() && ++tries < 6) { bad }
            SystemClock.sleep(300)
        }
        session.resume()
    }

    @SuppressLint("MissingPermission")
    private fun begin(alive: () -> Boolean) {
        val shared = session.sharedCamera
        val id = session.cameraConfig.cameraId
        val active = CountDownLatch(1)
        app.getSystemService(CameraManager::class.java).openCamera(id, shared.createARDeviceStateCallback(object : CameraDevice.StateCallback() {
            override fun onOpened(d: CameraDevice) {
                device = d
                if (closed) return d.close()
                try { connect(d, active) } catch (t: Throwable) { Log.w(TAG, "grandangolo", t); why = t.toString(); active.countDown() }
            }

            override fun onClosed(d: CameraDevice) = shut.countDown()
            override fun onDisconnected(d: CameraDevice) { why = "camera presa da un'altra app"; d.close(); active.countDown() }
            override fun onError(d: CameraDevice, error: Int) { why = "errore della camera $error"; d.close(); active.countDown() }
        }, h), h)
        val until = SystemClock.elapsedRealtime() + 4_000
        while (!active.await(100, TimeUnit.MILLISECONDS)) check(alive() && SystemClock.elapsedRealtime() < until) { "la camera non risponde" }
    }

    private fun connect(d: CameraDevice, active: CountDownLatch) {
        val shared = session.sharedCamera
        val own = ArrayList(shared.arCoreSurfaces)
        val state = shared.createARSessionStateCallback(object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(s: CameraCaptureSession) {
                try {
                    val req = d.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
                    for (x in own) req.addTarget(x)
                    req.addTarget(reader!!.surface)
                    req.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                    s.setRepeatingRequest(req.build(), null, h)
                } catch (t: Throwable) {
                    why = t.toString()
                    active.countDown()
                }
            }

            // solo da qui ARCore può prendere il comando della camera
            override fun onActive(s: CameraCaptureSession) = active.countDown()
            override fun onConfigureFailed(s: CameraCaptureSession) { why = "uscite rifiutate"; active.countDown() }
        }, h)
        for (size in lens.sizes) {
            val r = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 3)
            val out = own.map { OutputConfiguration(it) } + OutputConfiguration(r.surface).apply { setPhysicalCameraId(lens.id) }
            val c = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, out, { h.post(it) }, state)
            val fits = try { d.isSessionConfigurationSupported(c) } catch (_: UnsupportedOperationException) { true }
            Log.i(TAG, "grandangolo ${lens.id} insieme ad ARCore, $size: ${if (fits) "sì" else "no"}")
            if (!fits) { r.close(); continue }
            focal = lens.focal * size.width
            r.setOnImageAvailableListener({ from ->
                try {
                    from.acquireLatestImage()?.use { img ->
                        seenAt = SystemClock.elapsedRealtime()
                        if (!closed) ready?.invoke(img)
                    }
                } catch (t: Throwable) {
                    if (!closed) Log.w(TAG, "immagine del grandangolo: $t")
                }
            }, on)
            reader = r
            shared.setAppSurfaces(session.cameraConfig.cameraId, listOf(r.surface))
            d.createCaptureSession(c)
            return
        }
        error("il telefono non dà i due obiettivi insieme")
    }

    /** Aspetta che la camera sia libera: la prossima apertura, se no, fallisce. La sessione la chiude [ArBody]. */
    fun close() {
        if (closed) return
        closed = true
        ready = null
        try { session.pause() } catch (_: Throwable) {}
        val d = device
        if (d != null) {
            try { d.close() } catch (_: Throwable) {}
            shut.await(2, TimeUnit.SECONDS)
        }
        // chi legge sta su [on]: si chiude lì, dopo l'ultima immagine
        reader?.let { r -> if (!on.post { r.close() }) r.close() }
        thread.quitSafely()
    }

    companion object {
        private const val TAG = "RayNeoDesk"

        fun open(app: Context, on: Handler, configure: (Session, Boolean) -> Unit): WideEye? {
            val s = Session(app, EnumSet.of(Session.Feature.SHARED_CAMERA))
            var done = false
            try {
                val f = CameraConfigFilter(s).setFacingDirection(CameraConfig.FacingDirection.BACK)
                    .setDepthSensorUsage(EnumSet.of(CameraConfig.DepthSensorUsage.DO_NOT_USE))
                // meno uscite e più piccole chiede ARCore, più è facile che il telefono aggiunga la nostra
                s.cameraConfig = s.getSupportedCameraConfigs(f).filter { it.fpsRange.upper <= 30 }
                    .minByOrNull { it.imageSize.width * it.imageSize.height + it.textureSize.width * it.textureSize.height } ?: s.cameraConfig
                val lens = find(app.getSystemService(CameraManager::class.java), s.cameraConfig.cameraId) ?: return null
                configure(s, false)
                done = true
                return WideEye(app, on, s, lens)
            } finally {
                if (!done) s.close()
            }
        }

        /** L'obiettivo più largo dentro alla camera [logical], se è davvero più largo di quello normale. */
        fun find(cm: CameraManager, logical: String): Lens? {
            val main = cm.getCameraCharacteristics(logical)
            val all = main.physicalCameraIds.mapNotNull { id ->
                val ch = cm.getCameraCharacteristics(id)
                val f = ratio(ch) ?: return@mapNotNull null
                Lens(id, f, sizes(ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(ImageFormat.YUV_420_888).orEmpty().toList()))
            }
            return all.filter { it.sizes.isNotEmpty() }.minByOrNull { it.focal }?.takeIf { it.focal < (ratio(main) ?: return null) * 0.8f }
        }

        private fun ratio(ch: CameraCharacteristics): Float? {
            // quella misurata in fabbrica, se c'è: la nominale sbaglia del 3%
            val real = ch.get(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION)?.firstOrNull() ?: 0f
            val px = ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)?.width() ?: 0
            if (real > 100f && px > 0) return real / px
            val mm = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: return null
            val wide = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.width ?: return null
            return mm / wide
        }

        /** Tutto il sensore (4:3). Nel grandangolo la mano è più piccola: prima un'immagine da circa 1000 punti, poi 640. */
        fun sizes(all: List<Size>): List<Size> {
            val whole = all.filter { kotlin.math.abs(it.width * 3 - it.height * 4) <= 16 && it.width in 640..1300 }
            return listOfNotNull(whole.minByOrNull { kotlin.math.abs(it.width - 1000) }, whole.minByOrNull { it.width }).distinct()
        }

        /**
         * Chiede al telefono se dà i due obiettivi insieme, senza accendere la camera e senza installare niente:
         * `CLASSPATH=<apk> app_process / com.rayneodex.pose.WideEye` come shell, da Android 15.
         */
        @SuppressLint("PrivateApi", "NewApi")
        @JvmStatic
        fun main(args: Array<String>) {
            if (args.firstOrNull() == "misura") {
                // il 2026-12-29 un S26 Plus si è riavviato appena partita questa misura
                if (args.getOrNull(1) != "riavvio-accettato") return println("può riavviare il telefono: serve il sì di chi lo usa")
                return LensCheck.run()
            }
            try {
                org.lsposed.hiddenapibypass.HiddenApiBypass.addHiddenApiExemptions("")
                @Suppress("DEPRECATION")
                android.os.Looper.prepareMainLooper()
                val at = Class.forName("android.app.ActivityThread")
                val system = at.getMethod("getSystemContext").invoke(at.getMethod("systemMain").invoke(null)) as Context
                val cm = system.createPackageContext("com.android.shell", 0).getSystemService(CameraManager::class.java)
                for (id in cm.cameraIdList) {
                    val lens = find(cm, id) ?: continue
                    println("camera $id: grandangolo ${lens.id}, vista ${0.5f / lens.focal} x ${0.375f / lens.focal}, immagini ${lens.sizes}")
                    println("  si può chiedere: ${cm.isCameraDeviceSetupSupported(id)}")
                    if (!cm.isCameraDeviceSetupSupported(id)) continue
                    val ask = cm.getCameraDeviceSetup(id)
                    for (tex in listOf(Size(640, 480), Size(1280, 720), Size(1920, 1080))) for (size in lens.sizes) {
                        val out = listOf(
                            OutputConfiguration(tex, SurfaceTexture::class.java),
                            OutputConfiguration(ImageFormat.YUV_420_888, Size(640, 480)),
                            OutputConfiguration(ImageFormat.YUV_420_888, size).apply { setPhysicalCameraId(lens.id) },
                        )
                        val r = try { ask.isSessionConfigurationSupported(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, out)).toString() } catch (t: Throwable) { t.toString() }
                        println("  ARCore $tex + 640x480, mani $size: $r")
                    }
                }
            } catch (t: Throwable) {
                t.printStackTrace(System.out)
            }
            System.out.flush()
            Runtime.getRuntime().halt(0)
        }
    }
}
