package com.rayneodex.ui

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.rayneodex.BuildConfig
import com.rayneodex.Prefs
import com.rayneodex.desktop.Cursor
import com.rayneodex.desktop.DesktopSession
import com.rayneodex.desktop.DesktopWindows
import com.rayneodex.pose.PhonePose
import com.rayneodex.pose.PoseHub
import com.rayneodex.render.SpatialPresentation
import com.rayneodex.render.SpatialRenderer
import com.rayneodex.shizuku.ShizukuBridge
import com.rayneodex.usb.GlassesImu
import java.util.Locale

/**
 * Fase 1: avvio, diagnostica e touchpad provvisorio.
 * Con gli occhiali collegati il desktop va sugli occhiali in 3DoF; senza occhiali
 * c'è un'anteprima qui sul telefono, mossa dai sensori del telefono.
 */
class MainActivity : Activity() {
    private lateinit var usb: UsbManager
    private lateinit var displays: DisplayManager
    private lateinit var statusView: TextView
    private lateinit var previewBox: FrameLayout
    private val ui = Handler(Looper.getMainLooper())

    private var running = false
    private var renderer: SpatialRenderer? = null
    private var presentation: SpatialPresentation? = null
    private var previewView: GLSurfaceView? = null
    private lateinit var phonePose: PhonePose

    private val toggleButtons = mutableListOf<Pair<Button, () -> String>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        ShizukuBridge.init()
        DesktopWindows.init(this)
        usb =getSystemService(UsbManager::class.java)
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

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        stopAll()
        try {
            unregisterReceiver(usbReceiver)
        } catch (_: Throwable) {
        }
        displays.unregisterDisplayListener(displayListener)
        super.onDestroy()
    }

    // ------------------------------------------------------------------ interfaccia

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }

        val controls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 16, 16, 8) }
        statusView = TextView(this).apply {
            setTextColor(Color.rgb(220, 220, 220))
            textSize = 12f
            typeface = android.graphics.Typeface.MONOSPACE
        }
        controls.addView(statusView)

        controls.addView(row(
            button("Avvia") { startAll() },
            button("Ferma") { stopAll() },
            button("Ricentra") { PoseHub.recenter(); Cursor.center() },
            button("Ricalibra") { GlassesImu.pose.recalibrate() },
        ))
        controls.addView(row(
            button("Home") { DesktopSession.key(KeyEvent.KEYCODE_HOME) },
            button("Indietro") { DesktopSession.key(KeyEvent.KEYCODE_BACK) },
            button("Chrome") { DesktopSession.launch("com.android.chrome/com.google.android.apps.chrome.Main") },
            button("Shizuku") { ShizukuBridge.connect() },
        ))
        controls.addView(row(
            toggle({ if (Prefs.curved) "Curvo" else "Piatto" }) { Prefs.curved = !Prefs.curved },
            button("Schermo −") { Prefs.panelDeg = (Prefs.panelDeg - 4f).coerceAtLeast(16f); Prefs.save() },
            button("Schermo +") { Prefs.panelDeg = (Prefs.panelDeg + 4f).coerceAtMost(120f); Prefs.save() },
            toggle({ if (Prefs.phoneFallback) "Telefono: sì" else "Telefono: no" }) {
                Prefs.phoneFallback = !Prefs.phoneFallback
            },
        ))
        controls.addView(row(
            toggle({ "Assi A" + if (Prefs.flipX) " ✓" else "" }) {
                Prefs.flipX = !Prefs.flipX; GlassesImu.pose.rebuildMount()
            },
            toggle({ "Assi B" + if (Prefs.flipUp) " ✓" else "" }) {
                Prefs.flipUp = !Prefs.flipUp; GlassesImu.pose.rebuildMount()
            },
            toggle({ "Giro inv." + if (Prefs.invertGyro) " ✓" else "" }) {
                Prefs.invertGyro = !Prefs.invertGyro; GlassesImu.pose.recalibrate()
            },
            button("Previsione") {
                Prefs.predictionMs = when (Prefs.predictionMs) { 0f -> 8f; 8f -> 12f; 12f -> 18f; 18f -> 25f; else -> 0f }
                Prefs.save()
            },
        ))

        val scroll = ScrollView(this).apply { addView(controls) }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.9f))

        previewBox = FrameLayout(this).apply { setBackgroundColor(Color.rgb(8, 8, 8)) }
        root.addView(previewBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.7f))

        root.addView(TouchpadView(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        // Android 15+ disegna sotto le barre di sistema: lascia lo spazio della barra di stato e di navigazione.
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(root)
    }

    private fun row(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        for (v in views) addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    private fun button(text: String, action: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 12f
        setOnClickListener { action() }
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

    private fun updateStatus() {
        val p = GlassesImu.pose
        val a = p.accel
        val g = p.gyroDeg
        val ang = PoseHub.angles()
        val glasses = findGlassesDisplay()
        val sb = StringBuilder()
        sb.append("RayNeo Desk ${BuildConfig.VERSION_NAME}  —  ${if (running) "IN FUNZIONE" else "fermo"}\n")
        sb.append("Shizuku: ${ShizukuBridge.status}\n")
        sb.append("Desktop: ${DesktopSession.status}\n")
        val wins = DesktopWindows.windows.filter { it.visible && it.type == 1 }
        sb.append("Finestre: ${DesktopWindows.status}, ${wins.size} aperte")
        if (wins.isNotEmpty()) sb.append(" (").append(wins.joinToString { "${it.pkg.substringAfterLast('.')}:${if (it.mode == 5) "fin" else "full"}" }).append(")")
        sb.append('\n')
        sb.append("Display occhiali: ${glasses?.let { "${it.displayId} ${it.name} ${it.mode.physicalWidth}x${it.mode.physicalHeight}@${it.mode.refreshRate.toInt()}Hz" } ?: "non trovato (anteprima sul telefono)"}\n")
        sb.append("IMU occhiali: ${GlassesImu.status}, ${fmt(GlassesImu.rateHz)} Hz, ${fmt(GlassesImu.temperature)} °C\n")
        sb.append("Calibrazione: ${p.status}\n")
        sb.append("acc ${fmt(a[0])} ${fmt(a[1])} ${fmt(a[2])}  giro ${fmt(g[0])} ${fmt(g[1])} ${fmt(g[2])}\n")
        sb.append("Posa da: ${PoseHub.sourceName()}")
        if (ang != null) sb.append("  imb ${fmt(ang[0])}° becc ${fmt(ang[1])}° roll ${fmt(ang[2])}°")
        sb.append("\nSchermo ${Prefs.panelDeg.toInt()}°, campo visivo ${Prefs.hfovDeg.toInt()}°, previsione ${Prefs.predictionMs.toInt()} ms")
        statusView.text = sb.toString()
        for ((b, label) in toggleButtons) b.text = label()
    }

    private fun fmt(v: Float) = String.format(Locale.ROOT, "%.1f", v)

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
        running = false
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
            previewBox.addView(view, FrameLayout.LayoutParams(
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
            previewBox.removeView(it)
        }
        previewView = null
        renderer?.release()
        renderer = null
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {
            // Occhiali collegati mentre l'anteprima è sul telefono: passa agli occhiali.
            if (running && presentation == null && findGlassesDisplay() != null) showRenderer()
        }

        // Occhiali scollegati: la Presentation si chiude da sola e il suo listener torna all'anteprima.
        override fun onDisplayRemoved(displayId: Int) {}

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
    }
}
