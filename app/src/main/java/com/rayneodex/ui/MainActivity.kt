package com.rayneodex.ui

import kotlin.math.roundToInt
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
import com.rayneodex.Languages
import com.rayneodex.Prefs
import com.rayneodex.Temps
import com.rayneodex.desktop.AirMouse
import com.rayneodex.desktop.Cinema
import com.rayneodex.desktop.CinemaSafety
import com.rayneodex.desktop.Cursor
import com.rayneodex.desktop.DesktopSession
import com.rayneodex.desktop.DesktopWindows
import com.rayneodex.desktop.Gamepad
import com.rayneodex.desktop.GlassesAudio
import com.rayneodex.desktop.HoloDesk
import com.rayneodex.desktop.LookAhead
import com.rayneodex.desktop.GameLook
import com.rayneodex.desktop.InputSender
import com.rayneodex.desktop.PadMouse
import com.rayneodex.desktop.PcControl
import com.rayneodex.desktop.Place
import com.rayneodex.desktop.ScreenButtons
import com.rayneodex.desktop.VideoWatch
import com.rayneodex.desktop.GlassesSize
import com.rayneodex.hands.CameraSpot
import com.rayneodex.hands.HandInput
import com.rayneodex.pose.ArCore
import com.rayneodex.pose.FaceCamera
import com.rayneodex.pose.PocketSense
import com.rayneodex.pose.WalkCoach.Say
import com.rayneodex.shown
import com.rayneodex.R
import com.rayneodex.tr
import com.rayneodex.pose.PhonePose
import com.rayneodex.math.Quat
import com.rayneodex.pose.PoseHub
import com.rayneodex.pose.PoseLog
import com.rayneodex.render.AmbientRoom
import com.rayneodex.render.CinemaSpatial
import com.rayneodex.render.DepthEngine
import com.rayneodex.render.DepthMap
import com.rayneodex.render.FramePacer
import com.rayneodex.render.HdrVeil
import com.rayneodex.render.SpatialPresentation
import com.rayneodex.render.SpatialRenderer
import com.rayneodex.render.Stereo
import com.rayneodex.shizuku.PcAct
import com.rayneodex.shizuku.SelfStart
import com.rayneodex.shizuku.ShizukuBridge
import com.rayneodex.usb.GlassesImu
import com.rayneodex.usb.GlassesModel
import java.util.Locale

/**
 * Schermata principale: avvio, stato, comandi e impostazioni.
 * "Mouse aereo" e "Touchpad" aprono una superficie nera a tutto schermo per comandare il desktop.
 * Con gli occhiali collegati il desktop va sugli occhiali in 3DoF; senza occhiali c'è un'anteprima
 * qui sul telefono, mossa dai sensori del telefono.
 */
class MainActivity : Activity(), MenuHost, HomePage.Actions {
    private lateinit var usb: UsbManager
    private lateinit var displays: DisplayManager
    private val ui = Handler(Looper.getMainLooper())

    // schermata principale
    private lateinit var root: FrameLayout
    private lateinit var mainPage: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var navBar: LinearLayout
    private lateinit var home: HomePage
    private lateinit var settings: SettingsPage
    private lateinit var guide: GuidePage
    private val kit by lazy { Kit(this) }
    private lateinit var menus: Menus
    private var tour: Tour? = null
    /** Testi dei pulsanti che restano, da riscrivere cambiando lingua. */
    private val labels = ArrayList<Pair<Button, () -> String>>()
    /** Pagina in basso: 0 inizio, 1 impostazioni, 2 guida; [group] = argomento aperto nelle impostazioni, -1 = elenco. */
    private var tab = 0
    private var group = -1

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
        com.rayneodex.hands.WatchLink.sync(this)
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
            clickedAt = SystemClock.uptimeMillis()
            PcControl.aim()
            ui.removeCallbacks(refocus)
            ui.postDelayed(refocus, REFOCUS_MS)
        }
        PcControl.onAct = { a ->
            ui.post {
                when (a) {
                    PcAct.LOUDER -> volume(true)
                    PcAct.QUIETER -> volume(false)
                    PcAct.PLAY -> if (cinemaOn) Cinema.key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) else DesktopSession.key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                    else -> if (cinemaOn && (a == PcAct.FULLSCREEN || a == PcAct.CLOSE)) exitCinema()
                }
            }
        }
        Gamepad.onStray = { ui.post { strayGamepad() } }
        VideoWatch.onVideo = { pkg, task, from -> ui.post { startCinemaFromDesktop(pkg, task, from) } }
        ShizukuBridge.onReady = { ui.post { if (padOpen) listenKeys(true); PcControl.refresh(); PadMouse.refresh() } }
        PadMouse.onTake = { now -> ui.post { padTaken(now) } }
        buildUi()

        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        registerUsbReceiver(filter)
        registerRecordReceiver()
        displays.registerDisplayListener(displayListener, ui)
        ShizukuBridge.connect()
        if (!Prefs.tourDone) startTour() else askNotifications() // il permesso non deve coprire il benvenuto
    }

    private fun askNotifications() {
        val notify = "android.permission.POST_NOTIFICATIONS"
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(notify) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(notify), 1)
        }
    }

    // ------------------------------------------------------------------ tutorial

    private fun startTour() {
        if (tour != null) return
        tab = 0; group = -1
        showPage()
        mainPage.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        tour = Tour(kit, tourHost).also {
            root.addView(it, FrameLayout.LayoutParams(Kit.MATCH, Kit.MATCH))
            it.requestApplyInsets()
        }
    }

    private fun endTour(ask: Boolean = true) {
        val t = tour ?: return
        tour = null
        root.removeView(t)
        mainPage.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        home.touring = false
        val first = !Prefs.tourDone
        Prefs.tourDone = true
        Prefs.save()
        showPage()
        if (first && ask) askNotifications()
    }

    private val tourHost = object : Tour.Host {
        override fun chooseLanguage() = language()
        override fun service() = ShizukuBridge.service != null
        override fun glasses() = findGlassesDisplay() != null
        override fun running() = running
        override fun spots(): List<Tour.Spot> {
            home.touring = true
            updateStatus()
            return home.spots(navBar)
        }
        override fun reveal(v: View, then: () -> Unit) {
            // prima si misura la pagina, appena resa visibile per intero
            scroll.post {
                val r = android.graphics.Rect(0, 0, v.width, v.height)
                if (generateSequence(v.parent) { it.parent }.any { it === scroll }) {
                    scroll.offsetDescendantRectToMyCoords(v, r)
                    scroll.scrollTo(0, Tour.scrollFor(r.top, r.bottom, scroll.height, dp(20)))
                }
                scroll.post(then)
            }
        }
        override fun tourPair() { endTour(ask = false); startPairing() } // lo chiede già l'associazione
        override fun tourStart() { endTour(); if (!running) startAll() }
        override fun tourEnd() = endTour()
    }

    /** Quello che accompagna un messaggio, scritto per intero nella scheda prima di inviarlo. */
    private fun feedbackInfo(): String {
        val d = findGlassesDisplay()
        return listOf(
            "Real Dex for Glasses ${com.rayneodex.BuildConfig.VERSION_NAME}, ${Languages.current}",
            "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}",
            "Glasses: " + if (d == null && GlassesImu.find(usb) == null) "-" else
                "${if (GlassesImu.find(usb) != null) GlassesModel.of(GlassesImu.find(usb))?.label else "?"}" + (d?.let { ", ${it.mode.physicalWidth}x${it.mode.physicalHeight}@${it.mode.refreshRate.toInt()}" } ?: ""),
        ).joinToString("\n")
    }

    override fun feedback() {
        tab = 2; group = -1
        showPage()
        val f = guide.feedback ?: return
        scroll.postDelayed({
            val r = android.graphics.Rect(0, 0, f.width, f.height)
            if (f.isAttachedToWindow) { scroll.offsetDescendantRectToMyCoords(f, r); scroll.smoothScrollTo(0, r.top - dp(12)) }
        }, 80)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == CAMERA_REQUEST) {
            if (!FaceCamera.allowed(this)) {
                handsWanted = false
                walkWanted = 0L
                Prefs.seatLevel = 0
                Prefs.save()
                showPage(true)
            } else if (handsWanted) startHands()
            else if (walkWanted != 0L) startWalk()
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
        // si torna dalla schermata di Google che installa ARCore
        val waited = SystemClock.elapsedRealtime() - walkWanted
        if (walkWanted != 0L && walkAway && FaceCamera.allowed(this)) when (ArCore.install(this, false)) {
            ArCore.State.READY -> { walkWanted = 0L; if (waited < 300_000) startWalk() }
            ArCore.State.MISSING -> {}
            else -> {
                walkWanted = 0L
                android.widget.Toast.makeText(this, shown(com.rayneodex.pose.ArBody.NOT_READY), android.widget.Toast.LENGTH_LONG).show()
            }
        }
        updateFaceCamera()
        scheduleTickIfNeeded()
        updatePhonePoseState()
    }

    override fun onPause() {
        super.onPause()
        walkAway = true
        resumed = false
        FaceCamera.stop()
        ui.removeCallbacks(tick)
        AirMouse.touching = false
        AirMouse.twoFingers = false
        AirMouse.buttonHeld = false
        if (InputSender.dragging) InputSender.dragEnd()
        // un'app lenta ad aprirsi può finire davanti a questa schermata dopo il controllo di [refocus]
        if (padOpen && SystemClock.uptimeMillis() - clickedAt < STRAY_MS) ui.postDelayed({
            if (!isDestroyed && !resumed && padOpen && !cinemaOn && !leavingCinema) keyWorker.execute { bringStray(taskId) }
        }, 400)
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
            PcControl.onAct = null
            PadMouse.onTake = null
            VideoWatch.onVideo = null
            FaceCamera.stop()
            ShizukuBridge.onReady = null
        }
        keyWorker.shutdown()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ interfaccia

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** Tutto quello che contiene testi. */
    private fun buildPages() {
        menus = Menus(this)
        home = HomePage(kit, this)
        settings = SettingsPage(kit, menus.settings(), ::recenterSoon, ::startTour) { group = it; showPage() }
        guide = GuidePage(kit, ::feedbackInfo, ::startTour) { guidedTest() }
        HoloDesk.resources = resources
        HoloDesk.pages = menus.holo()
        HoloDesk.cinemaPages = menus.holoCinema()
        HoloDesk.toggles = menus.quick()
        HoloDesk.slides = menus.slides()
        HoloDesk.dockStart = menus.dockStart()
        HoloDesk.dockEnd = menus.dockEnd()
        HoloDesk.windows = apps::open
        HoloDesk.openApp = apps::launch
        HoloDesk.onShow = apps::refresh
    }

    /** Non si ricrea la schermata: fermerebbe il desktop. */
    override fun languageChanged() {
        Prefs.save()
        buildPages()
        for ((b, text) in labels) b.text = text()
        showPage(true)
        tour?.rebuild()
        pad.invalidate()
        // l'anteprima senza occhiali stava nella pagina di prima
        if (running && previewView != null && !padOpen) showRenderer()
        if (running) {
            Recenter.hideNotification(this)
            Recenter.showNotification(this)
        }
    }

    override fun language() {
        val codes = Languages.NAMES.keys.toList()
        AlertDialog.Builder(this).setTitle("Language")
            .setItems(Languages.NAMES.values.toTypedArray()) { _, i -> Prefs.language = codes[i]; languageChanged() }
            .show()
    }

    private fun buildUi() {
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        buildPages()
        scroll = ScrollView(this).apply { isFillViewport = true }
        navBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.rgb(14, 7, 4))
        }
        mainPage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Kit.BACK)
            addView(scroll, LinearLayout.LayoutParams(Kit.MATCH, 0, 1f))
            addView(navBar, LinearLayout.LayoutParams(Kit.MATCH, dp(64)))
        }
        showPage()
        root.addView(mainPage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        HoloDesk.post = { ui.post(it) }
        HoloDesk.onHide = { window.insetsController?.hide(WindowInsets.Type.ime()) }
        HoloDesk.info = {
            val left = getSystemService(android.os.BatteryManager::class.java)?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 0
            listOf(if (left in 1..100) tr("Batteria", "Battery") + " $left%" else "", Temps.brief()).filter { it.isNotEmpty() }.joinToString("  ·  ")
        }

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
            onRecenter = { recenter() },
            onMenu = { HoloDesk.toggle() },
        )

        // barra tasti rapidi sopra la tastiera (compare solo quando la tastiera Samsung si apre sul telefono)
        imeBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setBackgroundColor(Color.rgb(20, 11, 7))
            setPadding(dp(4), dp(4), dp(4), dp(4))
            fun k(t: String, a: () -> Unit) = addView(button(t, a).apply {
                backgroundTintList = ColorStateList.valueOf(Color.rgb(44, 37, 37))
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
            k(tr("Copia", "Copy")) { DesktopSession.key(KeyEvent.KEYCODE_C, KeyEvent.META_CTRL_ON) }
            labels += (getChildAt(childCount - 1) as Button) to { tr("Copia", "Copy") }
            k(tr("Incolla", "Paste")) { DesktopSession.key(KeyEvent.KEYCODE_V, KeyEvent.META_CTRL_ON) }
            labels += (getChildAt(childCount - 1) as Button) to { tr("Incolla", "Paste") }
            k("✕") { window.insetsController?.hide(WindowInsets.Type.ime()) }
        }

        // telecomando della modalità cinema (tasti scuri: con gli occhiali lo schermo è al minimo)
        cinemaBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(dp(6), dp(6), dp(6), dp(10))
            fun b(t: String, a: () -> Unit) = addView(button(t, a).apply {
                backgroundTintList = ColorStateList.valueOf(Color.rgb(33, 23, 18))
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
            b(tr("Esci", "Exit")) { exitCinema() }
            labels += (getChildAt(childCount - 1) as Button) to { tr("Esci", "Exit") }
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
            // con la tastiera aperta il campo per scrivermi deve restare in vista
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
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
        if (HandInput.enabled || PadMouse.pointing) if (imeVisible) HoloDesk.showKeyboard() else HoloDesk.hideKeyboard()
        AirMouse.paused = imeVisible
        imeBar.visibility = if (padOpen && !cinemaOn && imeVisible) View.VISIBLE else View.GONE
        applyPhoneScreenPowerMode()
    }

    /** Luminosità e frequenza schermo telefono: minimo assoluto su OLED nero, normali con tastiera o pagina principale. */
    private fun applyPhoneScreenPowerMode() {
        // con le mani si scrive sulla tastiera negli occhiali: quella sul telefono può restare al buio
        val blackIdle = padOpen && pad.blackScreen && joypad == null && (!imeVisible || HandInput.enabled || PadMouse.pointing)
        window.insetsController?.let {
            if (padOpen && !imeVisible) {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                it.show(WindowInsets.Type.systemBars())
            }
        }
        val attrs = window.attributes
        attrs.screenBrightness = if (blackIdle) 0.01f else if (joypad != null) 0.2f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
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

    private fun button(text: String, action: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 13f
        minHeight = dp(52)
        backgroundTintList = ColorStateList.valueOf(BUTTON)
        setTextColor(Color.WHITE)
        setOnClickListener { action() }
    }

    /** Ridisegna la pagina aperta; [keep] = resta alla stessa altezza (è cambiato solo un valore). */
    private fun showPage(keep: Boolean = false) {
        val at = if (keep) scroll.scrollY else 0
        scroll.removeAllViews()
        scroll.addView(when {
            tab == 1 && group >= 0 -> settings.page(group, { group = -1; showPage() }) { showPage(true) }
            tab == 1 -> settings.list()
            tab == 2 -> guide.view { showPage(true) }
            else -> home.view
        })
        scroll.post { scroll.scrollTo(0, at) }
        navBar.removeAllViews()
        for ((i, n) in listOf(tr("Inizio", "Home"), tr("Impostazioni", "Settings"), tr("Guida", "Guide")).withIndex()) {
            val on = i == tab
            navBar.addView(kit.flat(kit.column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                isSelected = on
                contentDescription = n
                // la luce accesa sopra a dove ci si trova
                addView(View(this@MainActivity).apply { if (on) setBackgroundColor(Kit.GLOW) }, LinearLayout.LayoutParams(Kit.MATCH, dp(3)))
                addView(kit.icon(listOf(R.drawable.ic_home, R.drawable.ic_settings, R.drawable.ic_help)[i], 22, if (on) Kit.ACCENT_TEXT else Kit.MUTED).apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(8) })
                addView(kit.text(n, 13f, if (on) Kit.ACCENT_TEXT else Kit.MUTED, on).apply { gravity = Gravity.CENTER; setPadding(0, dp(3), 0, 0) })
            }) { tab = i; group = -1; showPage() }, LinearLayout.LayoutParams(0, Kit.MATCH, 1f))
        }
        updateStatus()
    }

    /** Per le prove automatiche dell'interfaccia. */
    internal fun openForTest(newTab: Int, newGroup: Int = -1) {
        tab = newTab; group = newGroup
        showPage()
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!resumed || padOpen) return
            updatePhonePoseState()
            updateStatus()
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
            advise()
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
                    .joinToString(",") { String.format(java.util.Locale.ROOT, "%.3f", it) } + ",${p.gaps},${p.recenters},${p.jumps},${p.drifts},${if (p.north.on) 1 else 0},%.2f,%.1f".format(java.util.Locale.ROOT, p.north.offDeg, p.liftDeg),
            )
            p.north.loose = FaceCamera.walking || com.rayneodex.pose.PocketSense.on
            val iron = p.north.learned
            if (iron != null && (0..2).any { kotlin.math.abs(iron[it] - (Prefs.northIron?.get(it) ?: 0f)) > 1f }) { Prefs.northIron = iron; Prefs.save() }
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
        val lost = settling && still && !FaceCamera.walking && DesktopSession.screens.size == 1 && // con più schermi si guarda di lato apposta
             angles != null && GlassesImu.isStreaming() &&
            Math.cos(Math.toRadians(angles[0].toDouble())) * Math.cos(Math.toRadians(angles[1].toDouble())) < 0.82 // > 35°
        // Nel Cinema lo schermo è uno solo: fuori vista e a testa quasi ferma vuol dire perso, e lì ricentrare a mano è difficile. Nella
        // stanza ci si guarda anche attorno: si aspetta di più
        val film = cinemaOn && Cinema.onGlasses && CinemaSpatial.active && still && !FaceCamera.walking && angles != null && GlassesImu.isStreaming() &&
            Math.cos(Math.toRadians(angles[0].toDouble())) * Math.cos(Math.toRadians(angles[1].toDouble())) < 0.82
        lostTicks = if (lost || film) lostTicks + 1 else 0
        if (lostTicks >= if (!film) 2 else if (Prefs.inRoom) 8 else 4) {
            lostTicks = 0
            Log.i(TAG, "schermo fuori vista: ricentro")
            PoseHub.recenter()
        }
    }

    override fun startStop() = if (running) stopAll() else startAll()
    override fun useShizuku() = ShizukuBridge.connectShizuku().also {
        android.widget.Toast.makeText(this, shown(ShizukuBridge.status), android.widget.Toast.LENGTH_LONG).show()
    }
    override fun air() { handsAway = false; unwear(); openPad(air = true); updateFaceCamera() }
    override fun touch() { handsAway = false; unwear(); openPad(air = false); updateFaceCamera() }
    /** Touchpad e 6DoF insieme, col telefono in mano e la lettura delle mani spenta. */
    override fun startInHand() {
        handsAway = false
        unwear()
        Prefs.phoneInHand = true
        if (Prefs.seatLevel == 0) Prefs.seatLevel = 1
        Prefs.save()
        stopHands()
        openPad(air = false)
        cameraChanged()
    }

    /** Telefono addosso, con lo schermo bloccato: solo così la camera posteriore dice dove si cammina. */
    private var worn = false
    /** Si vogliono seguire anche i passi. Li dà ARCore, che però tiene la camera a vista stretta e taglia la mano a metà: «Mani» da sole ne fanno a meno. */
    private var steps = false
    /** 6DoF con la camera, adesso. */
    private val seat get() = Prefs.seatLevel > 0 && (steps || (!HandInput.enabled && !padHands) || Prefs.cameraSpot != CameraSpot.BODY)
    /** Da quando si aspetta il permesso della camera o l'installazione di ARCore; 0 = no. */
    private var walkWanted = 0L
    /** La schermata di Google si è aperta davvero: fino ad allora [onResume] non vuol dire che si è tornati. */
    private var walkAway = false

    /** Camera, 6DoF e telefono in mano com'erano prima di camminare: tolto il telefono dal petto si torna lì, camera spenta compresa. */
    private var beforeWalk: Triple<Int, Int, Boolean>? = null

    /** Telefono in tasca: 6DoF coi soli sensori, senza camera. */
    private var pocket = false
    private val coach = com.rayneodex.pose.WalkCoach()

    private fun unwear() {
        worn = false
        steps = false
        endPocket()
        FaceCamera.freshWalk()
        com.rayneodex.pose.WalkLog.stop()
        HoloDesk.note(null)
        beforeWalk?.let { (spot, seat, inHand) ->
            beforeWalk = null
            Prefs.cameraSpot = spot
            Prefs.seatLevel = seat
            Prefs.phoneInHand = inHand
            Prefs.save()
        }
        lockPad()
    }

    private fun lockPad() {
        if (Prefs.cameraSpot != CameraSpot.BODY) { worn = false; steps = false }
        pad.pocket = pocket
        pad.locked = worn || pocket
        com.rayneodex.hands.HeadPointer.worn = worn || pocket
        pad.hands = HandInput.enabled
    }

    private fun endPocket() {
        if (!pocket) return
        pocket = false
        PocketSense.stop()
    }

    /** Anche dagli occhiali: non serve nessun permesso. */
    override fun startPocket() {
        handsAway = false
        stopHands()
        openPad(air = false)
        worn = false
        steps = false
        pocket = true
        FaceCamera.stop()
        com.rayneodex.pose.WalkLog.start(this, "in tasca")
        PocketSense.start(this) { ui.post { wornNow() } }
        lockPad()
        updateFaceCamera()
    }

    /** Cosa fare, scritto negli occhiali: chi ha il telefono addosso non lo vede. */
    private fun advise() {
        val seated = HandInput.enabled && !worn && !pocket
        if ((!worn && !pocket && !seated) || drill != null || flow != null || PadMouse.on) return
        val say = when {
            pocket -> if (PocketSense.placed) Say.NOTHING else Say.WAIT
            seated || !seat || !resumed -> Say.NOTHING
            else -> coach.say(System.nanoTime(), FaceCamera.walking, FaceCamera.walk.live(System.nanoTime()), FaceCamera.walkPlaced)
        }
        HoloDesk.note(when (say) {
            Say.NOTHING -> if (HandInput.enabled && FaceCamera.stolen) tr("Un'altra app sta usando la camera: chiudila per usare le mani", "Another app is using the camera: close it to use your hands")
                else if (HandInput.high) tr("Abbassa un po' la mano: la camera la perde in alto", "Lower your hand a little: the camera loses it at the top")
                else if (HandInput.cutOff) tr("Porta la mano più al centro: la camera ne vede solo metà", "Move your hand towards the middle: the camera only sees half of it")
                else if (seated && HandInput.onRim) tr("Mano al bordo dell'immagine: allontanala un po' dal telefono e portala al centro", "Your hand is at the edge of the picture: move it a little away from the phone and towards the middle")
                else if (HandInput.starting) tr("Guarda quello che vuoi e pizzica", "Look at what you want and pinch") else null
            Say.WAIT -> if (pocket) tr("Metti il telefono in tasca e resta fermo: quando vibra si parte", "Put the phone in your pocket and stand still: when it vibrates you can go") else null
            Say.MOVE -> tr("Non riconosco la stanza: camera libera e mezzo passo di lato", "I can't make out the room: keep the camera clear and take half a step sideways")
            Say.STILL -> tr("Guarda dritto e resta fermo: quando vibra si parte", "Look straight ahead and stand still: when it vibrates you can go")
            Say.LOST -> tr("La camera ha perso la stanza: per ora gli schermi restano con te", "The camera lost the room: for now the screens stay with you")
            Say.OFF -> tr("La camera non parte: per ora niente passi", "The camera won't start: no walking for now")
        })
    }

    override val walkReady get() = FaceCamera.fake != null || FaceCamera.allowed(this) && ArCore.state(this) == ArCore.State.READY

    /** Dal telefono: prima si dice come funziona, e che dentro c'è un pezzo di Google (lo chiedono i termini di ARCore). */
    override fun walk() {
        val camera = ArCore.state(this) != ArCore.State.NO
        AlertDialog.Builder(this)
            .setTitle(tr("6DoF camminando", "Walk-around 6DoF"))
            .setMessage(
                (if (camera) tr("Al petto, in un taschino o a un laccio, con la camera posteriore libera e in avanti: è il modo più preciso, e funzionano anche le mani.", "On your chest, in a pocket or on a lanyard, with the rear camera clear and facing forward: the most precise way, and hands work too.") + "\n\n" else "") +
                    tr("In tasca, senza camera: segue i passi, ma può sbagliare anche di mezzo metro e non vede se ti sporgi. Le mani non funzionano.", "In your pocket, no camera: it follows your steps, but can be off by half a metre and does not see you lean. Hands do not work.") + "\n\n" +
                    tr("Con le mani spente il puntatore va dove guardi: Volume − clicca, Volume + è il clic destro e tenuto apre il menu. Vanno bene anche mouse e tastiera veri.", "With hands off, the pointer goes where you look: Volume − clicks, Volume + is the right click and, held down, opens the menu. A real mouse and keyboard work too.") + "\n\n" +
                    tr("Guarda dritto e resta fermo finché vibra, poi cammina. Gli occhiali coprono una parte della vista: guarda sempre dove metti i piedi.", "Look straight ahead and stand still until it vibrates, then walk. The glasses cover part of your view: always watch where you step.") +
                    if (camera) "\n\n" + arNotice() else "",
            )
            .apply {
                if (camera) setPositiveButton(tr("Al petto", "On my chest")) { _, _ -> startWalk() }
                setNeutralButton(tr("In tasca", "In my pocket")) { _, _ -> startPocket() }
            }
            .setNegativeButton(tr("Annulla", "Cancel"), null)
            .show()
    }

    private fun noArCore() = android.widget.Toast.makeText(this, tr("Questo telefono non è fra quelli previsti da ARCore di Google", "Google's ARCore does not support this phone"), android.widget.Toast.LENGTH_LONG).show()

    /** Anche dagli occhiali, dove compare solo se [walkReady]: niente finestre sul telefono. */
    override fun startWalk() {
        walkWanted = 0L
        if (FaceCamera.fake == null && !FaceCamera.allowed(this)) {
            walkWanted = SystemClock.elapsedRealtime()
            return askCamera()
        }
        if (FaceCamera.fake == null && ArCore.state(this) != ArCore.State.READY) when (ArCore.install(this, true)) {
            ArCore.State.READY -> {}
            ArCore.State.MISSING -> {
                walkWanted = SystemClock.elapsedRealtime()
                walkAway = false
                return
            }
            else -> return noArCore()
        }
        if (beforeWalk == null) beforeWalk = Triple(Prefs.cameraSpot, Prefs.seatLevel, Prefs.phoneInHand)
        Prefs.phoneInHand = false
        Prefs.cameraSpot = CameraSpot.BODY
        if (Prefs.seatLevel == 0) Prefs.seatLevel = 1
        Prefs.save()
        openPad(air = false)
        endPocket()
        worn = true
        steps = true
        FaceCamera.stop()
        FaceCamera.again()
        FaceCamera.freshWalk()
        coach.reset(System.nanoTime())
        com.rayneodex.pose.WalkLog.start(this, "al petto")
        // le mani si accendono da sole (chiesto dall'utente, 2026-12-29); chi preferisce testa e tasti volume le spegne in «Mani e camera»
        if (Prefs.walkHands || HandInput.enabled) {
            com.rayneodex.pose.Trace.start(this)
            HandInput.start()
        }
        lockPad()
        updateFaceCamera()
    }

    /** Il telefono è al suo posto: si parte da qui, con una vibrazione per chi non lo vede. */
    private fun wornNow() {
        if (!running || !(worn || pocket)) return
        val before = GlassesImu.pose.recenters
        PoseHub.recenter()
        Log.i(TAG, "telefono indossato: ricentro")
        val until = SystemClock.elapsedRealtime() + 2_000
        // il ricentro aspetta che la testa sia ferma: chi sente vibrare si muove, quindi prima dev'essere avvenuto
        ui.post(object : Runnable {
            override fun run() {
                if (!worn && !pocket) return
                if (GlassesImu.isStreaming() && GlassesImu.pose.recenters == before && SystemClock.elapsedRealtime() < until) {
                    ui.postDelayed(this, 50)
                    return
                }
                getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
                    ?.vibrate(android.os.VibrationEffect.createOneShot(180, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
            }
        })
    }
    private var joypad: JoypadView? = null

    override fun joypad() {
        if (joypad != null) return
        if (!padOpen) openPad(air = false)
        stopHands()
        unwear()
        HoloDesk.close()
        AirMouse.stop() // il telefono si muove giocando
        // toccando una finestra che vuole i tasti il fuoco passerebbe al telefono, e molti giochi si metterebbero in pausa
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        joypad = JoypadView(this) { closeJoypad(); if (padOpen) openPad(pad.airMode) }.also { root.addView(it, FrameLayout.LayoutParams(Kit.MATCH, Kit.MATCH)) }
        applyPhoneScreenPowerMode()
    }

    private fun closeJoypad() {
        root.removeView(joypad ?: return)
        joypad = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        applyPhoneScreenPowerMode()
    }

    /** Dal telefono si chiede ogni volta: con la camera sbagliata non si vede né la mano né il viso. */
    override fun hands() = chooseSpot()
    override fun cinema() = chooseCinemaApp()
    override fun chooseCinema() = chooseCinemaApp()
    /** Col mouse aperto si sta già guardando negli occhiali; dalla pagina si guarda il telefono. */
    override fun recenter() = LookAhead.recenter("telefono", patient = !padOpen) { Cursor.center() }
    /** Dalle Impostazioni si sta guardando il telefono: si lascia il tempo di rialzare la testa. */
    private fun recenterSoon() {
        if (!running) {
            android.widget.Toast.makeText(this, tr("Prima avvia il desktop", "Start the desktop first"), android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        android.widget.Toast.makeText(this, tr("Guarda dritto: ricentro fra 2 secondi", "Look straight ahead: recentering in 2 seconds"), android.widget.Toast.LENGTH_SHORT).show()
        ui.postDelayed({ if (running) LookAhead.recenter("impostazioni", patient = false) { Cursor.center() } }, 2000)
    }

    override fun menu() = HoloDesk.toggle()
    override fun xrSites() {
        if (!running) {
            android.widget.Toast.makeText(this, tr("Prima avvia il desktop", "Start the desktop first"), android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val id = DesktopSession.activeId
        Thread {
            val svc = ShizukuBridge.service ?: return@Thread
            com.rayneodex.desktop.PageJump.open(id, com.rayneodex.desktop.PageJump.address(svc, id))
        }.start()
    }
    override fun tile() = DesktopWindows.tileAll()
    override fun home() = DesktopSession.key(KeyEvent.KEYCODE_HOME)
    override fun back() = DesktopSession.key(KeyEvent.KEYCODE_BACK)
    override fun screen(p: Place) = toggleScreen(p)
    override fun roomSettings() { tab = 1; group = menus.lounge; showPage() }
    override fun diagnostics() { tab = 1; group = menus.diagnostics; showPage() }
    override fun hasScreen(p: Place) = Recenter.hasScreen(p)
    override fun toggleScreen(p: Place) {
        if (Recenter.hasScreen(p)) Recenter.removeScreen(this, p) else Recenter.addScreen(this, p)
        updateStatus()
        handsSoon()
    }
    override fun phonePoseChanged() = updatePhonePoseState()
    override fun roomChanged() { CinemaSpatial.roomChanged() }
    override fun audio(on: Boolean) = GlassesAudio.set(this, on, findGlassesDisplay() != null)
    override fun guidedTest() = startActivity(Intent(this, GlassesTestActivity::class.java))
    override fun pair() = startPairing()
    override fun reconnect() = ShizukuBridge.connect()
    override fun stopDesktop() = stopAll()
    private val apps by lazy { AppShelf(this) }
    override fun appIcon(pkg: String) = apps.icon(pkg)
    override val volumeLevel get() = audio.getStreamVolume(AudioManager.STREAM_MUSIC) / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1).toFloat()

    override fun setVolume(v: Float) {
        val to = (v * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).roundToInt()
        if (to == audio.getStreamVolume(AudioManager.STREAM_MUSIC)) return
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, to, 0)
        keptVolume = to // altrimenti lo si rimetterebbe com'era
    }

    override val volumeNow get() = "${audio.getStreamVolume(AudioManager.STREAM_MUSIC)}/${audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)}"

    override fun volume(up: Boolean) {
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0)
        keptVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC) // altrimenti lo si rimetterebbe com'era
    }

    override fun cameraChanged() {
        beforeWalk = beforeWalk?.let { Triple(it.first, Prefs.seatLevel, Prefs.phoneInHand) } // scelto adesso: vale anche dopo
        if (worn) steps = Prefs.seatLevel > 0 // acceso apposta con le mani già in uso
        FaceCamera.again()
        if (Prefs.seatLevel > 0 && !FaceCamera.allowed(this)) askCamera() else updateFaceCamera()
        if (Prefs.seatLevel > 0) LookAhead.now()
    }

    private fun askCamera() = requestPermissions(arrayOf(android.Manifest.permission.CAMERA), CAMERA_REQUEST)
    /** Le mani aspettano il permesso della camera. */
    private var handsWanted = false

    /** Le mani si sono fermate perché si è preso in mano il joypad: spento lui, ripartono. */
    private var padHands = false
    private var padAir = false

    private fun padTaken(now: Boolean) {
        if (!running) return
        if (now) {
            if (HandInput.enabled) { padHands = true; stopHands() }
            if (AirMouse.running) { padAir = true; AirMouse.stop() }
        } else {
            val hands = padHands
            val air = padAir
            padHands = false; padAir = false
            if (hands && padOpen && joypad == null) beginHands(false)
            else if (air && padOpen && pad.airMode && joypad == null) AirMouse.start(this)
            updateFaceCamera()
        }
        applyPhoneScreenPowerMode()
    }

    /** Telefono appoggiato: le mani comandano, lo schermo nero resta un touchpad di riserva. */
    override fun startHands() {
        padHands = false
        if (PadMouse.on) PadMouse.giveWay()
        beginHands(true)
    }

    /** [look] = gli schermi vanno dove si guarda adesso. Lasciato il joypad no: sono già al loro posto. */
    private fun beginHands(look: Boolean) {
        if (Prefs.cameraSpot < 0) return chooseSpot()
        if (!FaceCamera.allowed(this)) {
            handsWanted = true
            return askCamera()
        }
        handsWanted = false
        handsAway = false
        openPad(air = false)
        if (look) LookAhead.now() // il cerchio da puntare sta al centro: dev'essere dove si guarda adesso
        com.rayneodex.pose.Trace.start(this)
        HandInput.start()
        endPocket()
        if (!worn && Prefs.cameraSpot == CameraSpot.BODY) {
            FaceCamera.freshWalk()
            steps = false
        }
        worn = true // se la camera scelta non è quella addosso, lockPad lo toglie
        lockPad()
        updateFaceCamera()
    }

    /**
     * Le mani si sono fermate solo perché si è aperta la pagina del telefono. Cambiando lì salotto o schermi si torna subito a usarle: il 2026-12-30 restavano spente,
     * e al loro posto partiva il 6DoF col telefono in mano, che portava via gli schermi.
     */
    private var handsAway = false

    /**
     * A ogni avvio del desktop, e poi finché è acceso, si guarda se l'orologio manda dati: due prove intere sono passate senza, e non si vedeva (2026-12-30).
     * Si avvisa una volta per ogni caduta, e quando torna.
     */
    private var watchSilent = 0
    private var watchTold = false
    private val watchCheck = object : Runnable {
        override fun run() {
            if (!running) return
            ui.postDelayed(this, 3000)
            if (!Prefs.watchMotion) { watchSilent = 0; watchTold = false; return }
            if (com.rayneodex.hands.WatchLink.rate > 0) {
                watchSilent = 0
                if (watchTold && watchSay(tr("Orologio collegato", "Watch connected"), 3000)) watchTold = false
            } else if (++watchSilent >= 3 && !watchTold) {
                // con un menu aperto o durante l'allineamento non si vede: si riprova al prossimo giro
                watchTold = watchSay(tr("Orologio scollegato: in TDInput sull'iPhone tocca Reconnect", "Watch disconnected: tap Reconnect in TDInput on your iPhone"), 7000)
            }
        }
    }
    private fun watchSay(text: String, ms: Long): Boolean {
        HoloDesk.note(text)
        if (!HoloDesk.noted(text)) return false
        Log.i(TAG, "orologio: ${if (watchSilent > 0) "non arriva niente" else "di nuovo collegato"}")
        ui.postDelayed({ if (HoloDesk.noted(text)) HoloDesk.note(null) }, ms)
        return true
    }
    private val handsBack = Runnable { if (handsAway && running && resumed && tab == 0 && !padOpen && !PadMouse.on && Prefs.cameraSpot >= 0) { Log.i(TAG, "mani: riprendono"); startHands() } }
    /** Si aspetta che le dita lascino il telefono: magari si tocca altro. */
    private fun handsSoon() {
        ui.removeCallbacks(handsBack)
        if (handsAway && running) ui.postDelayed(handsBack, 2500)
    }

    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        if (ui.hasCallbacks(handsBack)) handsSoon()
        return super.dispatchTouchEvent(e)
    }
    override fun roomToggled() = handsSoon()

    private var drill: DrillCoach? = null

    /** Prova guidata a voce: vanno bene anche gli occhiali scollegati, basta il desktop acceso. */
    override fun pinchDrill() {
        if (!running) {
            android.widget.Toast.makeText(this, tr("Prima avvia il desktop", "Start the desktop first"), android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        if (!HandInput.enabled) startHands()
        // manca il permesso della camera, o non si sa dove sta il telefono: lo si è appena chiesto
        if (!HandInput.enabled || drill != null || flow != null) return
        drill = DrillCoach(this) { drill = null }
    }

    private var flow: FlowCoach? = null

    /** Registra mezzo minuto di mano e confronta MediaPipe da sola e col flusso ottico. */
    override fun flowTest() {
        if (!running) {
            android.widget.Toast.makeText(this, tr("Prima avvia il desktop", "Start the desktop first"), android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        if (!HandInput.enabled) startHands()
        if (!HandInput.enabled || drill != null || flow != null) return
        flow = FlowCoach(this) { flow = null }
    }

    override fun flowAgain() = FlowCoach.again(this) { ui.post { android.widget.Toast.makeText(this, it, android.widget.Toast.LENGTH_LONG).show() } }

    override fun flowForget() {
        val gone = FlowCoach.forget(this)
        android.widget.Toast.makeText(this, if (gone) tr("Immagini cancellate", "Pictures deleted") else tr("Non c'è niente da cancellare", "Nothing to delete"), android.widget.Toast.LENGTH_SHORT).show()
    }

    override fun flowWords() = FlowCoach.words(this)

    /** La camera scelta non vede nessuno: si prova l'altra. */
    private fun otherCamera() {
        if (!running || FaceCamera.inHand || Prefs.cameraSpot == CameraSpot.BODY) return
        Prefs.cameraSpot = if (Prefs.cameraSpot == CameraSpot.REAR) CameraSpot.FRONT else CameraSpot.REAR
        Log.i("RayNeoDesk", "nessuno davanti alla camera: provo la ${if (Prefs.cameraSpot == CameraSpot.REAR) "posteriore" else "frontale"}")
        spotChanged()
    }

    /** Dagli occhiali invece si riparte con l'ultima scelta, che il telefono può essere lontano. */
    private fun chooseSpot() {
        AlertDialog.Builder(this)
            .setTitle(tr("Dove metti il telefono?", "Where will the phone be?"))
            .setItems(arrayOf(
                tr("Davanti a me, schermo verso di me\n(camera frontale)", "In front of me, screen facing me\n(front camera)"),
                tr("Davanti a me, girato\n(camera posteriore, più nitida)", "In front of me, turned around\n(rear camera, sharper)"),
                tr("Addosso, nel taschino o al collo\n(camera posteriore in avanti)", "On me, chest pocket or lanyard\n(rear camera facing forward)"),
            )) { _, i -> Prefs.cameraSpot = i; Prefs.save(); startHands() }
            .show()
    }

    /** Cambiata la posizione del telefono: altra camera, e la mira va rifatta. */
    override fun watchChanged() = com.rayneodex.hands.WatchLink.sync(this)
    override fun spotChanged() {
        beforeWalk = null
        if (HandInput.enabled) worn = true
        lockPad()
        if (HandInput.enabled) HandInput.start()
        FaceCamera.stop()
        FaceCamera.again()
        updateFaceCamera()
    }

    override fun leaveCinema() = exitCinema()
    override fun cinema3dof(on: Boolean) = setCinema3dof(on)

    private fun stopHands() {
        drill?.stop()
        flow?.stop()
        if (!HandInput.enabled) return
        HandInput.stop()
        lockPad()
        updateFaceCamera()
    }

    private fun startPairing() {
        val notify = "android.permission.POST_NOTIFICATIONS"
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(notify) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(notify), 1)
            android.widget.Toast.makeText(this, tr("Consenti le notifiche: il codice si scrive lì. Poi tocca di nuovo «Attiva adesso»", "Allow notifications: that is where you type the code. Then tap “Turn on now” again"), android.widget.Toast.LENGTH_LONG).show()
            return
        }
        SelfStart.beginPairing(this)
    }

    /** La camera è accesa solo col desktop attivo, l'app davanti e l'opzione scelta. */
    private fun updateFaceCamera() {
        val seat = this.seat
        FaceCamera.onBlind = { ui.post { otherCamera() } }
        FaceCamera.onWorn = { ui.post { wornNow() } }
        FaceCamera.onRetune = { ui.post { FaceCamera.stop(); updateFaceCamera() } }
        if (running && resumed && !pocket && (seat || HandInput.enabled)) FaceCamera.start(this, seat, HandInput.enabled, worn, mayHold = !handsAway) else FaceCamera.stop()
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

    /** Aggiorna quello che si vede: pallini e guida nella prima pagina, testi vivi nelle impostazioni. */
    private fun updateStatus() {
        Temps.poll(this)
        settings.tick()
        val glasses = findGlassesDisplay()
        val imu = GlassesImu.isStreaming()
        val temps = Temps.text()
        val service = ShizukuBridge.service != null
        home.update(HomePage.State(
            service, if (service || SelfStart.status == "non associato") "" else shown(SelfStart.status), glasses != null, running,
            listOf(Place.LEFT, Place.RIGHT, Place.UP, Place.DOWN).filter { Recenter.hasScreen(it) },
            listOf(
                HomePage.Dot(tr("Servizio", "Service"), if (service) tr("Attivo", "On") else tr("Da attivare", "Off"), if (service) Kit.GOOD else Kit.WARN),
                HomePage.Dot(tr("Occhiali", "Glasses"), when {
                    glasses == null -> tr("Non collegati", "Not connected")
                    glassesIn3d() -> tr("Collegati, 3D", "Connected, 3D")
                    else -> tr("Collegati", "Connected")
                }, if (glasses != null) Kit.GOOD else Kit.OFF),
                HomePage.Dot(tr("Movimento testa", "Head tracking"), when {
                    imu && GlassesImu.pose.calibrated -> tr("Pronto", "Ready")
                    imu || (running && PoseHub.glassesPresent) -> tr("In preparazione", "Getting ready")
                    else -> tr("Parte col desktop", "Starts with the desktop")
                }, if (imu && GlassesImu.pose.calibrated) Kit.GOOD else if (imu) Kit.WARN else Kit.OFF),
                HomePage.Dot(tr("Temperatura", "Temperature"), when {
                    temps.isEmpty() -> tr("Normale", "Normal")
                    else -> listOf(tr("Normale", "Normal"), tr("Tiepido", "Warm"), tr("Caldo: fai una pausa", "Hot: take a break"))[Temps.level()]
                }, listOf(Kit.GOOD, Kit.WARN, Kit.HOT)[Temps.level()]),
            ),
            com.rayneodex.render.RoomScene.progress,
        ))
        tour?.refresh()
        home.previewNote.text = if (padOpen) "" else tr("Anteprima", "Preview")
    }

    override fun statusText(): CharSequence {
        val glasses = findGlassesDisplay()
        val sb = SpannableStringBuilder()
        val shizukuOk = ShizukuBridge.service != null
        sb.line(if (shizukuOk) GOOD else WARN, tr("Servizio", "Service"), shown(ShizukuBridge.status))
        val deskId = DesktopSession.displayId
        val wins = DesktopWindows.windows.count { it.visible && it.type == 1 }
        when {
            deskId >= 0 -> sb.line(GOOD, "Desktop", tr("acceso", "on") + ", " + tr("finestre: %d", "windows: %d").format(wins) +
                (if (DesktopSession.screens.size > 1) ", " + tr("schermi: %d", "screens: %d").format(DesktopSession.screens.size) else ""))
            running -> sb.line(WARN, "Desktop", shown(DesktopSession.status))
            else -> sb.line(OFF, "Desktop", shown("fermo"))
        }
        if (glasses != null) {
            sb.line(GOOD, tr("Occhiali", "Glasses"), "${glasses.mode.physicalWidth}×${glasses.mode.physicalHeight}, ${glasses.mode.refreshRate.toInt()} Hz, HDR: ${hdrTypes(glasses)}")
        } else {
            sb.line(OFF, tr("Occhiali", "Glasses"), tr("Non collegati", "Not connected"))
        }
        if (glasses != null && GlassesAudio.output.isNotEmpty()) {
            sb.line(if (Prefs.glassesAudio && GlassesAudio.output == "dal telefono") WARN else GOOD, "Audio", shown(GlassesAudio.output))
        }
        if (cinemaOn) sb.line(GOOD, "Cinema", "${Cinema.appName} ${if (Cinema.onGlasses) tr("sugli occhiali", "on the glasses") else tr("sul desktop (senza occhiali: niente HDR)", "on the desktop (no glasses, so no HDR)")} · ${shown(Cinema.status)}${if (Cinema.onGlasses) " · 3DoF: ${shown(CinemaSpatial.status)}" else ""}")
        val imu = GlassesImu.isStreaming()
        sb.line(
            if (imu && GlassesImu.pose.calibrated) GOOD else if (imu || PoseHub.glassesPresent) WARN else OFF,
            tr("Movimento testa", "Head tracking"),
            when {
                imu -> "${GlassesImu.model.label}, ${shown(GlassesImu.pose.status)}, ${fmt(GlassesImu.rateHz)} Hz"
                PoseHub.glassesPresent && running -> shown(GlassesImu.status)
                PoseHub.glassesPresent -> tr("Parte col desktop", "Starts with the desktop")
                else -> shown(PoseHub.sourceName())
            },
        )
        if (seat && Prefs.cameraSpot == CameraSpot.BODY && !Prefs.phoneInHand) sb.line(
            if (FaceCamera.walking && FaceCamera.seen > 0.8f) GOOD else WARN, tr("6DoF camminando", "Walk-around 6DoF"),
            if (running) shown(FaceCamera.status) else tr("Parte col desktop", "Starts with the desktop"),
        ) else if (seat) sb.line(
            if (FaceCamera.running && FaceCamera.seen > 0.8f) GOOD else WARN, if (FaceCamera.inHand) tr("6DoF, telefono in mano", "6DoF, phone in hand") else tr("6DoF da seduti", "Seated 6DoF"),
            if (!FaceCamera.running) (if (running) shown(FaceCamera.status) else tr("Parte col desktop", "Starts with the desktop"))
            else "${shown(FaceCamera.status)}, ${(FaceCamera.seen * 100).toInt()}%, ${(FaceCamera.distance * 100).toInt()} cm",
        )
        if (glasses != null && Stereo.isSideBySide(glasses.mode.physicalWidth, glasses.mode.physicalHeight)) {
            sb.line(GOOD, "3D", if (Prefs.depth3d == 0) tr("acceso", "on") else tr("acceso, 3D dal 2D", "on, 2D to 3D"))
        }
        if (HandInput.enabled) sb.line(if (HandInput.status.startsWith("cerco")) WARN else GOOD, tr("Mani", "Hands"), shown(HandInput.status))
        val temps = Temps.text()
        if (temps.isNotEmpty()) sb.line(listOf(GOOD, WARN, HOT)[Temps.level()], tr("Temperature", "Temperatures"), temps)
        return sb
    }

    override fun detailsText(): CharSequence {
            val glasses = findGlassesDisplay()
            val deskId = DesktopSession.displayId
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
            d.append("Joypad vero: ${PadMouse.status}${if (PadMouse.pointing) ", comanda il desktop" else ""}\n")
            d.append("Mouse e tastiera veri: ${PcControl.status}${if (GameLook.active) ", puntatore catturato da un gioco" else ""}\n")
            d.append("Display occhiali: ${glasses?.let { "${it.displayId} ${it.name}, HDR ${hdrTypes(it)}" } ?: "-"}\n")
            val desk = if (deskId >= 0) displays.getDisplay(deskId) else null
            d.append("HDR desktop: ${desk?.let { hdrTypes(it) } ?: "-"}; telefono ${hdrTypes(displays.getDisplay(Display.DEFAULT_DISPLAY))}\n")
            d.append("Occhiali: ${GlassesImu.model.label}\nIMU occhiali: ${GlassesImu.status} [${GlassesImu.transportMode}], ${fmt(GlassesImu.rateHz)} Hz, ${fmt(GlassesImu.temperature)} °C\n")
            d.append("Orologio occhiali: ${GlassesImu.clock.status}\n")
            d.append("Disegno ritardato: ${FramePacer.status}\n")
            d.append("Profondità: ${DepthEngine.status}, ${DepthEngine.lastMs.toInt()} ms\n")
            d.append("Ambiente: ${AmbientRoom.status}\n")
            d.append("Velo HDR: ${HdrVeil.status}\n")
            d.append("Calibrazione: ${p.status}\n")
            d.append("acc ${fmt(a[0])} ${fmt(a[1])} ${fmt(a[2])}  giro ${fmt(g[0])} ${fmt(g[1])} ${fmt(g[2])}\n")
            d.append("Posa da: ${PoseHub.sourceName()}")
            if (ang != null) d.append("  imb ${fmt(ang[0])}° becc ${fmt(ang[1])}° roll ${fmt(ang[2])}°")
            d.append("\nSchermo ${Prefs.panelDeg.toInt()}°, campo visivo ${fmt(Prefs.hfovDeg)}°, previsione ${Prefs.predictionMs.toInt()} ms")
            if (Prefs.smoothFollow) d.append(if (PoseHub.follows) ", segui testa" else ", segui testa (in pausa: mani o 6DoF)")
            if (Prefs.lockRoll) d.append(", rollio bloccato")
            if (Prefs.neckLevel > 0) d.append(if (PoseHub.follows) ", profondità ferma (segui testa)" else ", profondità ${DEPTH[Prefs.neckLevel.coerceIn(0, 2)]}")
            d.append("\nMouse aereo: ${fmt(Prefs.airGain)} px/°, giroscopio ${fmt(AirMouse.rateHz)} Hz, touchpad ×${fmt(Prefs.touchSensitivity)}, colpetti sul retro ${AirMouse.backTaps}\n")
            d.append("Cursore: ${Cursor.x.toInt()}, ${Cursor.y.toInt()}")
            return d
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
        if (air && joypad == null) { stopHands(); AirMouse.start(this) } else AirMouse.stop()
        updatePhonePoseState()
        // si prende in mano il mouse guardando davanti: lo schermo si mette lì
        if (opening && black && !cinemaOn) LookAhead.now()
        padLayer.requestApplyInsets()
        applyPhoneScreenPowerMode()
        if (wantRenderer()) showRenderer()
    }

    private fun closePad() {
        if (!padOpen) return
        if (cinemaOn) { exitCinema(); return }
        closeJoypad()
        padOpen = false
        // usando la pagina del telefono le mani farebbero clic da sole: si fermano, ma da ferme
        if (HandInput.enabled || padHands) handsAway = true
        padHands = false
        stopHands()
        unwear()
        updateFaceCamera()
        HoloDesk.close()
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

    /** Il renderer 3DoF serve, tranne quando la modalità cinema occupa gli occhiali o si stanno preparando le misure. */
    private fun wantRenderer() = running && presentation == null && !leavingCinema && !fittingGlasses && !(cinemaOn && Cinema.onGlasses)

    // ------------------------------------------------------------------ modalità cinema

    override fun watch(pkg: String, name: String) = startCinema(pkg, name)
    override fun videoApps(): List<Pair<String, String>> {
        val pm = packageManager
        return listOf(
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
    }

    private fun chooseCinemaApp() {
        val known = videoApps()
        val labels = known.map { it.second } + tr("Altra app…", "Another app…")
        AlertDialog.Builder(this)
            .setTitle(tr("Cosa vuoi guardare?", "What do you want to watch?"))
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
            .setTitle(tr("Scegli l'app", "Choose the app"))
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
        cinemaPkg = pkg
        leave = VideoWatch.Leave()
        // un gioco all'uscita torna sul desktop, senza fermarsi
        cinemaHome = if (glasses != null && VideoWatch.isGame(pkg)) DesktopSession.displayId else -1
        if (glasses == null) return openCinema(target, false, pkg, component, name)
        // con gli occhiali la Presentation 3DoF lascia il posto all'app video
        hideRenderer()
        fitGlasses(glasses, pkg) { _, now ->
            if (cinemaOn && cinemaPkg == pkg && now != null) openCinema(now, true, pkg, component, name) else Cinema.restoreSize(glasses.displayId)
        }
    }

    private fun openCinema(target: Display, glasses: Boolean, pkg: String, component: String, name: String) {
        Cinema.start(this, target, glasses, pkg, component, name)
        if (glasses) HoloDesk.enterCinema(Cinema.displayId, Cursor.width.toInt(), Cursor.height.toInt())
        setCinemaPad(Prefs.cinemaAir)
        cinemaBar.visibility = View.VISIBLE
        cinemaMode.visibility = if (glasses) View.VISIBLE else View.GONE
        if (glasses) setCinema3dof(Prefs.cinema3dof)
    }

    /** Schermo del desktop da cui arriva il video; -1 = Cinema aperto dal pulsante. */
    private var cinemaHome = -1
    private var cinemaPkg = ""
    private var leave = VideoWatch.Leave()
    /** Vero mentre [fitGlasses] sta adeguando risoluzione/DPI degli occhiali: impedisce a [showRenderer] di annullarle. */
    @Volatile private var fittingGlasses = false

    private fun glassesIn3d() = findGlassesDisplay()?.mode?.let { Stereo.isSideBySide(it.physicalWidth, it.physicalHeight) } == true

    /** Un video è andato a schermo intero sul desktop: lo stesso video, senza riavviarlo, passa nel Cinema. */
    private fun startCinemaFromDesktop(pkg: String, task: Int, from: Int) {
        val glasses = findGlassesDisplay()
        // in 3D ogni occhio vede metà schermo: il video resta sul desktop, che sa dividerlo
        if (!running || cinemaOn || leavingCinema || fittingGlasses || imeVisible || glasses == null || glassesIn3d()) return VideoWatch.rearm(task)
        val name = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Throwable) { pkg }
        val aside = DesktopSession.active.place != Place.CENTER
        cancelPendingCinema()
        // Per i giochi: se l'attività non dichiara di reggere le differenze tra desktop e occhiali (es. fontScale,
        // screenLayout), spostarla causerebbe un wm_relaunch perdendo lo streaming. Resta sul desktop («Cinema sul posto»).
        if (VideoWatch.isGame(pkg)) {
            val topComp = DesktopWindows.windows.firstOrNull { it.taskId == task }?.top ?: ""
            val missing = CinemaSafety.checkMove(this, pkg, topComp, displays.getDisplay(from), glasses, sizeMatched = true)
            if (missing != 0) {
                Log.i(TAG, "$name a schermo intero (finestra $task, display $from): Cinema sul posto (non regge ${CinemaSafety.describe(missing)})")
                cinemaHome = from
                cinemaPkg = pkg
                leave = VideoWatch.Leave()
                cinemaOn = true
                Cinema.startInPlace(from, task, name, isGame = true)
                Gamepad.resetStray()
                Gamepad.handOver("cinema sul posto")
                if (aside) {
                    ui.removeCallbacks(cinemaRecenter)
                    ui.postDelayed(cinemaRecenter, 300)
                }
                return
            }
        }
        Log.i(TAG, "$name a schermo intero (finestra $task, display $from): Cinema")
        cinemaHome = from
        cinemaPkg = pkg
        leave = VideoWatch.Leave()
        cinemaOn = true
        hideRenderer()
        fitGlasses(glasses, pkg) { ok, now ->
            when {
                !cinemaOn || cinemaPkg != pkg || cinemaHome != from -> Cinema.restoreSize(glasses.displayId)
                ok && now != null -> enterCinemaFromDesktop(now, pkg, name, aside)
                // meglio la partita sul desktop, dov'era, che riavviata
                else -> { VideoWatch.disarm(task); cinemaOn = false; cinemaHome = -1; Cinema.restoreSize(glasses.displayId); if (wantRenderer()) showRenderer() }
            }
        }
    }

    /**
     * Misure degli occhiali per quello che si sta per aprire. Una partita già in corso deve trovare lo schermo che aveva sul desktop,
     * altrimenti riparte; un gioco ancora da avviare ne vede uno da 1440p, con la densità del desktop così può anche tornarci.
     */
    private fun fitGlasses(glasses: Display, pkg: String, then: (Boolean, Display?) -> Unit) {
        val game = VideoWatch.isGame(pkg)
        Cinema.game = game
        if (!game && Prefs.glassesDpi < 0) return then(true, glasses)
        fittingGlasses = true
        val screens = DesktopSession.screens.mapNotNull { x -> displays.getDisplay(x.displayId) }
        keyWorker.execute {
            val ok = try {
                val svc = ShizukuBridge.service
                if (svc == null) false else if (!game) { GlassesSize.restore(svc, glasses.displayId); true } else {
                    val m = android.util.DisplayMetrics()
                    val playing = screens.firstOrNull { pkg in VideoWatch.hidingBars(svc, it.displayId, true) }
                    @Suppress("DEPRECATION")
                    (playing ?: screens.firstOrNull())?.getRealMetrics(m)
                    val dpi = if (m.densityDpi > 0) m.densityDpi else 240
                    if (playing != null) GlassesSize.match(svc, glasses.displayId, m.widthPixels, m.heightPixels, dpi)
                    else GlassesSize.match(svc, glasses.displayId, if (Prefs.game1440) 2560 else 1920, if (Prefs.game1440) 1440 else 1080, dpi)
                }
            } catch (t: Throwable) { Log.w(TAG, "misure degli occhiali: $t"); false }
            ui.postDelayed({
                fittingGlasses = false
                then(ok, findGlassesDisplay())
            }, 300)
        }
    }

    private fun enterCinemaFromDesktop(glasses: Display, pkg: String, name: String, aside: Boolean) {
        Cinema.start(this, glasses, true, pkg, "", name, moveOnly = true)
        HoloDesk.enterCinema(Cinema.displayId, Cursor.width.toInt(), Cursor.height.toInt())
        setCinemaPad(Prefs.cinemaAir)
        cinemaBar.visibility = View.VISIBLE
        cinemaMode.visibility = View.VISIBLE
        setCinema3dof(Prefs.cinema3dof)
        // si sta già guardando il video: ci si ricentra solo se era su uno schermo di lato
        ui.removeCallbacks(cinemaRecenter)
        if (aside) ui.postDelayed(cinemaRecenter, 300)
    }

    /** Chiuso lo schermo intero nel lettore o nel gioco, si torna al desktop normale. */
    private fun watchCinemaEnd() {
        if (!cinemaOn || cinemaHome < 0 || (!Cinema.onGlasses && !Cinema.inPlace)) return
        val id = Cinema.displayId
        val pkg = cinemaPkg
        if (Cinema.failed) return exitCinema()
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
        cinemaPad.text = if (air) "Touch" else tr("Aereo", "Air")
        // comandano le mani: il telefono è appoggiato o addosso, il mouse aereo farebbe scappare il puntatore
        openPad(air && !HandInput.enabled)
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
        val wasInPlace = Cinema.inPlace
        CinemaSpatial.stop()
        val home = cinemaHome
        cinemaHome = -1
        val shown = Cinema.displayId
        if (home >= 0) VideoWatch.disarm(Cinema.taskId)
        if (wasInPlace) {
            Cinema.stop(-1)
            cinemaOn = false
            cinemaBar.visibility = View.GONE
            return
        }
        // lo schermo da cui veniva può essere stato tolto nel frattempo
        Cinema.stop(if (home < 0) -1 else DesktopSession.screens.firstOrNull { it.displayId == home }?.displayId ?: DesktopSession.displayId)
        if (Prefs.glassesDpi >= 0 && shown >= 0) Cinema.restoreSize(shown)
        cinemaOn = false
        cinemaBar.visibility = View.GONE
        leavingCinema = true
        HoloDesk.leaveCinema()
        // con le mani si continua: chiudere tutto vorrebbe dire riprendere in mano il telefono
        if ((HandInput.enabled || joypad != null) && running) openPad(air = false) else closePad()
        presentationFailures = 0
        focusPhone {
            leavingCinema = false
            if (wantRenderer()) showRenderer()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (tour?.back() == true) return
        if (tour != null) endTour()
        else if (padOpen) closePad()
        else if (tab == 1 && group >= 0) { group = -1; showPage() }
        else if (tab != 0) { tab = 0; showPage() }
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
            Gamepad.forwardKey(event)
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
    private fun volumeIsMouse() = padOpen && resumed && !cinemaOn && !imeVisible && joypad == null

    /** Il tasto ha solo svegliato il puntatore. */
    private var woke = false
    private var menuHeld = false
    private val menuHold = Runnable {
        menuHeld = true
        if (HoloDesk.modal) HoloDesk.close() else HoloDesk.show()
        pad.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
    }

    private fun volumeButton(up: Boolean, down: Boolean) {
        // il dito sul tasto fa sobbalzare il telefono: cursore fermo un attimo, e non è un colpetto sul retro
        AirMouse.noteInput()
        AirMouse.freeze(120)
        if (com.rayneodex.hands.HeadPointer.on) {
            if (down) woke = com.rayneodex.hands.HeadPointer.wake()
            if (up) {
                // tenuto = menu: con le mani spente e il telefono in tasca non c'è altro modo di aprirlo
                ui.removeCallbacks(menuHold)
                if (down) { menuHeld = false; ui.postDelayed(menuHold, 600); return }
                if (menuHeld) return
            }
            if (woke) return
        }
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

    @Volatile private var clickedAt = 0L

    /** Porta negli occhiali l'app che il clic ha fatto aprire sul telefono. Dal thread [keyWorker]. */
    private fun bringStray(own: Int): Int {
        val svc = ShizukuBridge.service ?: return 0
        val id = DesktopSession.activeId
        if (id < 0) return 0
        val task = try { svc.bringFromPhone(own, id) } catch (_: Throwable) { 0 }
        if (task == 0) return 0
        Log.i(TAG, "app finita sul telefono, finestra $task: ${if (task > 0) "portata sullo schermo $id" else svc.lastError()}")
        if (task < 0) return 0
        // sotto può essere rimasta la Home: senza questa schermata davanti il telefono non fa più da mouse
        try { svc.focusTask(own) } catch (_: Throwable) {}
        DesktopWindows.settle(id, task)
        Thread {
            Thread.sleep(700) // prima deve avere le misure del desktop
            val r = try { svc.refit(task) } catch (t: Throwable) { "$t" }
            Log.i(TAG, "finestra $task, impaginazione: $r")
        }.start()
        return task
    }

    /** Un gioco può aver catturato il puntatore con quel clic: finché lo tiene, il fuoco resta suo. */
    private val refocus: Runnable = Runnable {
        if (!running || leavingCinema || InputSender.holding) return@Runnable
        val id = if (cinemaOn) Cinema.displayId else DesktopSession.activeId
        keyWorker.execute {
            val playing = GameLook.check(id)
            ui.post {
                if (playing) {
                    ui.removeCallbacks(lookWatch)
                    ui.postDelayed(lookWatch, LOOK_MS)
                } else backToPhone()
            }
        }
    }
    private val lookWatch: Runnable = Runnable { refocus.run() }

    private fun backToPhone() {
        if (!padOpen || cinemaOn || leavingCinema || joypad != null) return
        // toglierlo a metà di un trascinamento lo interrompeva: si riprova a tasto rilasciato (dragEnd richiama onClicked)
        if (InputSender.holding) return
        // col joypad il fuoco resta dov'è stato fatto il clic (il gioco, o un menu che altrimenti si chiuderebbe):
        // i tasti volume li legge comunque il servizio
        val task = taskId
        // con una tastiera vera che non si può legare al desktop vale lo stesso: ciò che si scrive andrebbe perso
        if (directKeys && (Gamepad.connected() || PcControl.needsFocus)) {
            keptVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            keyWorker.execute {
                val stray = bringStray(task)
                if (stray > 0) try { ShizukuBridge.service?.focusTask(stray) } catch (_: Throwable) {}
            }
            return
        }
        keyWorker.execute {
            bringStray(task)
            if (InputSender.holding) return@execute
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
        handsAway = false
        com.rayneodex.hands.WatchLink.active = true
        com.rayneodex.hands.WatchLink.sync(this)
        ui.removeCallbacks(watchCheck)
        watchSilent = 0; watchTold = false
        ui.postDelayed(watchCheck, 3000)
        GlassesImu.pose.north.run { if (saved == null) Prefs.northIron?.let { saved = it }; log = PoseLog::compass }
        PcControl.start(this)
        PadMouse.start(this)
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
        ui.removeCallbacks(refocus)
        ui.removeCallbacks(lookWatch)
        PcControl.stop()
        PadMouse.stop()
        padHands = false; padAir = false
        com.rayneodex.hands.WatchLink.active = false
        ui.removeCallbacks(watchCheck)
        hideRenderer()
        DesktopSession.stop()
        GlassesImu.stop()
        FaceCamera.stop()
        phonePose.stop()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        scheduleTickIfNeeded()
    }

    /**
     * In 3D gli occhiali chiedono 3840x1080. Se il telefono non lo accetta, il collegamento ripiega su 640x480 e restano neri:
     * lo si dice sul telefono e si annota cosa chiedevano.
     */
    private fun check3d(id: Int) {
        val d = displays.getDisplay(id) ?: return
        val m = d.supportedModes
        if (id == Display.DEFAULT_DISPLAY || m.isEmpty() || m.any { it.physicalWidth > 640 } || !d.name.contains("glass", true)) return
        Log.w(TAG, "occhiali in 3D: il telefono offre solo ${m[0].physicalWidth}x${m[0].physicalHeight}")
        android.widget.Toast.makeText(this, tr("Questo telefono non accetta il 3D degli occhiali: ripremi i due tasti per tornare al 2D", "This phone does not accept the glasses' 3D mode: press the two buttons again to return to 2D"), android.widget.Toast.LENGTH_LONG).show()
        Thread {
            val s = try { ShizukuBridge.service?.exec("cat /sys/class/drm/card*-DP-*/modes; od -An -v -tx1 /sys/class/drm/card*-DP-*/edid") } catch (_: Throwable) { null }
            Log.w(TAG, "occhiali in 3D, EDID: ${s?.replace(Regex("\\s+"), " ")}")
        }.start()
    }

    private fun findGlassesDisplay(): Display? = GlassesDisplay.find(displays)

    private fun showRenderer() {
        if (fittingGlasses) return
        hideRenderer()
        val glasses = findGlassesDisplay()
        if (glasses == null) {
            showPreview()
            return
        }
        if (Prefs.glassesDpi >= 0) Cinema.restoreSize(glasses.displayId)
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
        HoloDesk.visible = true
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
        HoloDesk.visible = true
        val view = GLSurfaceView(this).apply {
            setEGLContextClientVersion(3)
            preserveEGLContextOnPause = true
            setRenderer(r)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
        previewView = view
        // l'anteprima va dove si guarda: nella schermata del mouse se è aperta
        val host = if (padOpen) padPreview else home.preview
        host.addView(view, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
        ))
    }

    private fun hideRenderer() {
        HoloDesk.visible = false
        HoloDesk.close()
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
            check3d(displayId)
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
            GlassesImu.status = "occhiali non trovati su USB"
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
                    if (com.rayneodex.usb.GlassesModel.of(dev) != null) {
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
            intent.getStringExtra("occhiali")?.let { mode ->
                Thread { com.rayneodex.desktop.FakeGlasses.set(mode) }.start()
                return
            }
            intent.getStringExtra("giro")?.let { text ->
                PoseHub.tour = try { com.rayneodex.pose.HeadTour(text, System.nanoTime()) } catch (_: RuntimeException) { null }
                return
            }
            if (intent.hasExtra("colori")) {
                Prefs.colors = intent.getIntExtra("colori", 0).coerceIn(0, Prefs.COLORS_HDR_FULL)
                return HdrVeil.refresh()
            }
            intent.getStringExtra("passi")?.let { text ->
                FaceCamera.fake = try { com.rayneodex.pose.FakePath(text) } catch (_: RuntimeException) { null }
                return if (FaceCamera.fake != null) startWalk() else closePad()
            }
            if (intent.hasExtra("tasca")) return if (intent.getBooleanExtra("tasca", true)) startPocket() else closePad()
            if (intent.hasExtra("cammina")) return if (intent.getBooleanExtra("cammina", true)) startWalk() else closePad()
            if (intent.hasExtra("pizzichi")) return pinchDrill()
            when (intent.getStringExtra("flusso")) {
                "prova" -> return flowTest()
                "conti" -> return flowAgain()
                "cancella" -> return flowForget()
            }
            if (intent.hasExtra("joypad")) return if (intent.getBooleanExtra("joypad", true)) joypad() else closeJoypad()
            val dir = getExternalFilesDir(null) ?: return
            if (intent.hasExtra("mani")) {
                val secs = intent.getIntExtra("mani", 30).coerceIn(1, 120)
                val r = com.rayneodex.hands.HandRecord(java.io.File(dir, "mani.csv"), System.nanoTime() + secs * 1_000_000_000L)
                HandInput.record = r
                ui.postDelayed({ r.finish() }, secs * 1000L + 500)
                return
            }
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
        private const val LOOK_MS = 1500L
        private const val STRAY_MS = 5000L

        private const val TAG = "RayNeoDesk"
        private const val ACTION_USB_PERMISSION = "com.rayneodex.USB_PERMISSION"
        private const val MAX_CINEMA_RETRIES = 10
        private const val CAMERA_REQUEST = 2
        private val DEPTH = listOf("no", "naturale", "accentuata")
        private val ACCENT = Color.rgb(112, 56, 20)
        private val CINEMA = Color.rgb(86, 34, 52)
        private val HOT = Color.rgb(230, 70, 60)
        private val STOP = Color.rgb(96, 28, 22)
        private val BUTTON = Color.rgb(44, 37, 37)
        private val GREY = Color.rgb(140, 140, 150)
        private val GOOD = Color.rgb(76, 175, 80)
        private val WARN = Color.rgb(255, 179, 0)
        private val OFF = Color.rgb(110, 110, 115)
    }
}
