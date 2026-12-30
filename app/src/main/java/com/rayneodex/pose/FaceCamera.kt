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
import com.rayneodex.Prefs
import com.rayneodex.hands.CameraSpot
import com.rayneodex.hands.HandInput
import com.rayneodex.hands.HandTracker
import com.rayneodex.hands.PhoneTurn
import com.rayneodex.usb.GlassesImu
import kotlin.math.cos
import kotlin.math.sin

/**
 * Camera del telefono, frontale o posteriore ([Prefs.cameraSpot]), per il 6DoF da seduti e per le mani. Il viso lo trova la camera stessa (statistiche di
 * Camera2) e l'app riceve solo un rettangolo; le immagini si leggono soltanto con le mani accese ([HandTracker]) o quando la camera
 * non riconosce il viso ([FaceFinder]), sul telefono, senza salvarle né mandarle.
 *
 * Col telefono addosso il viso non c'è: la camera guarda la stanza e la posizione la dà ARCore ([ArBody], [walk]).
 */
object FaceCamera : SensorEventListener {
    private const val TAG = "RayNeoDesk"
    /** Larghezza media del rettangolo di un viso, metri. Se è sbagliata cambia solo quanto è ampio il movimento. */
    private const val FACE_WIDTH = 0.155f
    private const val RING = 64
    private const val BLIND_NS = 6_000_000_000L

    val tracker = SeatTracker()
    @Volatile var running = false
        private set
    /** Accesa anche per il 6DoF, non solo per le mani. */
    val following get() = running && forSeat

    /** 6DoF camminando, col telefono addosso. */
    val walk = BodyWalk()
    @Volatile private var body: RoomBody? = null
    val walking get() = running && body != null
    /** Perché ARCore non parte, per chi legge lo stato. */
    private var arNote = ""
    /** Partenze fallite di fila: dopo la terza si lascia stare, e le mani usano la camera da sole. */
    @Volatile private var arFailed = 0
    private var arAgainAt = 0L
    private var headYaw: Float? = null
    private val placed = Worn()
    /** La prossima partenza è una camminata nuova; se no si riprende quella di prima (mani accese o spente, telefonata, calore). */
    private var newWalk = true
    /** Il centro è già stato preso, da quando il telefono è addosso. */
    val walkPlaced get() = placed.done
    /** Solo per le prove senza telefono: al posto di ARCore. */
    @Volatile var fake: FakePath? = null
    /** Il telefono è appena stato indossato: è il momento di ricentrare. Arriva dal thread di ARCore. */
    @Volatile var onWorn: (() -> Unit)? = null
    @Volatile var status = "spenta"
        private set
    /** Quota di fotogrammi col viso, negli ultimi secondi. */
    @Volatile var seen = 0f
        private set
    @Volatile var distance = 0f
        private set

    /** Né viso né mano da un po': forse il telefono è girato dall'altra parte. Arriva dal thread della camera. */
    @Volatile var onBlind: (() -> Unit)? = null
    private var sightAt = 0L
    private var sightStart = 0L
    /**
     * A 60 immagini al secondo la camera può smettere di cercare i visi. Si scopre provando: 1 = li trova anche a 60, -1 = no
     * (col 6DoF acceso si resta a 30), 0 = non si sa ancora. Uno per la camera davanti, uno per quella dietro.
     */
    private val faceAt60 = IntArray(2)
    private var fast = false
    /** Riaperta a 30 per vedere se il viso c'era. */
    private var probing = false
    /** Si sta riaprendo la camera con un altro ritmo: ciò che si è scoperto finora vale ancora. */
    @Volatile private var retuning = false
    private var openedAt = 0L
    /** Va riaperta con un altro ritmo. Arriva dal thread della camera. */
    @Volatile var onRetune: (() -> Unit)? = null
    /** Cambi di camera a vuoto: una prova e il ritorno, poi basta finché non si rivede qualcuno. */
    private var blind = 0

    /** Telefono in mano come trackpad ([HandSplit]). */
    @Volatile var inHand = false
        private set
    private val phoneMotion = Motion()
    private var centred = 0
    private var centredAt = 0L

    private var hands = false
    private var spot = CameraSpot.FRONT
    private val front get() = spot == CameraSpot.FRONT
    /** Giro dell'immagine oltre a quello per il telefono in verticale: segue la gravità. */
    @Volatile private var turn = 0
    private val face = FloatArray(3)
    @Volatile private var forSeat = false
    @Volatile private var handNet: HandTracker? = null
    private var finder: FaceFinder? = null
    /** Il viso lo sta dando [finder]: ci si resta finché la camera non lo rivede per mezzo secondo di fila, se no si salta di continuo. */
    private var soft = false
    private var plainAt = 0L
    private var plainSince = 0L
    private var lookedAt = 0L
    private var helped = 0
    private val found = FloatArray(3)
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

    /** Chi usa l'app ha cambiato qualcosa: si riprova anche ciò che non andava. */
    fun again() {
        arFailed = 0
        retryAt = 0L
    }

    /** Il telefono è stato appena indossato o tolto. */
    @Synchronized
    fun freshWalk() { newWalk = true }

    private fun arReady(c: Context): Boolean {
        if (body != null || fake != null) return true
        // tre volte di fila: intanto le mani usano la camera da sole, e più tardi si riprova
        if (arFailed >= 3 && SystemClock.elapsedRealtime() < arAgainAt) return false
        val s = ArCore.state(c)
        when (s) {
            ArCore.State.READY -> return true
            ArCore.State.MISSING -> arNote = ArBody.NOT_READY
            ArCore.State.NO -> arNote = "questo telefono non ha ARCore"
            ArCore.State.UNKNOWN -> arNote = "controllo ARCore"
        }
        return false
    }

    /** [worn] = telefono addosso davvero, con lo schermo bloccato: in mano, come mouse, muoverebbe gli schermi. [mayHold] falso = le mani sono solo in pausa, quindi
     * il telefono è appoggiato anche se è scelto «Telefono in mano». */
    @SuppressLint("MissingPermission")
    @Synchronized
    fun start(context: Context, seat: Boolean, withHands: Boolean, worn: Boolean = false, mayHold: Boolean = true) {
        // col telefono in mano lo schermo è verso il viso: sempre la camera davanti
        val held = Prefs.phoneInHand && mayHold && seat && !withHands
        val where = if (held) CameraSpot.FRONT else Prefs.cameraSpot.coerceAtLeast(CameraSpot.FRONT)
        if (where != spot) { retryAt = 0L; probing = false }
        val ar = where == CameraSpot.BODY && seat && worn && (fake != null || allowed(context)) && arReady(context)
        if (running && (withHands != hands || seat != forSeat || where != spot || held != inHand || ar != (body != null))) stop()
        inHand = held
        hands = withHands
        forSeat = seat
        spot = where
        if (spot == CameraSpot.BODY && !withHands && !ar) {
            status = if (worn) arNote else "parte quando indossi il telefono"
            return
        }
        if (running || SystemClock.elapsedRealtime() < retryAt || (fake == null && !allowed(context))) return
        if (ArBody.busy) {
            status = "apertura"
            return // la sessione di prima si sta chiudendo: si riprova fra un secondo
        }
        val cm = context.getSystemService(CameraManager::class.java) ?: return
        val sm = context.getSystemService(SensorManager::class.java) ?: return
        val th = HandlerThread("viso", if (withHands) android.os.Process.THREAD_PRIORITY_DISPLAY else android.os.Process.THREAD_PRIORITY_DEFAULT).apply { start() }
        val h = Handler(th.looper)
        thread = th
        handler = h
        slowly = null
        slow = false
        com.rayneodex.Heat.start(context)
        running = true
        seen = 0f
        sightAt = System.nanoTime()
        sightStart = sightAt
        openedAt = 0L
        rotN = 0
        turn = 0
        latest = null
        tracker.reset()
        phoneMotion.on = held
        GlassesImu.pose.motion.on = held || seat
        tracker.inHand = null
        tracker.motion = null
        onChest = !ar && spot == CameraSpot.BODY && withHands
        if (onChest && newWalk) { newWalk = false; placed.reset() }
        if (ar) return walkWith(context.applicationContext, sm, h, withHands)
        try {
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) ==
                    if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
            } ?: return fail(if (front) "camera frontale assente" else "camera posteriore assente")
            val ch = cm.getCameraCharacteristics(id)
            val mode = if (spot == CameraSpot.BODY) 0 else ch.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES)?.maxOrNull() ?: 0
            // per le mani il viso serve solo ad affinare la mira
            if (mode == 0 && !withHands) return fail("questa camera non riconosce i visi")
            val active = ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)!!
            val size = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)!!
            val focal = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)!!.first()
            // addosso le mani stanno vicine e larghe: si allarga la vista quanto la camera permette
            val zoom = if (spot != CameraSpot.BODY) 1f
                else (ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)?.lower ?: 1f).coerceIn(0.5f, 1f)
            focalPx = focal / size.width * active.width() * zoom
            val focus = ch.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
                ?.any { it == CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO } == true
            cx = active.exactCenterX()
            cy = active.exactCenterY()
            orientation = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270
            realtime = ch.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE) == CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME
            // le mani si muovono in fretta: 60 fissi se la camera può, se no 30, anche se con poca luce l'immagine è più
            // sgranata (lasciando 15-30, in casa scendeva a 11-13)
            val fps = ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                ?.let { r ->
                    val top = if (probing || (seat && faceAt60[where.coerceAtMost(1)] < 0)) 30 else 60
                    if (withHands) r.filter { it.lower == it.upper && it.upper in 30..top }.maxByOrNull { it.upper }
                    else r.filter { it.upper == 30 }.minByOrNull { it.lower }
                } ?: Range(15, 30)
            fast = fps.upper > 30
            thirty = ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.firstOrNull { it.lower == 30 && it.upper == 30 }
            // per le mani serve la vista intera del sensore: a 16:9, col telefono in verticale, ai lati se ne perde un quarto
            val whole = active.width().toFloat() / active.height()
            val sizes = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)!!.getOutputSizes(ImageFormat.YUV_420_888)
                .filter { it.width >= (if (withHands) 640 else 480) }
            val out = sizes.filter { kotlin.math.abs(it.width.toFloat() / it.height - whole) < 0.03f }.ifEmpty { sizes }
                .minByOrNull { it.width * it.height }!!
            // la camera vuole una destinazione: quasi sempre i fotogrammi si buttano senza leggerli
            val r = ImageReader.newInstance(out.width, out.height, ImageFormat.YUV_420_888, 3)
            if (withHands) {
                // l'immagine è il ritaglio centrale del sensore, rimpicciolito
                val shrink = minOf(active.width().toFloat() / out.width, active.height().toFloat() / out.height)
                val app = context.applicationContext
                val f = focalPx / shrink
                h.post {
                    if (running && handler === h) try {
                        handNet = HandTracker(app, orientation, front, f, h)
                        Log.i(TAG, "mani: camera ${out.width}x${out.height}, $fps")
                    } catch (t: Throwable) {
                        Log.w(TAG, "mani", t)
                        fail("mani: ${t.message}")
                    }
                }
            }
            if (seat && !withHands) {
                val f = focalPx / minOf(active.width().toFloat() / out.width, active.height().toFloat() / out.height)
                val app = context.applicationContext
                h.post {
                    if (running && handler === h) try { finder = FaceFinder(app, orientation, f) } catch (t: Throwable) { Log.w(TAG, "aiuto per il viso: $t") }
                }
            }
            soft = false; plainAt = 0L; plainSince = 0L; lookedAt = 0L; helped = 0
            r.setOnImageAvailableListener({ from ->
                try {
                    from.acquireLatestImage()?.use { img ->
                        val at = toNano(img.timestamp)
                        handNet?.frame(img, at, turn) ?: search(img, at)
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "immagine della camera: $t")
                }
            }, h)
            reader = r
            sensors = sm
            sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)?.let { sm.registerListener(this, it, 10_000, h) }
                ?: return fail("sensore di rotazione assente")
            if (held) sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sm.registerListener(this, it, 5_000, h) }
            status = "apertura"
            cm.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) {
                    if (!running || handler !== h) { d.close(); return }
                    camera = d
                    open(d, r, h, mode, fps, zoom, focus)
                }

                override fun onDisconnected(d: CameraDevice) {
                    d.close()
                    if (handler === h) taken()
                }

                override fun onError(d: CameraDevice, error: Int) {
                    d.close()
                    if (handler === h) fail("errore della camera $error")
                }
            }, h)
        } catch (t: Throwable) {
            Log.w(TAG, "camera", t)
            fail("camera: ${t.message}")
        }
    }

    /** La camera la tiene ARCore: da lì arrivano la posizione e, se servono, le immagini per le mani. */
    private fun walkWith(app: Context, sm: SensorManager, h: Handler, withHands: Boolean) {
        WalkLog.event(if (newWalk) "camera" else "camera di nuovo")
        if (newWalk) {
            newWalk = false
            walk.reset()
            placed.reset()
            headYaw = null
            centred = GlassesImu.pose.recenters
        } else walk.again()
        logAt = 0L
        sensors = sm
        sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)?.let { sm.registerListener(this, it, 10_000, h) }
        status = "apertura"
        lateinit var mine: RoomBody
        val listen = object : ArBody.Listener {
            private fun off() = body !== mine

            override fun opened(orientation: Int, focalPx: Float, realtime: Boolean) {
                if (off()) return
                this@FaceCamera.orientation = orientation
                this@FaceCamera.realtime = realtime
                if (withHands) try {
                    handNet = HandTracker(app, orientation, false, focalPx, h)
                } catch (t: Throwable) {
                    Log.w(TAG, "mani", t)
                    fail("mani: ${t.message}")
                }
            }

            override fun moved(rot: FloatArray, pos: FloatArray, stamp: Long) {
                if (!off()) walked(rot, pos, toNano(stamp))
            }

            override fun blind(why: String) {
                if (off()) return
                recentred()
                seen -= seen * 0.03f
                if (!walk.live(System.nanoTime())) {
                    if (status != why) WalkLog.event(why)
                    status = why
                }
            }

            override fun image(img: android.media.Image, stamp: Long) {
                if (!off()) handNet?.frame(img, toNano(stamp), turn)
            }

            override fun failed(why: String) {
                if (off()) return
                arFailed++
                WalkLog.event(why)
                arAgainAt = SystemClock.elapsedRealtime() + (30_000L shl (arFailed - 3).coerceIn(0, 6)) // ogni prova ferma le mani per un attimo: sempre più di rado
                arNote = why
                fail(why)
                retryAt = SystemClock.elapsedRealtime() + 2_000
            }

            override fun tooFast() { if (!off()) onRetune?.invoke() }
        }
        mine = fake?.let { FakeBody(it, h, listen) { WalkLog.event("camera di nuovo"); walk.again() } } ?: ArBody(app, withHands, h, listen)
        body = mine
        mine.start()
    }

    /** Il ricentro degli occhiali arriva fino a 1,5 s dopo averlo chiesto: gli assi della camminata cambiano insieme ai suoi. */
    private fun recentred() {
        val n = GlassesImu.pose.recenters
        if (n != centred) {
            centred = n
            restart(headYaw)
        }
        headYaw = PoseHub.angles()?.get(0)
    }

    /** L'angolo va nel diario: senza, sul PC gli assi verrebbero girati. */
    private fun restart(yaw: Float?) {
        WalkLog.event(if (yaw == null) "ricentro" else "ricentro $yaw")
        walk.recenter(yaw)
    }

    private val sensed = FloatArray(1)

    private fun walked(rot: FloatArray, pos: FloatArray, t: Long) {
        val g = GlassesImu.pose
        val live = GlassesImu.isStreaming() && g.calibrated
        recentred()
        arFailed = 0
        if (placed.settled(rot, pos, t)) { WalkLog.event("a posto"); onWorn?.invoke() }
        sensed[0] = if (live) 1f else 0f
        WalkLog.row('p', t, rot, pos, sensed)
        seen += (1 - seen) * 0.03f
        status = "ti seguo nella stanza"
        walk.calm = live && g.still
        EyePosition.neckAt(t, neck)
        val zone = EyePosition.zone()
        WalkLog.zone(zone)
        walk.sample(rot, pos, t, neck, if (live) g.motion else null, zone)
        if (t - logAt > 5_000_000_000L) {
            logAt = t
            Log.i(TAG, "6DoF camminando: visto ${(seen * 100).toInt()}%%, spostamento cm ${walk.text()}, correzioni ${walk.jumps}, petto %.0f°, ritardo ${(System.nanoTime() - t) / 1_000_000} ms".format(walk.learnedDeg))
        }
    }

    /** Senza occhiali che si ricentrino da soli la camminata riparte subito. */
    fun recenter() {
        tracker.recenter()
        if (walking && !(GlassesImu.isStreaming() && GlassesImu.pose.calibrated)) restart(null)
    }

    private fun open(d: CameraDevice, r: ImageReader, h: Handler, mode: Int, fps: Range<Int>, zoom: Float, focus: Boolean) {
        try {
            val req = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(r.surface)
                set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, mode)
                set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fps)
                if (zoom < 1f) set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom)
                if (focus) set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
            }.let { b ->
                b.build().also { full ->
                    quick = full
                    slowly = thirty?.takeIf { fast }?.let { b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it); b.build() }
                }
            }
            d.createCaptureSession(SessionConfiguration(
                SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(r.surface)), { h.post(it) },
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) {
                        if (!running || handler !== h) return
                        session = s
                        status = if (spot == CameraSpot.BODY) "camera accesa" else "cerco il viso"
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

    private var logAt = 0L
    private var covered = 0

    private val calm = FloatArray(3)
    private var calmAt = 0L
    private var traced = 0

    /** Vero se il viso è saltato rispetto a dov'era in media nell'ultimo decimo di secondo. */
    private fun strange(t: Long, x: Float, y: Float, z: Float): Boolean {
        val dt = (t - calmAt) / 1e9f
        calmAt = t
        if (dt !in 0f..0.5f) {
            calm[0] = x; calm[1] = y; calm[2] = z
            return false
        }
        val out = kotlin.math.abs(x - calm[0]) * z > 0.025f || kotlin.math.abs(y - calm[1]) * z > 0.025f || kotlin.math.abs(z - calm[2]) > z * 0.06f
        val k = 1f - kotlin.math.exp(-dt / 0.12f)
        calm[0] += k * (x - calm[0]); calm[1] += k * (y - calm[1]); calm[2] += k * (z - calm[2])
        return out
    }

    /** Decide se a 60 immagini al secondo i visi si trovano ([faceAt60]). Vero = si sta per riaprire la camera. */
    private fun rhythm(now: Long, face: Boolean): Boolean {
        if (openedAt == 0L) openedAt = now
        val i = spot.coerceAtMost(1)
        if (fast) {
            if (seen > 0.2f) faceAt60[i] = 1
            if (faceAt60[i] != 0 || now - openedAt < 2_500_000_000L) return false
            probing = true
        } else if (probing && face && seen > 0.1f) {
            // c'era già: a 60 non lo trovava. Arrivato dopo: non si sa, si riprova a 60
            if (now - openedAt < 1_500_000_000L) faceAt60[i] = -1
            probing = false
            if (faceAt60[i] < 0 && forSeat) return false
        } else return false
        Log.i(TAG, "camera: riapro a ${if (probing) 30 else 60} (visi a 60: ${faceAt60[i]})")
        openedAt = Long.MAX_VALUE // una volta sola
        retuning = true
        onRetune?.invoke()
        return true
    }

    // La stessa camera a 30: quando non ci sono mani da seguire, o il telefono è caldo. Si cambia senza riaprirla.
    private var thirty: Range<Int>? = null
    private var quick: CaptureRequest? = null
    private var slowly: CaptureRequest? = null
    private var slow = false
    private var pacedAt = 0L

    private fun pace(s: CameraCaptureSession, now: Long) {
        val calm = slowly ?: return
        if (spot != CameraSpot.BODY && faceAt60[spot.coerceAtMost(1)] == 0) return // prima si scopre se a 60 vede i visi
        val want = com.rayneodex.Heat.hot || now - maxOf(HandInput.seenAt, sightStart) > 4_000_000_000L
        if (want == slow || now - pacedAt < 1_000_000_000L) return
        slow = want
        pacedAt = now
        try { s.setRepeatingRequest(if (want) calm else quick ?: return, results, handler) } catch (t: Throwable) { Log.w(TAG, "camera, ritmo: $t") }
    }

    private val results: CameraCaptureSession.CaptureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(s: CameraCaptureSession, q: CaptureRequest, r: TotalCaptureResult) {
            if (hands && s === session) pace(s, System.nanoTime())
            if (spot == CameraSpot.BODY) return
            val f = r.get(CaptureResult.STATISTICS_FACES)?.maxByOrNull { it.bounds.width() }?.bounds
            val stamp = r.get(CaptureResult.SENSOR_TIMESTAMP) ?: return
            seen += ((if (f != null) 1f else 0f) - seen) * 0.02f
            val now = System.nanoTime()
            tracker.calm = GlassesImu.isStreaming() && GlassesImu.pose.still
            if (hands && rhythm(now, f != null)) return
            if (seen > 0.2f || HandInput.seenAt > sightAt) {
                sightAt = now
                blind = 0
            } else if (!inHand && now - sightAt > BLIND_NS && blind < 2) {
                sightAt = now
                blind++
                onBlind?.invoke()
            }
            if (f == null || f.width() < 8) {
                plainSince = 0L
                // sparito mentre una mano è in vista: ci sta davanti
                if (hands && HandInput.inView()) tracker.hold(toNano(stamp))
                if (seen < 0.05f && !soft) status = "viso non visto: gira la camera verso di te"
                return
            }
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
            if (finder != null) {
                plainAt = t
                if (plainSince == 0L) plainSince = t
                if (soft) {
                    if (t - plainSince < 500_000_000L) return
                    soft = false
                    tracker.rebase()
                }
            }
            distance = z
            status = "viso visto"
            PhoneTurn.toDevice(ix, iy, z, 0, front, face)
            // con la mano davanti il rettangolo si restringe e salta: tremavano schermi e mira
            val jumped = strange(t, face[0] / z, face[1] / z, z)
            val hidden = hands && (HandInput.covers(face[0] / z, face[1] / z, FACE_WIDTH / 2 / z) || (jumped && HandInput.inView()))
            if (hands && traced++ % 3 == 0) Trace.add("v,%d,%.3f,%.3f,%.3f,%d,%s".format(java.util.Locale.US, t / 1_000_000, face[0], face[1], face[2], if (hidden) 1 else 0, tracker.text()))
            if (hidden) {
                covered++
                return tracker.hold(t)
            }
            if (hands) HandInput.onEyes(face[0], face[1], face[2])
            if (forSeat) seated(m, ix, iy, z, t, now)
        }
    }

    /** La camera da sola non vede il viso: lo cerca [finder], al massimo 20 volte al secondo. */
    private fun search(img: android.media.Image, t: Long) {
        val net = finder ?: return
        if ((!soft && t - plainAt < 150_000_000L) || t - lookedAt < 45_000_000L) return
        lookedAt = t
        val m = rotationAt(t) ?: return
        if (!net.look(img, turn, found)) return
        val now = System.nanoTime()
        if (!soft) {
            soft = true
            // i due riconoscimenti non danno lo stesso identico rettangolo: niente salto
            tracker.rebase()
        }
        helped++
        sightAt = now
        blind = 0
        seen += (1f - seen) * 0.05f
        distance = FACE_WIDTH / found[2]
        status = "viso visto (riconoscimento di riserva)"
        seated(m, found[0], found[1], distance, t, now)
    }

    private fun seated(m: FloatArray, ix: Float, iy: Float, z: Float, t: Long, now: Long) {
        EyePosition.neckAt(t, neck)
        if (inHand) {
            // senza i sensori degli occhiali non si sa chi si muove: si torna al modo da appoggiato
            val able = GlassesImu.isStreaming() && GlassesImu.pose.calibrated
            if (able != (tracker.inHand != null)) {
                tracker.inHand = if (able) SeatTracker.InHand(GlassesImu.pose.motion, phoneMotion) else null
                tracker.recenter()
            }
            // il ricentro degli occhiali arriva fino a 1,5 s dopo, e cambia gli assi
            if (GlassesImu.pose.recenters != centred) { centred = GlassesImu.pose.recenters; centredAt = now }
            // e l'immagine è di qualche decina di ms fa
            if (now - centredAt < 250_000_000L) tracker.recenter()
        } else tracker.motion = if (GlassesImu.isStreaming() && GlassesImu.pose.calibrated) GlassesImu.pose.motion else null
        tracker.sample(m, ix, iy, z, t, neck, front)
        if (t - logAt > 5_000_000_000L) {
            logAt = t
            Log.i(TAG, "6DoF: viso visto ${(seen * 100).toInt()}%, a ${(z * 100).toInt()} cm, spostamento cm ${tracker.text()}, mano davanti $covered, riserva $helped")
            covered = 0
            helped = 0
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type == Sensor.TYPE_ACCELEROMETER) {
            val m = latest ?: return
            val a = e.values
            phoneMotion.add(
                e.timestamp - (SystemClock.elapsedRealtimeNanos() - System.nanoTime()),
                m[0] * a[0] + m[1] * a[1] + m[2] * a[2], m[3] * a[0] + m[4] * a[1] + m[5] * a[2],
                m[6] * a[0] + m[7] * a[1] + m[8] * a[2] - 9.81f,
            )
            return
        }
        val i = rotN % RING
        SensorManager.getRotationMatrixFromVector(rot[i], e.values)
        rotT[i] = e.timestamp - (SystemClock.elapsedRealtimeNanos() - System.nanoTime())
        rotN++
        turn = PhoneTurn.quarter(rot[i], front, turn)
        latest = rot[i].copyOf()
        // senza ARCore nessuno dice quando il telefono è arrivato al petto: basta che stia in piedi e non si giri. «Mani» si preme guardando in basso,
        // e il centro preso in quel momento era storto
        if (onChest) {
            val m = rot[i]
            facing[0] = m[2]; facing[1] = m[5]; facing[2] = m[8]
            if (placed.settled(m, facing, rotT[i])) onWorn?.invoke()
        }
    }

    /** Telefono addosso, camera solo per le mani. */
    @Volatile private var onChest = false
    private val facing = FloatArray(3)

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

    private var takenAt = 0L
    private var takenTimes = 0
    /** Un'altra app ha appena preso la camera: le mani non si vedono. */
    val stolen get() = takenAt != 0L && SystemClock.elapsedRealtime() - takenAt < 6_000

    /** Si riprende subito: aspettando 10 secondi, senza mani non si poteva nemmeno chiudere l'app che l'aveva presa. Se insiste, si lascia a lei. */
    private fun taken() {
        val now = SystemClock.elapsedRealtime()
        takenTimes = if (now - takenAt < 20_000) takenTimes + 1 else 1
        takenAt = now
        fail("camera presa da un'altra app", if (takenTimes > 3) 10_000 else 1_000)
    }

    private fun fail(why: String, wait: Long = 10_000) {
        stop()
        retryAt = SystemClock.elapsedRealtime() + wait
        status = why
        Log.w(TAG, "6DoF da seduti: $why")
    }

    @Synchronized
    fun stop() {
        if (!running) return
        running = false
        // Chi riparte ricomincia da 60. Accesa a stanza vuota restava a 30, e chi arrivava dopo faceva credere che a 60 i visi non si trovassero:
        // mani lette la metà delle volte fino alla chiusura dell'app (2026-12-29)
        if (!retuning) {
            probing = false
            for (i in faceAt60.indices) if (faceAt60[i] < 0) faceAt60[i] = 0
        }
        retuning = false
        GlassesImu.pose.motion.on = false
        status = "spenta"
        body?.stop()
        body = null
        sensors?.unregisterListener(this)
        sensors = null
        try { session?.close() } catch (_: Throwable) {}
        try { camera?.close() } catch (_: Throwable) {}
        try { reader?.close() } catch (_: Throwable) {}
        session = null; camera = null; reader = null
        finder?.let { f ->
            finder = null
            if (handler?.post { f.close() } != true) f.close()
        }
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
