package com.rayneodex.ui

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.media.AudioManager
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.rayneodex.BuildConfig
import com.rayneodex.IKeyListener
import com.rayneodex.Prefs
import com.rayneodex.Temps
import com.rayneodex.desktop.AirMouse
import com.rayneodex.desktop.Cinema
import com.rayneodex.desktop.Cursor
import com.rayneodex.desktop.DesktopSession
import com.rayneodex.desktop.DesktopWindows
import com.rayneodex.desktop.Gamepad
import com.rayneodex.desktop.GlassesAudio
import com.rayneodex.desktop.InputSender
import com.rayneodex.desktop.Place
import com.rayneodex.desktop.ScreenButtons
import com.rayneodex.desktop.VideoWatch
import com.rayneodex.pose.FaceCamera
import com.rayneodex.pose.PhonePose
import com.rayneodex.math.Quat
import com.rayneodex.pose.PoseHub
import com.rayneodex.pose.PoseLog
import com.rayneodex.render.AmbientRoom
import com.rayneodex.render.CinemaSpatial
import com.rayneodex.render.DepthEngine
import com.rayneodex.render.DepthMap
import com.rayneodex.render.FramePacer
import com.rayneodex.render.SpatialPresentation
import com.rayneodex.render.SpatialRenderer
import com.rayneodex.render.Stereo
import com.rayneodex.shizuku.SelfStart
import com.rayneodex.shizuku.ShizukuBridge
import com.rayneodex.usb.GlassesImu
import java.util.Locale

/**
 * Schermata principale: avvio, stato, comandi e impostazioni.
 * "Mouse aereo" e "Touchpad" aprono una superficie nera a tutto schermo per comandare il desktop.
 * Con gli occhiali collegati il desktop va sugli occhiali in 3DoF; senza occhiali c'è un'anteprima
 * qui sul telefono, mossa dai sensori del telefono.
 */
class MainActivity : Activity() {
    private lateinit var usb: UsbManager
    private lateinit var displays: DisplayManager
    private val ui = Handler(Looper.getMainLooper())

    // schermata principale
    private lateinit var root: FrameLayout
    private lateinit var mainPage: ViewGroup
    private lateinit var startButton: Button
    private lateinit var statusView: TextView
    private lateinit var previewBox: FrameLayout
    private lateinit var previewNote: TextView
    private lateinit var detailsView: TextView
    private lateinit var detailsBox: LinearLayout
    private val toggleButtons = mutableListOf<Pair<Button, () -> String>>()

    // superficie del mouse
    private lateinit var padLayer: LinearLayout
    private lateinit var padPreview: FrameLayout
    private lateinit var pad: PadView
    private var padOpen = false
    private lateinit var imeBar: LinearLayout
    private var imeVisible = false
    private lateinit var cinemaBar: LinearLayout
    private lateinit var cinemaMode: Button
    private lateinit var cinemaPad: Button
    /** Modalità cinema attiva (l'app video è sugli occhiali o, senza occhiali, sul desktop). */
    private var cinemaOn = false
    /** Tra l'uscita dal cinema e il ritorno del fuoco sul telefono. */
    private var leavingCinema = false
    private var pendingCinemaRetry: Runnable? = null

    private var running = false
    private var resumed = false
    private var renderer: SpatialRenderer? = null
    private var presentation: SpatialPresentation? = null
    private var previewView: GLSurfaceView? = null
    private lateinit var phonePose: PhonePose
    /** Dispositivo USB per cui il permesso è già stato chiesto: la finestra non va riproposta a ripetizione. */
    private var permissionAskedFor: String? = null
    private var presentationFailures = 0
    private var lostTicks = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        ShizukuBridge.init(this)
        DesktopWindows.init(this)
        DesktopSession.setExtras(Place.parse(Prefs.extras))
        usb = getSystemService(UsbManager::class.java)
        displays = getSystemService(DisplayManager::class.java)
        phonePose = PhonePose(this)
        PoseHub.phone = phonePose
        current = this
        ScreenButtons.onPress = { action ->
            ui.post {
                when (action) {
                    is ScreenButtons.Add -> Recenter.addScreen(this, action.place)
                    is ScreenButtons.Remove -> Recenter.removeScreen(this, action.place)
                    else -> Unit
                }
            }
        }
        InputSender.onClicked = {
            ui.removeCallbacks(refocus)
            ui.postDelayed(refocus, REFOCUS_MS)
        }
        Gamepad.onStray = { ui.post { strayGamepad() } }
        VideoWatch.onVideo = { pkg, task, from -> ui.post { startCinemaFromDesktop(pkg, task, from) } }
        ShizukuBridge.onReady = { ui.post { if (padOpen) listenKeys(true) } }
        buildUi()

        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        registerUsbReceiver(filter)
        registerRecordReceiver()
        displays.registerDisplayListener(displayListener, ui)
        ShizukuBridge.connect()
        val notify = "android.permission.POST_NOTIFICATIONS"
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(notify) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(notify), 1)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == CAMERA_REQUEST) {
            if (!FaceCamera.allowed(this)) {
                Prefs.seatLevel = 0
                Prefs.save()
            }
            updateFaceCamera()
            return
        }
        if (running) {
            Recenter.hideNotification(this)
            Recenter.showNotification(this)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED && running && !GlassesImu.isRunning()) startImu()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        updateFaceCamera()
        scheduleTickIfNeeded()
        updatePhonePoseState()
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        FaceCamera.stop()
        ui.removeCallbacks(tick)
        AirMouse.touching = false
        AirMouse.twoFingers = false
        AirMouse.buttonHeld = false
        if (InputSender.dragging) InputSender.dragEnd()
    }

    override fun onDestroy() {
        cancelPendingCinema()
        ui.removeCallbacksAndMessages(null)
        if (current === this) {
            AirMouse.onBackTap = null
            AirMouse.paused = false
            AirMouse.stop()
        }
        stopAll()
        try {
            unregisterReceiver(usbReceiver)
            unregisterReceiver(recordReceiver)
        } catch (_: Throwable) {
        }
        displays.unregisterDisplayListener(displayListener)
        // riaprendo l'app da zero quella vecchia può chiudersi dopo che la nuova si è già collegata
        if (current === this) {
            current = null
            ScreenButtons.onPress = null
            InputSender.onClicked = null
            Gamepad.onStray = null
            VideoWatch.onVideo = null
            FaceCamera.stop()
            ShizukuBridge.onReady = null
        }
        keyWorker.shutdown()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ interfaccia

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun buildUi() {
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(24))
        }

        // intestazione
        page.addView(TextView(this).apply {
            text = "RayNeo Desk"
            textSize = 26f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        page.addView(TextView(this).apply {
            text = "DeX in 3DoF sugli occhiali · versione ${BuildConfig.VERSION_NAME}"
            textSize = 13f
            setTextColor(GREY)
            setPadding(0, 0, 0, dp(12))
        })

        startButton = bigButton("Avvia desktop", ACCENT) { if (running) stopAll() else startAll() }
        page.addView(startButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)))

        // stato
        statusView = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.rgb(225, 225, 225))
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = card()
        }
        page.addView(statusView, marginTop(LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 12))

        // anteprima (solo senza occhiali)
        previewBox = object : FrameLayout(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val w = MeasureSpec.getSize(widthMeasureSpec)
                val h = w * 9 / 16
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
            }
        }.apply { background = card(); clipToOutline = true }
        previewNote = TextView(this).apply {
            textSize = 14f
            setTextColor(GREY)
            gravity = Gravity.CENTER
            text = "Premi «Avvia desktop».\nSenza occhiali l'anteprima compare qui."
        }
        previewBox.addView(previewNote, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        page.addView(previewBox, marginTop(LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 12))

        // comandare il desktop
        page.addView(row(
            bigButton("Mouse aereo", ACCENT) { openPad(air = true) },
            bigButton("Touchpad", BUTTON) { openPad(air = false) },
        ), marginTop(LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)), 12))
        page.addView(bigButton("Cinema · video HDR", CINEMA) { chooseCinemaApp() },
            marginTop(LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)), 8))
        page.addView(TextView(this).apply {
            text = "YouTube, Netflix, Prime... direttamente sugli occhiali: HDR e protezione anticopia veri."
            textSize = 12f
            setTextColor(GREY)
            setPadding(dp(4), dp(4), dp(4), 0)
        })

        page.addView(row(
            toggle({ "Video a schermo intero → Cinema: " + if (Prefs.autoCinema) "sì" else "no" }) {
                Prefs.autoCinema = !Prefs.autoCinema
            },
            toggle({ "Ambiente: " + AmbientRoom.LABELS[Prefs.ambient] }) {
                Prefs.ambient = (Prefs.ambient + 1) % AmbientRoom.LABELS.size
                CinemaSpatial.roomChanged()
            },
        ))

        section(page, "3D (accendilo dagli occhiali: volume sinistro + luminosità destra)")
        page.addView(row(
            toggle({ "3D dal 2D: " + DepthMap.LABELS[Prefs.depth3d] }) {
                Prefs.depth3d = (Prefs.depth3d + 1) % DepthMap.LABELS.size
            },
            toggle({ "Dove: " + DepthMap.WHERE[Prefs.depthWhere] }) {
                Prefs.depthWhere = (Prefs.depthWhere + 1) % DepthMap.WHERE.size
            },
        ))
        page.addView(row(
            toggle({ "Film già in 3D: " + Stereo.LABELS[Prefs.video3d] }) {
                Prefs.video3d = (Prefs.video3d + 1) % Stereo.LABELS.size
            },
        ))

        section(page, "Desktop")
        page.addView(row(
            button("Home") { DesktopSession.key(KeyEvent.KEYCODE_HOME) },
            button("Indietro") { DesktopSession.key(KeyEvent.KEYCODE_BACK) },
            button("Affianca") { DesktopWindows.tileAll() },
            button("Ricentra") { PoseHub.recenter(); Cursor.center() },
        ))

        section(page, "Schermi in più attorno a quello centrale")
        page.addView(row(*listOf(Place.LEFT, Place.UP, Place.DOWN, Place.RIGHT).map { p ->
            toggle({ if (Recenter.hasScreen(p)) "✓ ${p.label}" else "${p.arrow} ${p.label}" }) {
                if (Recenter.hasScreen(p)) Recenter.removeScreen(this, p) else Recenter.addScreen(this, p)
            }
        }.toTypedArray()))

        section(page, "Audio")
        page.addView(row(
            toggle({ if (Prefs.glassesAudio) "Audio: dagli occhiali" else "Audio: dal telefono" }) {
                GlassesAudio.set(this, !Prefs.glassesAudio, findGlassesDisplay() != null)
            },
        ))

        section(page, "Schermo virtuale")
        page.addView(row(
            button("Allontana tutto") { Prefs.zoomAll(1 / 1.15f); Prefs.save() },
            button("Normale") { Prefs.panelDeg = Prefs.PANEL_NORMAL; Prefs.save() },
            button("Avvicina tutto") { Prefs.zoomAll(1.15f); Prefs.save() },
        ))
        page.addView(row(
            toggle({ if (Prefs.curved) "Curvo" else "Piatto" }) { Prefs.curved = !Prefs.curved },
            toggle({ "Disegno ritardato: " + if (Prefs.lateDraw) "sì" else "no" }) { Prefs.lateDraw = !Prefs.lateDraw },
            toggle({ "Prev. ${Prefs.predictionMs.toInt()} ms" }) {
                Prefs.predictionMs = when (Prefs.predictionMs) { 0f -> 15f; 15f -> 25f; 25f -> 35f; 35f -> 45f; else -> 0f }
            },
        ))
        page.addView(row(
            button("Segue la testa: −") { Prefs.hfovDeg = (Prefs.hfovDeg - 0.5f).coerceAtLeast(34f); Prefs.save() },
            toggle({ "Campo ${fmt(Prefs.hfovDeg)}°" }) { Prefs.hfovDeg = 40.7f },
            button("Va al contrario: +") { Prefs.hfovDeg = (Prefs.hfovDeg + 0.5f).coerceAtMost(50f); Prefs.save() },
        ))
        page.addView(row(
            toggle({ "Segui la testa: " + if (Prefs.smoothFollow) "sì" else "no" }) {
                Prefs.smoothFollow = !Prefs.smoothFollow
                PoseHub.recenter()
            },
            toggle({ "Blocca rollio: " + if (Prefs.lockRoll) "sì" else "no" }) {
                Prefs.lockRoll = !Prefs.lockRoll
            },
        ))
        page.addView(row(
            toggle({ "Profondità girando la testa: " + DEPTH[Prefs.neckLevel.coerceIn(0, 2)] }) {
                Prefs.neckLevel = (Prefs.neckLevel + 1) % 3
            },
        ))
        page.addView(row(
            toggle({ "6DoF da seduti (camera frontale): " + SEAT[Prefs.seatLevel] }) {
                Prefs.seatLevel = (Prefs.seatLevel + 1) % SEAT.size
                if (Prefs.seatLevel > 0 && !FaceCamera.allowed(this)) requestPermissions(arrayOf(android.Manifest.permission.CAMERA), CAMERA_REQUEST)
                else updateFaceCamera()
            },
        ))
        page.addView(row(
            toggle({
                "Barra e icone di DeX: " + SIZES[Prefs.deskSize] +
                    if (running && DesktopSession.started.first != Prefs.deskSize) " (al riavvio)" else ""
            }) {
                Prefs.deskSize = (Prefs.deskSize + 1) % SIZES.size
            },
            toggle({
                "Finestre e testi (DPI): ${Prefs.deskDpi}%" +
                    if (running && DesktopSession.started.second != Prefs.deskDpi) " (al riavvio)" else ""
            }) {
                Prefs.deskDpi = if (Prefs.deskDpi >= 150) 100 else Prefs.deskDpi + 25
            },
        ))

        section(page, "Mouse")
        page.addView(row(
            button("Aereo −") { Prefs.airGain = (Prefs.airGain / 1.2f).coerceAtLeast(8f); Prefs.save() },
            button("Aereo +") { Prefs.airGain = (Prefs.airGain * 1.2f).coerceAtMost(120f); Prefs.save() },
            button("Touch −") { Prefs.touchSensitivity = (Prefs.touchSensitivity / 1.2f).coerceAtLeast(0.5f); Prefs.save() },
            button("Touch +") { Prefs.touchSensitivity = (Prefs.touchSensitivity * 1.2f).coerceAtMost(6f); Prefs.save() },
        ))
        page.addView(row(
            toggle({ if (Prefs.airAlways) "Cursore: segue sempre il telefono" else "Cursore: solo col pollice appoggiato" }) {
                Prefs.airAlways = !Prefs.airAlways
            },
        ))
        page.addView(row(
            toggle({
                "Colpetto sul retro: " + when (Prefs.backTapLevel) { 0 -> "spento"; 1 -> "leggero"; 2 -> "medio"; else -> "forte" }
            }) { Prefs.backTapLevel = (Prefs.backTapLevel + 1) % 4 },
            toggle({ "Secondo dito = clic: " + if (Prefs.secondFingerClick) "sì" else "no" }) {
                Prefs.secondFingerClick = !Prefs.secondFingerClick
            },
        ))

        section(page, "Occhiali (taratura)")
        page.addView(bigButton("Prova occhiali · test guidato", BUTTON) {
            startActivity(Intent(this, GlassesTestActivity::class.java))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
        page.addView(row(
            button("Ricalibra") { GlassesImu.pose.recalibrate() },
            toggle({ if (Prefs.autoMount != null) "Assi A · auto" else "Assi A" + if (Prefs.flipX) " ✓" else "" }) {
                Prefs.autoMount = null; Prefs.flipX = !Prefs.flipX; GlassesImu.pose.rebuildMount()
            },
            toggle({ if (Prefs.autoMount != null) "Assi B · auto" else "Assi B" + if (Prefs.flipUp) " ✓" else "" }) {
                Prefs.autoMount = null; Prefs.flipUp = !Prefs.flipUp; GlassesImu.pose.rebuildMount()
            },
            toggle({ "Giro inv." + if (Prefs.invertGyro) " ✓" else "" }) {
                Prefs.autoMount = null; Prefs.invertGyro = !Prefs.invertGyro; GlassesImu.pose.recalibrate()
            },
        ))
        page.addView(row(
            toggle({ if (Prefs.phoneFallback) "Senza occhiali: segui il telefono" else "Senza occhiali: schermo fermo" }) {
                Prefs.phoneFallback = !Prefs.phoneFallback
                updatePhonePoseState()
            },
        ))

        section(page, "Avvio (Shizuku non serve più, ma funziona ancora)")
        page.addView(row(
            toggle({ if (SelfStart.paired) "Associa di nuovo" else "Associa: avvio senza Shizuku" }) { startPairing() },
            button("Ricollega il servizio") { ShizukuBridge.connect() },
        ))

        // dettagli tecnici, nascosti
        detailsView = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.rgb(170, 170, 170))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = card()
        }
        detailsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(detailsView)
        }
        val detailsToggle = TextView(this).apply {
            text = "Dettagli tecnici ▸"
            textSize = 14f
            setTextColor(GREY)
            setPadding(0, dp(20), 0, dp(8))
            setOnClickListener {
                val show = detailsBox.visibility != View.VISIBLE
                detailsBox.visibility = if (show) View.VISIBLE else View.GONE
                text = if (show) "Dettagli tecnici ▾" else "Dettagli tecnici ▸"
            }
        }
        page.addView(detailsToggle)
        page.addView(detailsBox)

        mainPage = ScrollView(this).apply {
            isFillViewport = true
            addView(page)
        }
        root.addView(mainPage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // superficie del mouse (sopra a tutto, nascosta)
        padPreview = object : FrameLayout(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val w = MeasureSpec.getSize(widthMeasureSpec)
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(w * 9 / 16, MeasureSpec.EXACTLY))
            }
        }
        pad = PadView(
            this,
            onExit = { closePad() },
            onRecenter = { PoseHub.recenter(); Cursor.center() },
        )

        // barra tasti rapidi sopra la tastiera (compare solo quando la tastiera Samsung si apre sul telefono)
        imeBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setBackgroundColor(Color.rgb(18, 18, 22))
            setPadding(dp(4), dp(4), dp(4), dp(4))
            fun k(t: String, a: () -> Unit) = addView(button(t, a).apply {
                backgroundTintList = ColorStateList.valueOf(Color.rgb(38, 40, 48))
                setTextColor(Color.rgb(220, 220, 225))
                textSize = 12f
                isAllCaps = false
                maxLines = 1
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
                minHeight = dp(42)
            }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
            k("Esc") { DesktopSession.key(KeyEvent.KEYCODE_ESCAPE) }
            k("Tab") { DesktopSession.key(KeyEvent.KEYCODE_TAB) }
            k("←") { DesktopSession.key(KeyEvent.KEYCODE_DPAD_LEFT) }
            k("↑") { DesktopSession.key(KeyEvent.KEYCODE_DPAD_UP) }
            k("↓") { DesktopSession.key(KeyEvent.KEYCODE_DPAD_DOWN) }
            k("→") { DesktopSession.key(KeyEvent.KEYCODE_DPAD_RIGHT) }
            k("Copia") { DesktopSession.key(KeyEvent.KEYCODE_C, KeyEvent.META_CTRL_ON) }
            k("Inc.") { DesktopSession.key(KeyEvent.KEYCODE_V, KeyEvent.META_CTRL_ON) }
            k("✕") { window.insetsController?.hide(WindowInsets.Type.ime()) }
        }

        // telecomando della modalità cinema (tasti scuri: con gli occhiali lo schermo è al minimo)
        cinemaBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(dp(6), dp(6), dp(6), dp(10))
            fun b(t: String, a: () -> Unit) = addView(button(t, a).apply {
                backgroundTintList = ColorStateList.valueOf(Color.rgb(30, 30, 34))
                setTextColor(Color.rgb(170, 170, 170))
                textSize = 14f
                isAllCaps = false
                maxLines = 1
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
            }, LinearLayout.LayoutParams(0, dp(58), 1f).apply { marginStart = dp(3); marginEnd = dp(3) })
            b("−10") { Cinema.key(KeyEvent.KEYCODE_DPAD_LEFT) }
            b("⏯") { Cinema.key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
            b("+10") { Cinema.key(KeyEvent.KEYCODE_DPAD_RIGHT) }
            b("↩") { Cinema.key(KeyEvent.KEYCODE_BACK) }
            b("3DoF") { setCinema3dof(!Prefs.cinema3dof) }
            cinemaMode = getChildAt(childCount - 1) as Button
            b("Touch") { setCinemaPad(!Prefs.cinemaAir) }
            cinemaPad = getChildAt(childCount - 1) as Button
            b("Esci") { exitCinema() }
        }
        padLayer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
            addView(padPreview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(pad, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(imeBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(cinemaBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            // non lascia passare i tocchi alla pagina sotto
            setOnTouchListener { _, _ -> true }
        }
        root.addView(padLayer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Android 15+ disegna sotto le barre di sistema: lascia lo spazio della barra di stato e di navigazione.
        mainPage.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        // Rileva apertura/chiusura della tastiera Samsung per illuminare lo schermo solo quando serve scrivere.
        padLayer.setOnApplyWindowInsetsListener { v, insets ->
            val visible = insets.isVisible(WindowInsets.Type.ime())
            val imeBottom = if (visible) insets.getInsets(WindowInsets.Type.ime()).bottom else 0
            v.setPadding(0, 0, 0, imeBottom)
            if (visible != imeVisible) {
                imeVisible = visible
                onImeVisibilityChanged()
            }
            insets
        }
        setContentView(root)
    }

    private fun onImeVisibilityChanged() {
        AirMouse.paused = imeVisible
        imeBar.visibility = if (padOpen && !cinemaOn && imeVisible) View.VISIBLE else View.GONE
        applyPhoneScreenPowerMode()
    }

    /** Luminosità e frequenza schermo telefono: minimo assoluto su OLED nero, normali con tastiera o pagina principale. */
    private fun applyPhoneScreenPowerMode() {
        val blackIdle = padOpen && pad.blackScreen && !imeVisible
        window.insetsController?.let {
            if (padOpen && !imeVisible) {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                it.show(WindowInsets.Type.systemBars())
            }
        }
        val attrs = window.attributes
        attrs.screenBrightness = if (blackIdle) 0.01f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        attrs.preferredRefreshRate = if (blackIdle) minPhoneRefreshRate() else 0f
        window.attributes = attrs
    }

    private fun minPhoneRefreshRate(): Float {
        val d = displays.getDisplay(Display.DEFAULT_DISPLAY) ?: return 60f
        val cur = d.mode
        return d.supportedModes
            .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
            .minOfOrNull { it.refreshRate } ?: 60f
    }

    private fun card() = GradientDrawable().apply {
        setColor(Color.rgb(24, 25, 30))
        cornerRadius = dp(14).toFloat()
    }

    private fun marginTop(lp: LinearLayout.LayoutParams, top: Int) = lp.apply { topMargin = dp(top) }

    private fun section(page: LinearLayout, title: String) {
        page.addView(TextView(this).apply {
            text = title
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.rgb(150, 190, 255))
            setPadding(dp(4), dp(18), 0, dp(4))
        })
    }

    private fun row(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        for (v in views) addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
            marginStart = dp(3); marginEnd = dp(3)
        })
    }

    private fun button(text: String, action: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 13f
        minHeight = dp(52)
        backgroundTintList = ColorStateList.valueOf(BUTTON)
        setTextColor(Color.WHITE)
        setOnClickListener { action() }
    }

    private fun bigButton(text: String, color: Int, action: () -> Unit) = button(text, action).apply {
        textSize = 17f
        setTypeface(typeface, Typeface.BOLD)
        backgroundTintList = ColorStateList.valueOf(color)
    }

    private fun toggle(label: () -> String, action: () -> Unit): Button {
        lateinit var b: Button
        b = button(label()) {
            action()
            Prefs.save()
            b.text = label()
        }
        toggleButtons += b to label
        return b
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!resumed || padOpen) return
            updatePhonePoseState()
            updateStatus()
            // gli schermi si aggiungono anche dal desktop e dalla notifica
            for ((b, label) in toggleButtons) label().let { if (b.text.toString() != it) b.text = it }
            ui.postDelayed(this, 250)
        }
    }

    private fun scheduleTickIfNeeded() {
        ui.removeCallbacks(tick)
        if (resumed && !padOpen) ui.post(tick)
    }

    /**
     * Una volta al secondo mentre il desktop è attivo (anche col mouse aperto): se gli occhiali ci sono
     * ma IMU o schermo 3DoF non sono partiti, riprova. Appena collegati il primo tentativo può fallire.
     */
    private val keepAlive = object : Runnable {
        override fun run() {
            if (!running) return
            val glasses = findGlassesDisplay()
            updatePhonePoseState()
            updateFaceCamera()
            watchCinemaEnd()
            if (GlassesImu.find(usb) == null) permissionAskedFor = null
            else if (!GlassesImu.isRunning()) startImu()
            if (glasses == null) presentationFailures = 0
            else if (wantRenderer() && presentationFailures < 20) {
                showRenderer()
                if (presentation != null && padOpen) openPad(pad.airMode)
            }
            val a = PoseHub.angles()
            recenterIfLost(a)
            val p = GlassesImu.pose
            if (a != null && GlassesImu.isStreaming()) PoseLog.add(
                (listOf((SystemClock.elapsedRealtime() / 1000).toFloat()) + a.toList() + p.biasDeg() + p.learnedDeg + GlassesImu.rateHz.toFloat())
                    .joinToString(",") { String.format(java.util.Locale.ROOT, "%.3f", it) } + ",${p.gaps},${p.recenters},${p.jumps}",
            )
            GlassesAudio.poll(this@MainActivity, glasses != null)
            Temps.poll(this@MainActivity)
            Recenter.showNotification(this@MainActivity)
            Log.i(TAG, "posa ${PoseHub.sourceName()} ${a?.joinToString(" ") { fmt(it) } ?: "-"} | " +
                "IMU ${GlassesImu.status} [${GlassesImu.transportMode}] ${fmt(GlassesImu.rateHz)} Hz, ${GlassesImu.pose.status}, " +
                "acc ${GlassesImu.pose.accel.joinToString(" ") { fmt(it) }}, err ${GlassesImu.pose.biasDeg().joinToString(" ") { fmt(it) }} | " +
                "${Temps.text()} | mouse ${if (AirMouse.running) "${fmt(AirMouse.rateHz)} Hz" else "spento"} ${Cursor.x.toInt()},${Cursor.y.toInt()}")
            ui.postDelayed(this, 1000)
        }
    }

    /**
     * Di solito il desktop parte con gli occhiali ancora sul tavolo: indossandoli lo schermo resterebbe fuori vista
     * (tutto nero). Nel primo minuto, se lo sguardo è lontano dallo schermo e quasi fermo per 2 s, si ricentra da solo.
     */
    private fun recenterIfLost(angles: FloatArray?) {
        val settling = System.nanoTime() - GlassesImu.startedAt < 60_000_000_000L
        val g = GlassesImu.pose.gyroDeg
        val still = Math.sqrt((g[0] * g[0] + g[1] * g[1] + g[2] * g[2]).toDouble()) < 20.0
        val lost = settling && still && DesktopSession.screens.size == 1 && // con più schermi si guarda di lato apposta
             angles != null && GlassesImu.isStreaming() &&
            Math.cos(Math.toRadians(angles[0].toDouble())) * Math.cos(Math.toRadians(angles[1].toDouble())) < 0.82 // > 35°
        lostTicks = if (lost) lostTicks + 1 else 0
        if (lostTicks >= 2) {
            lostTicks = 0
            Log.i(TAG, "schermo fuori vista: ricentro")
            PoseHub.recenter()
        }
    }

    private fun startPairing() {
        val notify = "android.permission.POST_NOTIFICATIONS"
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(notify) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(notify), 1)
            android.widget.Toast.makeText(this, "Consenti le notifiche: il codice si scrive lì. Poi tocca di nuovo «Associa»", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        SelfStart.beginPairing(this)
    }

    /** La camera è accesa solo col desktop attivo, l'app davanti e l'opzione scelta. */
    private fun updateFaceCamera() {
        if (running && resumed && Prefs.seatLevel > 0) FaceCamera.start(this) else FaceCamera.stop()
    }

    /** I sensori di posa del telefono servono solo per l'anteprima senza occhiali. */
    private fun updatePhonePoseState() {
        PoseHub.glassesPresent = findGlassesDisplay() != null || GlassesImu.find(usb) != null
        val wantPhonePose = running && Prefs.phoneFallback && !PoseHub.glassesPresent && !AirMouse.running
        if (wantPhonePose) phonePose.start() else phonePose.stop()
    }

    private fun SpannableStringBuilder.line(color: Int, label: String, value: String) {
        if (isNotEmpty()) append('\n')
        val s = length
        append("● ")
        setSpan(ForegroundColorSpan(color), s, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val l = length
        append(label)
        setSpan(android.text.style.StyleSpan(Typeface.BOLD), l, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        append("  ").append(value)
    }

    private fun updateStatus() {
        val glasses = findGlassesDisplay()
        val sb = SpannableStringBuilder()
        val shizukuOk = ShizukuBridge.service != null
        sb.line(if (shizukuOk) GOOD else WARN, "Servizio", ShizukuBridge.status)
        val deskId = DesktopSession.displayId
        val wins = DesktopWindows.windows.count { it.visible && it.type == 1 }
        when {
            deskId >= 0 -> sb.line(GOOD, "Desktop", "attivo, ${if (wins == 1) "1 finestra" else "$wins finestre"}" +
                if (DesktopSession.screens.size > 1) " su ${DesktopSession.screens.size} schermi" else "")
            running -> sb.line(WARN, "Desktop", DesktopSession.status)
            else -> sb.line(OFF, "Desktop", "fermo")
        }
        if (glasses != null) {
            sb.line(GOOD, "Occhiali", "${glasses.mode.physicalWidth}×${glasses.mode.physicalHeight} a ${glasses.mode.refreshRate.toInt()} Hz, HDR: ${hdrTypes(glasses)}")
        } else {
            sb.line(OFF, "Occhiali", "non collegati")
        }
        if (glasses != null && GlassesAudio.output.isNotEmpty()) {
            sb.line(if (Prefs.glassesAudio && GlassesAudio.output == "dal telefono") WARN else GOOD, "Audio", GlassesAudio.output)
        }
        if (cinemaOn) sb.line(GOOD, "Cinema", "${Cinema.appName} ${if (Cinema.onGlasses) "sugli occhiali" else "sul desktop (senza occhiali: niente HDR)"} · ${Cinema.status}${if (Cinema.onGlasses) " · 3DoF: ${CinemaSpatial.status}" else ""}")
        val imu = GlassesImu.isStreaming()
        sb.line(
            if (imu && GlassesImu.pose.calibrated) GOOD else if (imu || PoseHub.glassesPresent) WARN else OFF,
            "Movimento testa",
            when {
                imu -> "occhiali, ${GlassesImu.pose.status}, ${fmt(GlassesImu.rateHz)} Hz"
                PoseHub.glassesPresent && running -> GlassesImu.status
                PoseHub.glassesPresent -> "occhiali, parte con il desktop"
                else -> PoseHub.sourceName()
            },
        )
        if (Prefs.seatLevel > 0) sb.line(
            if (FaceCamera.running && FaceCamera.seen > 0.8f) GOOD else WARN, "6DoF da seduti",
            if (!FaceCamera.running) (if (running) FaceCamera.status else "parte con il desktop")
            else "${FaceCamera.status}, ${(FaceCamera.seen * 100).toInt()}% del tempo, ${(FaceCamera.distance * 100).toInt()} cm",
        )
        if (glasses != null && Stereo.isSideBySide(glasses.mode.physicalWidth, glasses.mode.physicalHeight)) {
            sb.line(GOOD, "3D", if (Prefs.depth3d == 0) "acceso" else "acceso, 3D dal 2D ${DepthMap.LABELS[Prefs.depth3d]} (${DepthEngine.status})")
        }
        Temps.poll(this)
        val temps = Temps.text()
        if (temps.isNotEmpty()) sb.line(listOf(GOOD, WARN, HOT)[Temps.level()], "Temperature", temps)
        statusView.text = sb

        startButton.text = if (running) "Ferma desktop" else "Avvia desktop"
        startButton.backgroundTintList = ColorStateList.valueOf(if (running) STOP else ACCENT)
        previewNote.text = when {
            !running -> "Premi «Avvia desktop».\nSenza occhiali l'anteprima compare qui."
            glasses != null -> "Il desktop è sugli occhiali."
            padOpen -> "Anteprima nella schermata del mouse."
            else -> ""
        }
        for ((b, label) in toggleButtons) b.text = label()

        if (detailsBox.visibility == View.VISIBLE) {
            val p = GlassesImu.pose
            val a = p.accel
            val g = p.gyroDeg
            val ang = PoseHub.angles()
            val d = StringBuilder()
            d.append("Servizio: ${ShizukuBridge.status}; avvio proprio: ${SelfStart.status}\n")
            d.append("Desktop: ${DesktopSession.status}\n")
            d.append("Finestre: ${DesktopWindows.status}\n")
            for (w in DesktopWindows.windows.filter { it.visible && it.type == 1 }) {
                d.append("  #${w.taskId} ${w.pkg} ${if (w.mode == 5) "finestra" else "schermo intero"} ${w.bounds.toShortString()}\n")
            }
            d.append("Display occhiali: ${glasses?.let { "${it.displayId} ${it.name}, HDR ${hdrTypes(it)}" } ?: "-"}\n")
            val desk = if (deskId >= 0) displays.getDisplay(deskId) else null
            d.append("HDR desktop: ${desk?.let { hdrTypes(it) } ?: "-"}; telefono ${hdrTypes(displays.getDisplay(Display.DEFAULT_DISPLAY))}\n")
            d.append("IMU occhiali: ${GlassesImu.status} [${GlassesImu.transportMode}], ${fmt(GlassesImu.rateHz)} Hz, ${fmt(GlassesImu.temperature)} °C\n")
            d.append("Orologio occhiali: ${GlassesImu.clock.status}\n")
            d.append("Disegno ritardato: ${FramePacer.status}\n")
            d.append("Profondità: ${DepthEngine.status}, ${DepthEngine.lastMs.toInt()} ms\n")
            d.append("Ambiente: ${AmbientRoom.status}\n")
            d.append("Calibrazione: ${p.status}\n")
            d.append("acc ${fmt(a[0])} ${fmt(a[1])} ${fmt(a[2])}  giro ${fmt(g[0])} ${fmt(g[1])} ${fmt(g[2])}\n")
            d.append("Posa da: ${PoseHub.sourceName()}")
            if (ang != null) d.append("  imb ${fmt(ang[0])}° becc ${fmt(ang[1])}° roll ${fmt(ang[2])}°")
            d.append("\nSchermo ${Prefs.panelDeg.toInt()}°, campo visivo ${fmt(Prefs.hfovDeg)}°, previsione ${Prefs.predictionMs.toInt()} ms")
            if (Prefs.smoothFollow) d.append(", segui testa")
            if (Prefs.lockRoll) d.append(", rollio bloccato")
            if (Prefs.neckLevel > 0) d.append(if (Prefs.smoothFollow) ", profondità ferma (segui testa)" else ", profondità ${DEPTH[Prefs.neckLevel.coerceIn(0, 2)]}")
            d.append("\nMouse aereo: ${fmt(Prefs.airGain)} px/°, giroscopio ${fmt(AirMouse.rateHz)} Hz, touchpad ×${fmt(Prefs.touchSensitivity)}, colpetti sul retro ${AirMouse.backTaps}\n")
            d.append("Cursore: ${Cursor.x.toInt()}, ${Cursor.y.toInt()}")
            detailsView.text = d
        }
    }

    private fun fmt(v: Float) = String.format(Locale.ROOT, "%.1f", v)

    @Suppress("DEPRECATION")
    private fun hdrTypes(d: Display): String {
        val t = d.hdrCapabilities?.supportedHdrTypes ?: intArrayOf()
        if (t.isEmpty()) return "no"
        return t.joinToString(" ") {
            when (it) { 1 -> "Dolby Vision"; 2 -> "HDR10"; 3 -> "HLG"; 4 -> "HDR10+"; else -> "tipo $it" }
        }
    }

    // ------------------------------------------------------------------ mouse aereo / touchpad

    private fun openPad(air: Boolean) {
        if (!running) startAll()
        val opening = !padOpen
        padOpen = true
        if (opening) listenKeys(true)
        ui.removeCallbacks(tick)
        pad.airMode = air
        val black = findGlassesDisplay() != null
        pad.blackScreen = black
        padPreview.visibility = if (black) View.GONE else View.VISIBLE
        padLayer.visibility = View.VISIBLE
        // la pagina resta sotto: da tastiera non si devono poter premere i suoi pulsanti
        mainPage.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        mainPage.clearFocus()
        imeBar.visibility = if (!cinemaOn && imeVisible) View.VISIBLE else View.GONE
        AirMouse.paused = imeVisible
        if (air) AirMouse.start(this) else AirMouse.stop()
        updatePhonePoseState()
        // si prende in mano il mouse guardando davanti: lo schermo si mette lì
        if (opening && black && !cinemaOn) PoseHub.recenter()
        padLayer.requestApplyInsets()
        applyPhoneScreenPowerMode()
        if (wantRenderer()) showRenderer()
    }

    private fun closePad() {
        if (!padOpen) return
        if (cinemaOn) { exitCinema(); return }
        padOpen = false
        listenKeys(false)
        ui.removeCallbacks(refocus)
        AirMouse.paused = false
        AirMouse.stop()
        if (InputSender.dragging) InputSender.dragEnd()
        imeBar.visibility = View.GONE
        padLayer.visibility = View.GONE
        mainPage.descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        applyPhoneScreenPowerMode()
        if (wantRenderer()) showRenderer()
        scheduleTickIfNeeded()
    }

    /** Il renderer 3DoF serve, tranne quando la modalità cinema occupa gli occhiali. */
    private fun wantRenderer() = running && presentation == null && !leavingCinema && !(cinemaOn && Cinema.onGlasses)

    // ------------------------------------------------------------------ modalità cinema

    private fun chooseCinemaApp() {
        val pm = packageManager
        val known = listOf(
            "com.google.android.youtube" to "YouTube",
            "com.netflix.mediaclient" to "Netflix",
            "com.amazon.avod.thirdpartyclient" to "Prime Video",
            "com.disney.disneyplus" to "Disney+",
            "com.apple.atve.androidtv.appletv" to "Apple TV",
            "it.rainet.playrai" to "RaiPlay",
            "it.mediaset.lab.player.mediasetplay" to "Mediaset Infinity",
            "com.dazn" to "DAZN",
            "it.sky.anywhere" to "NOW",
            "com.plexapp.android" to "Plex",
            "org.videolan.vlc" to "VLC",
        ).filter { pm.getLaunchIntentForPackage(it.first) != null }
        val labels = known.map { it.second } + "Altra app…"
        AlertDialog.Builder(this)
            .setTitle("Cosa vuoi guardare?")
            .setItems(labels.toTypedArray()) { _, i ->
                if (i < known.size) startCinema(known[i].first, known[i].second) else chooseAnyApp()
            }
            .show()
    }

    private fun chooseAnyApp() {
        val pm = packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName != packageName }
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase(Locale.ROOT) }
        AlertDialog.Builder(this)
            .setTitle("Scegli l'app")
            .setItems(apps.map { it.second }.toTypedArray()) { _, i -> startCinema(apps[i].first, apps[i].second) }
            .show()
    }

    private fun cancelPendingCinema() {
        pendingCinemaRetry?.let { ui.removeCallbacks(it) }
        pendingCinemaRetry = null
    }

    private fun startCinema(pkg: String, name: String, attempt: Int = 0) {
        cancelPendingCinema()
        val component = packageManager.getLaunchIntentForPackage(pkg)?.component?.flattenToShortString() ?: return
        if (!running) {
            if (attempt > 0) return // l'utente ha fermato il desktop mentre aspettava
            startAll()
        }
        val glasses = findGlassesDisplay()
        val target = glasses ?: DesktopSession.displayId.takeIf { it >= 0 }?.let { displays.getDisplay(it) }
        if (target == null) {
            if (attempt >= MAX_CINEMA_RETRIES) {
                updateStatus()
                return
            }
            val retry = Runnable { startCinema(pkg, name, attempt + 1) }
            pendingCinemaRetry = retry
            ui.postDelayed(retry, 800)
            return
        }
        cinemaOn = true
        cinemaHome = -1
        // con gli occhiali la Presentation 3DoF lascia il posto all'app video
        if (glasses != null) hideRenderer()
        Cinema.start(this, target, glasses != null, pkg, component, name)
        setCinemaPad(Prefs.cinemaAir)
        cinemaBar.visibility = View.VISIBLE
        cinemaMode.visibility = if (glasses != null) View.VISIBLE else View.GONE
        if (glasses != null) setCinema3dof(Prefs.cinema3dof)
    }

    /** Schermo del desktop da cui arriva il video; -1 = Cinema aperto dal pulsante. */
    private var cinemaHome = -1
    private var cinemaPkg = ""
    private var leave = VideoWatch.Leave()

    private fun glassesIn3d() = findGlassesDisplay()?.mode?.let { Stereo.isSideBySide(it.physicalWidth, it.physicalHeight) } == true

    /** Un video è andato a schermo intero sul desktop: lo stesso video, senza riavviarlo, passa nel Cinema. */
    private fun startCinemaFromDesktop(pkg: String, task: Int, from: Int) {
        val glasses = findGlassesDisplay()
        // in 3D ogni occhio vede metà schermo: il video resta sul desktop, che sa dividerlo
        if (!running || cinemaOn || leavingCinema || imeVisible || glasses == null || glassesIn3d()) return
        val name = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Throwable) { pkg }
        Log.i(TAG, "$name a schermo intero (finestra $task, display $from): Cinema")
        val aside = DesktopSession.active.place != Place.CENTER
        cancelPendingCinema()
        cinemaHome = from
        cinemaPkg = pkg
        leave = VideoWatch.Leave()
        cinemaOn = true
        hideRenderer()
        Cinema.start(this, glasses, true, pkg, "", name, moveOnly = true)
        setCinemaPad(Prefs.cinemaAir)
        cinemaBar.visibility = View.VISIBLE
        cinemaMode.visibility = View.VISIBLE
        setCinema3dof(Prefs.cinema3dof)
        // si sta già guardando il video: ci si ricentra solo se era su uno schermo di lato
        ui.removeCallbacks(cinemaRecenter)
        if (aside) ui.postDelayed(cinemaRecenter, 300)
    }

    /** Chiuso lo schermo intero nel lettore, il video partito dal desktop ci torna. */
    private fun watchCinemaEnd() {
        if (!cinemaOn || cinemaHome < 0 || !Cinema.onGlasses) return
        val id = Cinema.displayId
        val pkg = cinemaPkg
        keyWorker.execute {
            val svc = ShizukuBridge.service ?: return@execute
            val hiding = pkg in VideoWatch.hidingBars(svc, id)
            ui.post { if (cinemaOn && cinemaHome >= 0 && Cinema.displayId == id && leave.tick(hiding)) exitCinema() }
        }
    }

    /** Cinema fermo nello spazio (copia che segue la testa) o fisso davanti agli occhi. */
    /** Nel Cinema: cursore col telefono o col dito. Il pulsante mostra l'altra scelta. */
    private fun setCinemaPad(air: Boolean) {
        if (Prefs.cinemaAir != air) {
            Prefs.cinemaAir = air
            Prefs.save()
        }
        cinemaPad.text = if (air) "Touch" else "Aereo"
        openPad(air)
    }

    private fun setCinema3dof(on: Boolean) {
        if (Prefs.cinema3dof != on) {
            Prefs.cinema3dof = on
            Prefs.save()
        }
        cinemaMode.text = if (on) "3DoF ●" else "3DoF ○"
        ui.removeCallbacks(cinemaRecenter)
        // in 3D il video affiancato va mostrato intero, com'è
        if (!on || !cinemaOn || !Cinema.onGlasses || glassesIn3d()) {
            CinemaSpatial.stop()
            return
        }
        CinemaSpatial.start(Cinema.displayId, Cursor.width.toInt(), Cursor.height.toInt())
        // il tempo di alzare gli occhi dal telefono
        ui.postDelayed(cinemaRecenter, 2500)
    }

    private val cinemaRecenter = Runnable { if (cinemaOn) PoseHub.recenter() }

    private fun exitCinema() {
        cancelPendingCinema()
        if (!cinemaOn) return
        ui.removeCallbacks(cinemaRecenter)
        CinemaSpatial.stop()
        val home = cinemaHome
        cinemaHome = -1
        if (home >= 0) VideoWatch.disarm(Cinema.taskId)
        // lo schermo da cui veniva può essere stato tolto nel frattempo
        Cinema.stop(if (home < 0) -1 else DesktopSession.screens.firstOrNull { it.displayId == home }?.displayId ?: DesktopSession.displayId)
        cinemaOn = false
        cinemaBar.visibility = View.GONE
        leavingCinema = true
        closePad()
        presentationFailures = 0
        focusPhone {
            leavingCinema = false
            if (wantRenderer()) showRenderer()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (padOpen) closePad()
        else @Suppress("DEPRECATION") super.onBackPressed()
    }

    /** Un tasto del joypad è arrivato qui invece che al gioco: il fuoco passa al gioco, qui non fa niente. */
    private fun strayGamepad() {
        if (!running || imeVisible) return
        ui.removeCallbacks(refocus)
        Gamepad.handOver("tasto arrivato all'app")
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (running && Gamepad.isFrom(event)) {
            strayGamepad()
            return true
        }
        return super.dispatchGenericMotionEvent(event)
    }

    /** Con il mouse aperto: Volume − = clic sinistro (tenuto = trascina), Volume + = clic destro. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // B = Indietro e A = OK: chiudevano il mouse e premevano «Ferma desktop»
        if (running && Gamepad.isFrom(event)) {
            strayGamepad()
            return true
        }
        if (volumeIsMouse() &&
            (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || event.keyCode == KeyEvent.KEYCODE_VOLUME_UP)
        ) {
            volumeKeySeen = SystemClock.uptimeMillis()
            // se il servizio legge già i tasti, qui basta non far cambiare il volume
            if (!directKeys && event.repeatCount == 0) {
                volumeButton(event.keyCode == KeyEvent.KEYCODE_VOLUME_UP, event.action == KeyEvent.ACTION_DOWN)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** In modalità cinema o con la tastiera aperta i tasti volume restano il volume. */
    private fun volumeIsMouse() = padOpen && resumed && !cinemaOn && !imeVisible

    private fun volumeButton(up: Boolean, down: Boolean) {
        // il dito sul tasto fa sobbalzare il telefono: cursore fermo un attimo, e non è un colpetto sul retro
        AirMouse.noteInput()
        AirMouse.freeze(120)
        if (!up) {
            if (down) {
                AirMouse.buttonHeld = true
                InputSender.dragStart()
            } else {
                InputSender.dragEnd()
                AirMouse.buttonHeld = false
            }
        } else if (!down) {
            InputSender.click(MotionEvent.BUTTON_SECONDARY)
        }
        if (!down) pad.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
    }

    // Dopo un clic il fuoco è sul desktop virtuale e Android manda lì i tasti volume: cambiava il volume invece di
    // cliccare. Il servizio li legge direttamente, e poco dopo ogni clic il fuoco torna qui (non mentre si scrive).
    @Volatile private var directKeys = false
    private var volumeKeySeen = 0L
    private var volumeKeyDown = 0L
    private var keptVolume = -1
    private val audio by lazy { getSystemService(AudioManager::class.java) }

    private val keyListener = object : IKeyListener.Stub() {
        override fun onVolumeKey(up: Boolean, down: Boolean) {
            ui.post {
                if (!volumeIsMouse()) return@post
                volumeButton(up, down)
                if (down) volumeKeyDown = SystemClock.uptimeMillis()
                else ui.postDelayed({ undoVolumeChange() }, 120)
            }
        }
    }

    /** Il tasto è arrivato al sistema e non qui: il volume torna com'era. */
    private fun undoVolumeChange() {
        if (volumeKeySeen >= volumeKeyDown - 100 || keptVolume < 0) return
        try {
            if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) != keptVolume) {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, keptVolume, 0)
                Log.i(TAG, "volume rimesso a $keptVolume")
            }
        } catch (_: Throwable) {
        }
    }

    private fun listenKeys(on: Boolean) {
        directKeys = false
        if (on) keptVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        keyWorker.execute {
            val r = try { ShizukuBridge.service?.listenVolumeKeys(if (on) keyListener else null) } catch (t: Throwable) { "$t" }
            directKeys = on && r == "ok"
            if (on) Log.i(TAG, "tasti volume diretti: $r")
        }
    }

    private val keyWorker = java.util.concurrent.Executors.newSingleThreadExecutor()

    private val refocus = Runnable {
        if (!padOpen || cinemaOn) return@Runnable
        // col joypad il fuoco resta dov'è stato fatto il clic (il gioco, o un menu che altrimenti si chiuderebbe):
        // i tasti volume li legge comunque il servizio
        if (directKeys && Gamepad.connected()) {
            keptVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            return@Runnable
        }
        val task = taskId
        keyWorker.execute {
            val r = try { ShizukuBridge.service?.focusPhone(task) } catch (t: Throwable) { "$t" }
            if (r != "ok") Log.i(TAG, "fuoco dopo il clic: $r")
            ui.post { if (padOpen) keptVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC) }
        }
    }

    // ------------------------------------------------------------------ avvio / arresto

    private fun startAll() {
        if (running) return
        running = true
        DesktopSession.prepare()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ShizukuBridge.connect()
        permissionAskedFor = null
        presentationFailures = 0
        startImu()
        updateFaceCamera()
        PoseLog.start(this)
        updatePhonePoseState()
        Recenter.showNotification(this)
        showRenderer()
        ui.removeCallbacks(keepAlive)
        ui.postDelayed(keepAlive, 1000)
        scheduleTickIfNeeded()
    }

    private fun stopAll() {
        cancelPendingCinema()
        if (!running) return
        exitCinema()
        running = false
        Recenter.hideNotification(this)
        ui.removeCallbacks(keepAlive)
        closePad()
        hideRenderer()
        DesktopSession.stop()
        GlassesImu.stop()
        FaceCamera.stop()
        phonePose.stop()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        scheduleTickIfNeeded()
    }

    private fun findGlassesDisplay(): Display? = GlassesDisplay.find(displays)

    private fun showRenderer() {
        hideRenderer()
        val glasses = findGlassesDisplay()
        if (glasses == null) {
            showPreview()
            return
        }
        val r = SpatialRenderer(applicationContext)
        val p = SpatialPresentation(this, glasses, r)
        try {
            p.show()
        } catch (t: Throwable) {
            // Appena collegati, il sistema può rifiutare la finestra sugli occhiali
            // (InvalidDisplayException, l'app si chiudeva): ci riprova keepAlive.
            presentationFailures++
            Log.w(TAG, "schermo sugli occhiali rifiutato ($presentationFailures): ${t.message}")
            r.release()
            showPreview()
            focusPhone()
            return
        }
        presentationFailures = 0
        renderer = r
        presentation = p
        p.setOnDismissListener { if (running && presentation === p) ui.post { showRenderer() } }
    }

    /**
     * Android accetta la finestra 3DoF sugli occhiali solo se il fuoco è su questa attività, non se è rimasto
     * sull'app che stava sugli occhiali (dopo il cinema). Il prossimo tentativo lo fa keepAlive o chi chiama.
     */
    private fun focusPhone(then: (() -> Unit)? = null) {
        val task = taskId
        Thread {
            val r = try { ShizukuBridge.service?.focusTask(task) } catch (t: Throwable) { t }
            Log.i(TAG, "fuoco sul telefono: $r")
            if (then != null) ui.postDelayed(then, 150)
        }.start()
    }

    private fun showPreview() {
        val r = SpatialRenderer(applicationContext)
        renderer = r
        val view = GLSurfaceView(this).apply {
            setEGLContextClientVersion(3)
            preserveEGLContextOnPause = true
            setRenderer(r)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
        previewView = view
        // l'anteprima va dove si guarda: nella schermata del mouse se è aperta
        val host = if (padOpen) padPreview else previewBox
        host.addView(view, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
        ))
    }

    private fun hideRenderer() {
        val r = renderer
        renderer = null
        presentation?.let {
            presentation = null
            it.dismiss()
        }
        previewView?.let { v ->
            if (r != null) v.queueEvent { r.release() }
            v.onPause()
            (v.parent as? ViewGroup)?.removeView(v)
        }
        previewView = null
        r?.release()
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {
            if (!running) return
            // Occhiali collegati mentre il desktop è già attivo: avvia subito anche l'IMU USB.
            if (!GlassesImu.isRunning()) startImu()
            updatePhonePoseState()
            // Occhiali collegati mentre l'anteprima è sul telefono: passa agli occhiali.
            if (wantRenderer() && findGlassesDisplay() != null && !cinemaOn) {
                showRenderer()
                if (padOpen) openPad(pad.airMode)
            }
        }

        // Occhiali scollegati: la Presentation si chiude da sola e il suo listener torna all'anteprima.
        override fun onDisplayRemoved(displayId: Int) {
            if (cinemaOn && Cinema.onGlasses && displayId == Cinema.displayId) exitCinema()
            updatePhonePoseState()
            if (padOpen) {
                ui.postDelayed({
                    if (!padOpen) return@postDelayed
                    val black = findGlassesDisplay() != null
                    pad.blackScreen = black
                    padPreview.visibility = if (black) View.GONE else View.VISIBLE
                    applyPhoneScreenPowerMode()
                    if (wantRenderer() && previewView == null) showRenderer()
                }, 300)
            }
        }

        override fun onDisplayChanged(displayId: Int) {}
    }

    // ------------------------------------------------------------------ USB

    private fun startImu() {
        val dev = GlassesImu.find(usb)
        if (dev == null) {
            GlassesImu.status = "occhiali RayNeo non trovati su USB"
            return
        }
        if (usb.hasPermission(dev)) {
            GlassesImu.start(this, dev)
            updatePhonePoseState()
            ui.postDelayed({ updatePhonePoseState() }, 1500)
        } else {
            val pi = PendingIntent.getBroadcast(
                this, 0, Intent(ACTION_USB_PERMISSION).setPackage(packageName), PendingIntent.FLAG_MUTABLE,
            )
            if (permissionAskedFor == dev.deviceName) return
            permissionAskedFor = dev.deviceName
            usb.requestPermission(dev, pi)
            GlassesImu.status = "in attesa del permesso USB"
        }
    }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val dev = deviceFrom(intent)
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                        if (running && !GlassesImu.isRunning()) startImu()
                    } else {
                        GlassesImu.status = "permesso USB negato"
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    if (dev != null && dev.vendorId == GlassesImu.VID && dev.productId == GlassesImu.PID) {
                        GlassesImu.stop()
                        GlassesImu.status = "occhiali scollegati"
                        updatePhonePoseState()
                    }
                }
            }
        }
    }

    /**
     * Messa a punto dal PC: `adb shell am broadcast -a com.rayneodex.RECORD --ei secs 30` registra i sensori degli
     * occhiali in Android/data/com.rayneodex/files/imu.csv. Solo adb può inviarlo (permesso DUMP).
     */
    private val recordReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == "com.rayneodex.SPATIAL") return trySpatial(intent)
            val dir = getExternalFilesDir(null) ?: return
            GlassesImu.record(java.io.File(dir, "imu.csv"), intent.getIntExtra("secs", 30))
        }
    }

    /**
     * Prova dal PC del Cinema in 3DoF su un display qualsiasi, per qualche secondo e con la testa in una posa fissa:
     * `am broadcast -a com.rayneodex.SPATIAL --ei display 0 --ei secs 10 --ef yaw 10 --ef pitch 0 --ef roll 5`.
     */
    private fun trySpatial(intent: Intent) {
        val d = displays.getDisplay(intent.getIntExtra("display", -1)) ?: return
        val m = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        d.getRealMetrics(m)
        fun rad(k: String) = Math.toRadians(intent.getFloatExtra(k, 0f).toDouble()).toFloat()
        CinemaSpatial.testHead = if (!intent.hasExtra("yaw")) null
        else FloatArray(9).also { Quat.fromRotationVector(rad("pitch"), rad("yaw"), rad("roll")).toMatrix(it) }
        CinemaSpatial.testStraight = intent.getBooleanExtra("straight", false)
        CinemaSpatial.start(d.displayId, m.widthPixels, m.heightPixels)
        ui.postDelayed({
            CinemaSpatial.testHead = null
            CinemaSpatial.testStraight = false
            if (!(cinemaOn && Cinema.onGlasses)) CinemaSpatial.stop()
        }, intent.getIntExtra("secs", 10).coerceIn(1, 120) * 1000L)
    }

    @Suppress("UnspecifiedRegisterReceiverFlag")
    private fun registerRecordReceiver() {
        val filter = IntentFilter("com.rayneodex.RECORD").apply { addAction("com.rayneodex.SPATIAL") }
        val perm = android.Manifest.permission.DUMP
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(recordReceiver, filter, perm, null, Context.RECEIVER_EXPORTED)
        else registerReceiver(recordReceiver, filter, perm, null)
    }

    @Suppress("DEPRECATION")
    private fun deviceFrom(intent: Intent): UsbDevice? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        else intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)

    @Suppress("UnspecifiedRegisterReceiverFlag")
    private fun registerUsbReceiver(filter: IntentFilter) {
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(usbReceiver, filter)
    }

    companion object {
        /** La schermata aperta per ultima: è lei che risponde a pulsanti e tasti. */
        private var current: MainActivity? = null

        /** Attesa dopo un clic prima di riprendere il fuoco: il tempo di aprire la tastiera se si è toccato un campo. */
        private const val REFOCUS_MS = 600L

        private const val TAG = "RayNeoDesk"
        private const val ACTION_USB_PERMISSION = "com.rayneodex.USB_PERMISSION"
        private const val MAX_CINEMA_RETRIES = 10
        private val SIZES = listOf("grandi", "normali", "piccole (schermi in 4K)")
        private const val CAMERA_REQUEST = 2
        private val SEAT = listOf("spento", "naturale", "accentuato")
        private val DEPTH = listOf("no", "naturale", "accentuata")
        private val ACCENT = Color.rgb(46, 110, 230)
        private val CINEMA = Color.rgb(150, 60, 200)
        private val HOT = Color.rgb(230, 70, 60)
        private val STOP = Color.rgb(170, 50, 45)
        private val BUTTON = Color.rgb(44, 46, 54)
        private val GREY = Color.rgb(140, 140, 150)
        private val GOOD = Color.rgb(76, 175, 80)
        private val WARN = Color.rgb(255, 179, 0)
        private val OFF = Color.rgb(110, 110, 115)
    }
}
