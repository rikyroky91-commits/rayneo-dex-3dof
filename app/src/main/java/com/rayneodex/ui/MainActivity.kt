package com.rayneodex.ui

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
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
import com.rayneodex.Prefs
import com.rayneodex.desktop.AirMouse
import com.rayneodex.desktop.Cinema
import com.rayneodex.desktop.Cursor
import com.rayneodex.desktop.DesktopSession
import com.rayneodex.desktop.DesktopWindows
import com.rayneodex.desktop.InputSender
import com.rayneodex.pose.PhonePose
import com.rayneodex.pose.PoseHub
import com.rayneodex.render.SpatialPresentation
import com.rayneodex.render.SpatialRenderer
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
    private lateinit var mainPage: View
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
    private lateinit var cinemaBar: LinearLayout
    /** Modalità cinema attiva (l'app video è sugli occhiali o, senza occhiali, sul desktop). */
    private var cinemaOn = false

    private var running = false
    private var renderer: SpatialRenderer? = null
    private var presentation: SpatialPresentation? = null
    private var previewView: GLSurfaceView? = null
    private lateinit var phonePose: PhonePose

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        ShizukuBridge.init()
        DesktopWindows.init(this)
        usb = getSystemService(UsbManager::class.java)
        displays = getSystemService(DisplayManager::class.java)
        phonePose = PhonePose(this)
        PoseHub.phone = phonePose
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()

        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        registerUsbReceiver(filter)
        displays.registerDisplayListener(displayListener, ui)
        ui.post(tick)
        ShizukuBridge.connect()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED && running) startImu()
    }

    override fun onPause() {
        super.onPause()
        AirMouse.touching = false
        AirMouse.buttonHeld = false
        if (InputSender.dragging) InputSender.dragEnd()
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        AirMouse.stop()
        stopAll()
        try {
            unregisterReceiver(usbReceiver)
        } catch (_: Throwable) {
        }
        displays.unregisterDisplayListener(displayListener)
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
        }.apply { background = card() ; clipToOutline = true }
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
            text = "YouTube, Netflix, Prime... direttamente sugli occhiali: HDR e protezione anticopia veri, schermo fisso."
            textSize = 12f
            setTextColor(GREY)
            setPadding(dp(4), dp(4), dp(4), 0)
        })

        section(page, "Desktop")
        page.addView(row(
            button("Home") { DesktopSession.key(KeyEvent.KEYCODE_HOME) },
            button("Indietro") { DesktopSession.key(KeyEvent.KEYCODE_BACK) },
            button("Affianca") { DesktopWindows.tileAll() },
            button("Ricentra") { PoseHub.recenter(); Cursor.center() },
        ))

        section(page, "Schermo virtuale")
        page.addView(row(
            toggle({ if (Prefs.curved) "Curvo" else "Piatto" }) { Prefs.curved = !Prefs.curved },
            button("Più piccolo") { Prefs.panelDeg = (Prefs.panelDeg - 4f).coerceAtLeast(16f); Prefs.save() },
            button("Più grande") { Prefs.panelDeg = (Prefs.panelDeg + 4f).coerceAtMost(120f); Prefs.save() },
            toggle({ "Prev. ${Prefs.predictionMs.toInt()} ms" }) {
                Prefs.predictionMs = when (Prefs.predictionMs) { 0f -> 8f; 8f -> 12f; 12f -> 18f; 18f -> 25f; else -> 0f }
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
            toggle({
                "Colpetto sul retro: " + when (Prefs.backTapLevel) { 0 -> "spento"; 1 -> "leggero"; 2 -> "medio"; else -> "forte" }
            }) { Prefs.backTapLevel = (Prefs.backTapLevel + 1) % 4 },
            toggle({ "Secondo dito = clic: " + if (Prefs.secondFingerClick) "sì" else "no" }) {
                Prefs.secondFingerClick = !Prefs.secondFingerClick
            },
        ))

        section(page, "Occhiali (taratura)")
        page.addView(row(
            button("Ricalibra") { GlassesImu.pose.recalibrate() },
            toggle({ "Assi A" + if (Prefs.flipX) " ✓" else "" }) {
                Prefs.flipX = !Prefs.flipX; GlassesImu.pose.rebuildMount()
            },
            toggle({ "Assi B" + if (Prefs.flipUp) " ✓" else "" }) {
                Prefs.flipUp = !Prefs.flipUp; GlassesImu.pose.rebuildMount()
            },
            toggle({ "Giro inv." + if (Prefs.invertGyro) " ✓" else "" }) {
                Prefs.invertGyro = !Prefs.invertGyro; GlassesImu.pose.recalibrate()
            },
        ))
        page.addView(row(
            toggle({ if (Prefs.phoneFallback) "Senza occhiali: segui il telefono" else "Senza occhiali: schermo fermo" }) {
                Prefs.phoneFallback = !Prefs.phoneFallback
            },
            button("Ricollega Shizuku") { ShizukuBridge.connect() },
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
        pad = PadView(this) { closePad() }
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
            b("Esci") { exitCinema() }
        }
        padLayer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
            addView(padPreview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(pad, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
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
        setContentView(root)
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
            updateStatus()
            ui.postDelayed(this, 250)
        }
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
        sb.line(if (shizukuOk) GOOD else WARN, "Shizuku", ShizukuBridge.status)
        val deskId = DesktopSession.displayId
        val wins = DesktopWindows.windows.count { it.visible && it.type == 1 }
        when {
            deskId >= 0 -> sb.line(GOOD, "Desktop", "attivo, ${if (wins == 1) "1 finestra" else "$wins finestre"}")
            running -> sb.line(WARN, "Desktop", DesktopSession.status)
            else -> sb.line(OFF, "Desktop", "fermo")
        }
        if (glasses != null) {
            sb.line(GOOD, "Occhiali", "${glasses.mode.physicalWidth}×${glasses.mode.physicalHeight} a ${glasses.mode.refreshRate.toInt()} Hz, HDR: ${hdrTypes(glasses)}")
        } else {
            sb.line(OFF, "Occhiali", "non collegati")
        }
        if (cinemaOn) sb.line(GOOD, "Cinema", "${Cinema.appName} ${if (Cinema.onGlasses) "sugli occhiali" else "sul desktop (senza occhiali: niente HDR)"} · ${Cinema.status}")
        val imu = GlassesImu.isStreaming()
        sb.line(
            if (imu && GlassesImu.pose.calibrated) GOOD else if (imu) WARN else OFF,
            "Movimento testa",
            if (imu) "${GlassesImu.pose.status}, ${fmt(GlassesImu.rateHz)} Hz" else PoseHub.sourceName(),
        )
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
            d.append("Shizuku: ${ShizukuBridge.status}\n")
            d.append("Desktop: ${DesktopSession.status}\n")
            d.append("Finestre: ${DesktopWindows.status}\n")
            for (w in DesktopWindows.windows.filter { it.visible && it.type == 1 }) {
                d.append("  #${w.taskId} ${w.pkg} ${if (w.mode == 5) "finestra" else "schermo intero"} ${w.bounds.toShortString()}\n")
            }
            d.append("Display occhiali: ${glasses?.let { "${it.displayId} ${it.name}, HDR ${hdrTypes(it)}" } ?: "-"}\n")
            val desk = if (deskId >= 0) displays.getDisplay(deskId) else null
            d.append("HDR desktop: ${desk?.let { hdrTypes(it) } ?: "-"}; telefono ${hdrTypes(displays.getDisplay(Display.DEFAULT_DISPLAY))}\n")
            d.append("IMU occhiali: ${GlassesImu.status}, ${fmt(GlassesImu.rateHz)} Hz, ${fmt(GlassesImu.temperature)} °C\n")
            d.append("Calibrazione: ${p.status}\n")
            d.append("acc ${fmt(a[0])} ${fmt(a[1])} ${fmt(a[2])}  giro ${fmt(g[0])} ${fmt(g[1])} ${fmt(g[2])}\n")
            d.append("Posa da: ${PoseHub.sourceName()}")
            if (ang != null) d.append("  imb ${fmt(ang[0])}° becc ${fmt(ang[1])}° roll ${fmt(ang[2])}°")
            d.append("\nSchermo ${Prefs.panelDeg.toInt()}°, campo visivo ${Prefs.hfovDeg.toInt()}°, previsione ${Prefs.predictionMs.toInt()} ms\n")
            d.append("Mouse aereo: ${fmt(Prefs.airGain)} px/°, giroscopio ${fmt(AirMouse.rateHz)} Hz, touchpad ×${fmt(Prefs.touchSensitivity)}, colpetti sul retro ${AirMouse.backTaps}\n")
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
        padOpen = true
        pad.airMode = air
        val black = findGlassesDisplay() != null
        pad.blackScreen = black
        padPreview.visibility = if (black) View.GONE else View.VISIBLE
        padLayer.visibility = View.VISIBLE
        if (air) AirMouse.start(this) else AirMouse.stop()
        // schermo nero OLED: barre di sistema nascoste e luminosità al minimo (con gli occhiali)
        window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        window.attributes = window.attributes.apply {
            screenBrightness = if (black) 0.01f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        if (wantRenderer()) showRenderer()
    }

    private fun closePad() {
        if (!padOpen) return
        if (cinemaOn) { exitCinema(); return }
        padOpen = false
        AirMouse.stop()
        if (InputSender.dragging) InputSender.dragEnd()
        padLayer.visibility = View.GONE
        window.insetsController?.show(WindowInsets.Type.systemBars())
        window.attributes = window.attributes.apply {
            screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        if (wantRenderer()) showRenderer()
    }

    /** Il renderer 3DoF serve, tranne quando la modalità cinema occupa gli occhiali. */
    private fun wantRenderer() = running && presentation == null && !(cinemaOn && Cinema.onGlasses)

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

    private fun startCinema(pkg: String, name: String) {
        val component = packageManager.getLaunchIntentForPackage(pkg)?.component?.flattenToShortString() ?: return
        if (!running) startAll()
        val glasses = findGlassesDisplay()
        val target = glasses ?: DesktopSession.displayId.takeIf { it >= 0 }?.let { displays.getDisplay(it) }
        if (target == null) {
            // il desktop sta ancora partendo: riprova tra poco
            ui.postDelayed({ startCinema(pkg, name) }, 800)
            return
        }
        cinemaOn = true
        // con gli occhiali la Presentation 3DoF lascia il posto all'app video
        if (glasses != null) hideRenderer()
        Cinema.start(this, target, glasses != null, pkg, component, name)
        openPad(air = true)
        cinemaBar.visibility = View.VISIBLE
    }

    private fun exitCinema() {
        if (!cinemaOn) return
        Cinema.stop()
        cinemaOn = false
        cinemaBar.visibility = View.GONE
        closePad()
        if (wantRenderer()) showRenderer()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (padOpen) closePad()
        else @Suppress("DEPRECATION") super.onBackPressed()
    }

    /** Con il mouse aperto: Volume − = clic sinistro (tenuto = trascina), Volume + = clic destro. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // in modalità cinema i tasti volume restano il volume
        if (padOpen && !cinemaOn && (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || event.keyCode == KeyEvent.KEYCODE_VOLUME_UP)) {
            val down = event.action == KeyEvent.ACTION_DOWN
            // il dito sul tasto fa sobbalzare il telefono: cursore fermo un attimo, e non è un colpetto sul retro
            AirMouse.noteInput()
            if (event.repeatCount == 0) AirMouse.freeze(120)
            if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                if (down && event.repeatCount == 0) {
                    AirMouse.buttonHeld = true
                    InputSender.dragStart()
                } else if (!down) {
                    InputSender.dragEnd()
                    AirMouse.buttonHeld = false
                }
            } else if (!down) {
                InputSender.click(MotionEvent.BUTTON_SECONDARY)
            }
            if (!down) pad.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    // ------------------------------------------------------------------ avvio / arresto

    private fun startAll() {
        if (running) return
        running = true
        ShizukuBridge.connect()
        startImu()
        phonePose.start()
        showRenderer()
    }

    private fun stopAll() {
        if (!running) return
        exitCinema()
        running = false
        closePad()
        hideRenderer()
        DesktopSession.stop()
        GlassesImu.stop()
        phonePose.stop()
    }

    private fun findGlassesDisplay(): Display? =
        displays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull {
            it.displayId != Display.DEFAULT_DISPLAY &&
                it.displayId != DesktopSession.displayId &&
                !it.name.contains(DesktopSession.NAME) &&
                !it.name.contains("scrcpy")
        }

    private fun showRenderer() {
        hideRenderer()
        val r = SpatialRenderer()
        renderer = r
        val glasses = findGlassesDisplay()
        if (glasses != null) {
            presentation = SpatialPresentation(this, glasses, r).also {
                it.setOnDismissListener { if (running && presentation === it) ui.post { showRenderer() } }
                it.show()
            }
        } else {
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
    }

    private fun hideRenderer() {
        presentation?.let {
            presentation = null
            it.dismiss()
        }
        previewView?.let {
            it.onPause()
            (it.parent as? ViewGroup)?.removeView(it)
        }
        previewView = null
        renderer?.release()
        renderer = null
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {
            // Occhiali collegati mentre l'anteprima è sul telefono: passa agli occhiali.
            if (wantRenderer() && findGlassesDisplay() != null && !cinemaOn) {
                showRenderer()
                if (padOpen) openPad(pad.airMode)
            }
        }

        // Occhiali scollegati: la Presentation si chiude da sola e il suo listener torna all'anteprima.
        override fun onDisplayRemoved(displayId: Int) {
            // occhiali scollegati durante il film
            if (cinemaOn && Cinema.onGlasses && displayId == Cinema.displayId) exitCinema()
            if (padOpen) ui.postDelayed({ if (padOpen) openPad(pad.airMode) }, 300)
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
        } else {
            val pi = PendingIntent.getBroadcast(
                this, 0, Intent(ACTION_USB_PERMISSION).setPackage(packageName), PendingIntent.FLAG_MUTABLE,
            )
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
                        if (running) startImu()
                    } else {
                        GlassesImu.status = "permesso USB negato"
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    if (dev != null && dev.vendorId == GlassesImu.VID && dev.productId == GlassesImu.PID) {
                        GlassesImu.stop()
                        GlassesImu.status = "occhiali scollegati"
                    }
                }
            }
        }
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
        private const val ACTION_USB_PERMISSION = "com.rayneodex.USB_PERMISSION"
        private val ACCENT = Color.rgb(46, 110, 230)
        private val CINEMA = Color.rgb(150, 60, 200)
        private val STOP = Color.rgb(170, 50, 45)
        private val BUTTON = Color.rgb(44, 46, 54)
        private val GREY = Color.rgb(140, 140, 150)
        private val GOOD = Color.rgb(76, 175, 80)
        private val WARN = Color.rgb(255, 179, 0)
        private val OFF = Color.rgb(110, 110, 115)
    }
}
