package com.rayneodex.ui

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.rayneodex.BuildConfig
import com.rayneodex.Languages
import com.rayneodex.Prefs
import com.rayneodex.desktop.DesktopSession
import com.rayneodex.pose.AxisSolver
import com.rayneodex.shizuku.ShizukuBridge
import com.rayneodex.usb.GlassesImu
import com.rayneodex.shown
import com.rayneodex.tr
import com.rayneodex.usb.GlassesModel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Test guidato degli occhiali: controlla sensore e schermi, ricava gli assi con tre movimenti della testa,
 * misura la deriva, verifica il risultato e prepara un rapporto di testo da condividere.
 * Le istruzioni sono anche a voce, perché durante il test si guarda negli occhiali.
 */
class GlassesTestActivity : Activity() {
    private enum class Step { INTRO, WAIT_IMU, STILL, YAW, PITCH, ROLL, RESULT, DRIFT, VERIFY_YAW, VERIFY_PITCH, DONE }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var usb: UsbManager
    private lateinit var displays: DisplayManager
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private lateinit var titleView: TextView
    private lateinit var textView: TextView
    private lateinit var liveView: TextView
    private lateinit var buttons: LinearLayout
    private lateinit var reportView: TextView

    private var step = Step.INTRO
    private var stepStart = 0L
    private var startedImu = false
    private val log = ArrayList<String>()

    // --- dati raccolti dal thread USB (sotto lock) ---
    private val lock = Any()
    private var sampling: Step? = null
    private var lastT = 0L
    private var stillN = 0
    private var stillStart = 0L
    private val sumA = DoubleArray(3)
    private val sumG = DoubleArray(3)
    private val sumG2 = DoubleArray(3)
    private val integ = AxisSolver.PeakIntegrator()
    private var samples = 0L

    // --- risultati ---
    private var gravity: FloatArray? = null
    private var biasDeg = FloatArray(3)
    private var noiseDeg = FloatArray(3)
    private val peaks = HashMap<Step, FloatArray>()
    private var solved: AxisSolver.Result? = null
    private var applied = false
    private var previousAxes = ""
    private var driftStartYaw = Float.NaN
    private var driftStartNs = 0L
    private var driftDegPerMin = Float.NaN
    private var verifyYawMax = 0f
    private var verifyPitchMax = 0f
    private var verifyYawOk: Boolean? = null
    private var verifyPitchOk: Boolean? = null
    private var report = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        usb = getSystemService(UsbManager::class.java)
        displays = getSystemService(DisplayManager::class.java)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Languages.locale
                ttsReady = true
            }
        }
        val filter = IntentFilter(ACTION_USB_PERMISSION)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(permissionReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(permissionReceiver, filter)
        GlassesImu.probe = { ax, ay, az, gx, gy, gz, t -> onSample(ax, ay, az, gx, gy, gz, t) }
        go(Step.INTRO)
        ui.post(tick)
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        GlassesImu.probe = null
        try { unregisterReceiver(permissionReceiver) } catch (_: Throwable) {}
        tts?.shutdown()
        if (startedImu) GlassesImu.stop()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ interfaccia

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun buildUi() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(28))
        }
        page.addView(TextView(this).apply {
            text = tr("Prova occhiali", "Glasses test")
            textSize = 24f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        titleView = TextView(this).apply {
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.rgb(255, 200, 130))
            setPadding(0, dp(18), 0, dp(6))
        }
        textView = TextView(this).apply {
            textSize = 17f
            setTextColor(Color.rgb(225, 225, 230))
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        liveView = TextView(this).apply {
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.rgb(150, 220, 170))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply { setColor(Color.rgb(33, 23, 18)); cornerRadius = dp(10).toFloat() }
        }
        buttons = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        reportView = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.rgb(207, 184, 162))
            setTextIsSelectable(true)
            setPadding(0, dp(16), 0, 0)
        }
        page.addView(titleView)
        page.addView(textView)
        page.addView(liveView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
        page.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
        page.addView(reportView)
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(20, 11, 7))
            addView(page)
        }
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(scroll)
    }

    private fun setButtons(vararg items: Pair<String, () -> Unit>) {
        buttons.removeAllViews()
        for ((i, item) in items.withIndex()) {
            buttons.addView(Button(this).apply {
                text = item.first
                isAllCaps = false
                textSize = 16f
                setTextColor(Color.WHITE)
                backgroundTintList = ColorStateList.valueOf(if (i == 0) Color.rgb(112, 56, 20) else Color.rgb(44, 37, 37))
                setOnClickListener { item.second() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)).apply { topMargin = dp(6) })
        }
    }

    private fun say(title: String, text: String, voice: String? = null) {
        titleView.text = title
        textView.text = text
        if (voice != null && ttsReady) tts?.speak(voice, TextToSpeech.QUEUE_FLUSH, null, "step")
    }

    private fun buzz(ms: Long = 60) {
        try {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
                ?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Throwable) {
        }
    }

    // ------------------------------------------------------------------ passi

    private fun go(next: Step) {
        step = next
        stepStart = SystemClock.elapsedRealtime()
        synchronized(lock) {
            sampling = null
            integ.reset()
        }
        reportView.text = ""
        when (next) {
            Step.INTRO -> {
                say(
                    tr("Prima di iniziare", "Before you start"),
                    "1. " + tr("Collega gli occhiali al telefono e indossali.", "Plug the glasses into the phone and put them on.") + "\n" +
                        "2. " + tr("Stai seduto con la schiena dritta e guarda davanti a te.", "Sit up straight and look ahead.") + "\n" +
                        "3. " + tr("Segui le istruzioni: sono anche a voce e ogni passo dura pochi secondi.", "Follow the instructions: they are spoken too, and each step takes a few seconds.") + "\n\n" +
                        tr("Alla fine l'app imposta da sola gli assi del sensore e prepara un rapporto da condividere.", "At the end the app sets the sensor axes by itself and prepares a report to share."),
                )
                setButtons(tr("Inizia", "Start") to { startTest() }, tr("Solo rapporto (senza movimenti)", "Report only (no movements)") to { finishTest(skipped = true) })
            }
            Step.WAIT_IMU -> {
                say(tr("Collegamento al sensore", "Connecting to the sensor"), tr("Aspetto i dati del sensore degli occhiali…", "Waiting for data from the glasses' sensor…"))
                setButtons(tr("Annulla", "Cancel") to { go(Step.INTRO) })
            }
            Step.STILL -> {
                resetStill()
                synchronized(lock) { sampling = Step.STILL }
                say(tr("Testa ferma", "Head still"), tr("Guarda dritto davanti a te e tieni la testa ferma.", "Look straight ahead and keep your head still."), tr("Guarda dritto e tieni la testa ferma.", "Look straight ahead and keep your head still."))
                setButtons(tr("Annulla", "Cancel") to { go(Step.INTRO) })
            }
            Step.YAW, Step.PITCH, Step.ROLL -> {
                synchronized(lock) { sampling = next }
                when (next) {
                    Step.YAW -> say(tr("Gira la testa a destra", "Turn your head right"), tr("Gira la testa verso destra, di almeno 30 gradi, poi torna al centro.", "Turn your head to the right by at least 30 degrees, then come back to the centre."), tr("Gira la testa a destra, poi torna al centro.", "Turn your head right, then come back to the centre."))
                    Step.PITCH -> say(tr("Guarda in alto", "Look up"), tr("Alza lo sguardo verso il soffitto, poi torna al centro.", "Look up towards the ceiling, then come back to the centre."), tr("Guarda in alto, poi torna al centro.", "Look up, then come back to the centre."))
                    else -> say(tr("Inclina verso destra", "Tilt to the right"), tr("Inclina la testa verso la spalla destra, poi torna dritto.", "Tilt your head towards your right shoulder, then straighten up."), tr("Inclina la testa verso la spalla destra, poi torna dritto.", "Tilt your head towards your right shoulder, then straighten up."))
                }
                setButtons(tr("Ricomincia questo passo", "Restart this step") to { go(next) }, tr("Annulla", "Cancel") to { go(Step.INTRO) })
            }
            Step.RESULT -> showResult()
            Step.DRIFT -> {
                driftStartYaw = Float.NaN
                say(tr("Testa ferma 10 secondi", "Head still for 10 seconds"), tr("Guarda dritto e resta fermo: misuro quanto si sposta lo schermo da solo.", "Look straight ahead and stay still: I am measuring how far the screen moves by itself."), tr("Ora resta fermo per dieci secondi.", "Now stay still for ten seconds."))
                setButtons(tr("Salta", "Skip") to { go(Step.VERIFY_YAW) })
            }
            Step.VERIFY_YAW -> {
                GlassesImu.pose.recenter()
                verifyYawMax = 0f
                say(tr("Prova: gira a destra", "Check: turn right"), tr("Gira la testa a destra e torna al centro: controllo che gli assi nuovi funzionino.", "Turn your head right and come back to the centre: I am checking that the new axes work."), tr("Prova finale. Gira la testa a destra.", "Final check. Turn your head right."))
                setButtons(tr("Salta", "Skip") to { verifyYawOk = null; go(Step.VERIFY_PITCH) })
            }
            Step.VERIFY_PITCH -> {
                verifyPitchMax = 0f
                say(tr("Prova: guarda in alto", "Check: look up"), tr("Guarda in alto e torna al centro.", "Look up and come back to the centre."), tr("Ora guarda in alto.", "Now look up."))
                setButtons(tr("Salta", "Skip") to { verifyPitchOk = null; finishTest() })
            }
            Step.DONE -> Unit
        }
    }

    private fun startTest() {
        log.clear()
        peaks.clear()
        solved = null
        applied = false
        driftDegPerMin = Float.NaN
        verifyYawOk = null
        verifyPitchOk = null
        if (!ensureImu()) return
        go(Step.WAIT_IMU)
    }

    /** Avvia il sensore se serve. Falso se gli occhiali non ci sono o manca il permesso (richiesto). */
    private fun ensureImu(): Boolean {
        if (GlassesImu.isRunning()) return true
        val dev = GlassesImu.find(usb)
        if (dev == null) {
            say(tr("Occhiali non trovati", "Glasses not found"), tr("Non vedo gli occhiali sulla porta USB-C. Collegali e riprova.", "The glasses are not visible on the USB-C port. Plug them in and try again.") + "\n\n" + tr("Puoi comunque creare il rapporto: contiene le informazioni su schermi e telefono.", "You can still create the report: it holds details about screens and phone."))
            setButtons(tr("Riprova", "Try again") to { startTest() }, tr("Solo rapporto", "Report only") to { finishTest(skipped = true) })
            return false
        }
        if (!usb.hasPermission(dev)) {
            val pi = PendingIntent.getBroadcast(this, 1, Intent(ACTION_USB_PERMISSION).setPackage(packageName), PendingIntent.FLAG_MUTABLE)
            usb.requestPermission(dev, pi)
            say(tr("Permesso USB", "USB permission"), tr("Consenti a Real Dex for Glasses di usare gli occhiali nella finestra che è comparsa.", "Allow Real Dex for Glasses to use the glasses in the window that just appeared."))
            setButtons(tr("Riprova", "Try again") to { startTest() })
            return false
        }
        GlassesImu.start(this, dev)
        startedImu = true
        return true
    }

    private val permissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) && step == Step.INTRO) startTest()
            else if (!intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                say(tr("Permesso USB negato", "USB permission denied"), tr("Senza permesso non posso leggere il sensore degli occhiali.", "Without permission the app cannot read the glasses' sensor."))
                setButtons(tr("Riprova", "Try again") to { startTest() }, tr("Solo rapporto", "Report only") to { finishTest(skipped = true) })
            }
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            update()
            ui.postDelayed(this, 50)
        }
    }

    private fun elapsed() = SystemClock.elapsedRealtime() - stepStart

    private fun update() {
        val imu = tr("sensore", "sensor") + ": ${shown(GlassesImu.status)} [${GlassesImu.transportMode}] ${fmt(GlassesImu.rateHz)} Hz"
        when (step) {
            Step.WAIT_IMU -> {
                liveView.text = imu
                if (GlassesImu.isStreaming() && GlassesImu.rateHz > 0f) {
                    note("Sensore: ${GlassesImu.transportMode}, ${fmt(GlassesImu.rateHz)} Hz")
                    buzz(); go(Step.STILL)
                } else if (elapsed() > 8000) {
                    note("Sensore: nessun dato in 8 s (${GlassesImu.status})")
                    say(tr("Nessun dato dal sensore", "No data from the sensor"), tr("Gli occhiali sono collegati ma il sensore non manda dati. Il rapporto aiuterà a capire perché.", "The glasses are connected but the sensor sends no data. The report will help find out why."))
                    setButtons(tr("Crea il rapporto", "Create the report") to { finishTest(skipped = true) }, tr("Riprova", "Try again") to { GlassesImu.stop(); startedImu = false; startTest() })
                    step = Step.DONE
                }
            }
            Step.STILL -> updateStill(imu)
            Step.YAW, Step.PITCH, Step.ROLL -> updateMove()
            Step.DRIFT -> updateDrift()
            Step.VERIFY_YAW, Step.VERIFY_PITCH -> updateVerify()
            else -> liveView.text = imu
        }
    }

    // --- campioni dal thread USB ---
    private fun onSample(ax: Float, ay: Float, az: Float, gx: Float, gy: Float, gz: Float, t: Long) {
        synchronized(lock) {
            samples++
            val dt = if (lastT == 0L) 0f else (t - lastT) / 1e9f
            lastT = t
            when (sampling) {
                Step.STILL -> {
                    if (stillN == 0) stillStart = t
                    stillN++
                    sumA[0] += ax.toDouble(); sumA[1] += ay.toDouble(); sumA[2] += az.toDouble()
                    sumG[0] += gx.toDouble(); sumG[1] += gy.toDouble(); sumG[2] += gz.toDouble()
                    sumG2[0] += (gx * gx).toDouble(); sumG2[1] += (gy * gy).toDouble(); sumG2[2] += (gz * gz).toDouble()
                }
                Step.YAW, Step.PITCH, Step.ROLL -> if (dt in 0f..0.1f) {
                    integ.add(
                        Math.toRadians((gx - biasDeg[0]).toDouble()).toFloat(),
                        Math.toRadians((gy - biasDeg[1]).toDouble()).toFloat(),
                        Math.toRadians((gz - biasDeg[2]).toDouble()).toFloat(),
                        dt,
                    )
                }
                else -> Unit
            }
            Unit
        }
    }

    private fun resetStill() = synchronized(lock) {
        stillN = 0; stillStart = 0L
        sumA.fill(0.0); sumG.fill(0.0); sumG2.fill(0.0)
    }

    private fun updateStill(imu: String) {
        var n: Int; var dur: Float
        val mean = FloatArray(3); val acc = FloatArray(3); val std = FloatArray(3)
        synchronized(lock) {
            n = stillN
            dur = if (n > 1) (lastT - stillStart) / 1e9f else 0f
            if (n > 0) for (i in 0..2) {
                mean[i] = (sumG[i] / n).toFloat()
                acc[i] = (sumA[i] / n).toFloat()
                std[i] = sqrt(((sumG2[i] / n) - (sumG[i] / n) * (sumG[i] / n)).coerceAtLeast(0.0)).toFloat()
            }
        }
        val aMag = sqrt(acc[0] * acc[0] + acc[1] * acc[1] + acc[2] * acc[2])
        val maxStd = std.max()
        liveView.text = "$imu\n" + tr("fermo da %s s · tremolio %s °/s · gravità %s m/s²", "still for %s s · tremor %s °/s · gravity %s m/s²").format(fmt(dur), fmt(maxStd), fmt(aMag))
        if (dur < 2f) {
            if (elapsed() > 25000) {
                note("Testa ferma: non riuscito in 25 s")
                say(tr("Non riesco a misurare", "Cannot measure"), tr("Il sensore si muove troppo o i dati arrivano a scatti.", "The sensor moves too much or the data arrives unevenly."))
                setButtons(tr("Riprova", "Try again") to { go(Step.STILL) }, tr("Crea il rapporto", "Create the report") to { finishTest(skipped = true) })
                step = Step.DONE
            }
            return
        }
        if (maxStd > 2.5f) { // si è mosso: ricomincia
            resetStill()
            textView.text = tr("Ti sei mosso: guarda dritto e resta fermo.", "You moved: look straight ahead and stay still.")
            return
        }
        gravity = acc
        biasDeg = mean
        noiseDeg = std
        note("Riposo: gravità ${vec(acc)} (|g| ${fmt(aMag)}), bias giroscopio ${vec(mean)} °/s, tremolio ${vec(std)} °/s")
        buzz()
        go(Step.YAW)
    }

    private fun updateMove() {
        var cur: Float; var peak: Float
        synchronized(lock) { cur = integ.currentDeg; peak = integ.peakDeg }
        liveView.text = tr("rotazione %s° · massimo %s°", "rotation %s° · maximum %s°").format(fmt(cur), fmt(peak))
        val done = peak >= 25f && cur <= 0.4f * peak && elapsed() > 600
        val timeout = elapsed() > 12000
        if (!done && !timeout) return
        if (peak < AxisSolver.MIN_MOVE_DEG) {
            say(titleView.text.toString(), tr("Movimento troppo piccolo (%s°). Riprova con un movimento più ampio.", "Movement too small (%s°). Try again with a wider one.").format(fmt(peak)), tr("Movimento troppo piccolo, riprova.", "Movement too small, try again."))
            stepStart = SystemClock.elapsedRealtime()
            synchronized(lock) { integ.reset() }
            return
        }
        val p = synchronized(lock) { integ.peak.copyOf() }
        peaks[step] = p
        note("${label(step)}: picco ${fmt(peak)}°, asse ${vec(norm(p))}")
        buzz()
        go(when (step) { Step.YAW -> Step.PITCH; Step.PITCH -> Step.ROLL; else -> Step.RESULT })
    }

    private fun showResult() {
        val g = gravity
        val y = peaks[Step.YAW]; val p = peaks[Step.PITCH]; val r = peaks[Step.ROLL]
        if (g == null || y == null || p == null || r == null) { go(Step.INTRO); return }
        val res = AxisSolver.solve(g, y, p, r)
        solved = res
        val sb = StringBuilder()
        sb.append(tr("Movimenti: destra %s°, in alto %s°, inclinazione %s°", "Movements: right %s°, up %s°, tilt %s°").format(fmt(res.yawDeg), fmt(res.pitchDeg), fmt(res.rollDeg))).append('\n')
        sb.append(tr("Precisione", "Accuracy")).append(": ${pct(res.yawFit)} · ${pct(res.pitchFit)} · ${pct(res.rollFit)}\n")
        if (!res.ok) for (p in res.problems) sb.append("• $p\n")
        note("Assi calcolati: segno ${res.gyroSign.toInt()}, montaggio ${res.mount.joinToString(" ") { fmt(it, 3) }}, precisione ${pct(res.yawFit)}/${pct(res.pitchFit)}/${pct(res.rollFit)}, inclinazione asse ${fmt(res.yawTiltDeg)}°")
        liveView.text = sb
        if (res.ok) {
            say(tr("Assi trovati", "Axes found"), tr("I movimenti sono coerenti. Applico gli assi e faccio una prova finale.", "The movements are consistent. The axes will be applied, then a final check."), tr("Assi trovati.", "Axes found."))
            setButtons(tr("Applica gli assi e continua", "Apply the axes and continue") to { applyAxes(res) }, tr("Ripeti i movimenti", "Repeat the movements") to { go(Step.STILL) })
        } else {
            note("Problemi: ${res.problems.joinToString("; ")}")
            say(tr("Qualcosa non torna", "Something does not add up"), tr("Ripeti i movimenti con calma, uno alla volta.", "Repeat the movements calmly, one at a time."), tr("Qualcosa non torna, ripeti i movimenti.", "Something does not add up, repeat the movements."))
            setButtons(tr("Ripeti i movimenti", "Repeat the movements") to { go(Step.STILL) }, tr("Crea il rapporto senza applicare", "Create the report without applying") to { finishTest() })
        }
    }

    private fun applyAxes(res: AxisSolver.Result) {
        previousAxes = "prima: ${if (Prefs.autoMount != null) "automatici" else "manuali"} (Assi A ${Prefs.flipX}, Assi B ${Prefs.flipUp}, Giro inv. ${Prefs.invertGyro})"
        Prefs.autoMount = res.mount.copyOf()
        Prefs.invertGyro = res.gyroSign < 0f
        Prefs.save()
        GlassesImu.pose.rebuildMount(recenterAfter = false)
        GlassesImu.pose.recalibrate() // il segno del giroscopio cambia anche il bias
        applied = true
        note("Assi applicati ($previousAxes)")
        go(Step.DRIFT)
    }

    private fun headAngles(): FloatArray? {
        val m = FloatArray(9)
        if (!GlassesImu.pose.computeHead(System.nanoTime(), m)) return null
        val fx = -m[2]; val fy = -m[5]; val fz = -m[8]
        val yaw = Math.toDegrees(atan2(fx.toDouble(), (-fz).toDouble())).toFloat()
        val pitch = Math.toDegrees(asin(fy.coerceIn(-1f, 1f).toDouble())).toFloat()
        return floatArrayOf(yaw, pitch)
    }

    private fun updateDrift() {
        val pose = GlassesImu.pose
        if (!pose.calibrated) {
            liveView.text = shown(pose.status)
            if (elapsed() > 25000) {
                note("Deriva: calibrazione non riuscita (${pose.status})")
                go(Step.VERIFY_YAW)
            }
            return
        }
        val a = headAngles() ?: return
        val now = SystemClock.elapsedRealtime()
        if (driftStartYaw.isNaN()) {
            driftStartYaw = a[0]; driftStartNs = now
            pose.recenter()
            return
        }
        val secs = (now - driftStartNs) / 1000f
        liveView.text = tr("destra %s° · in alto %s°", "right %s° · up %s°").format(fmt(a[0]), fmt(a[1])) + " · ${fmt(secs)} / 10 s"
        if (secs >= 10f) {
            driftDegPerMin = a[0] / secs * 60f
            note("Deriva a testa ferma: ${fmt(driftDegPerMin)} °/min (imbardata ${fmt(a[0])}° in ${fmt(secs)} s)")
            buzz()
            go(Step.VERIFY_YAW)
        }
    }

    private fun updateVerify() {
        if (!GlassesImu.pose.calibrated) {
            liveView.text = shown(GlassesImu.pose.status)
            return
        }
        val a = headAngles() ?: return
        if (step == Step.VERIFY_YAW) {
            if (abs(a[0]) > abs(verifyYawMax)) verifyYawMax = a[0]
            liveView.text = tr("rotazione %s° · massimo %s°", "rotation %s° · maximum %s°").format(fmt(a[0]), fmt(verifyYawMax))
            if (verifyYawMax > 20f || verifyYawMax < -20f || elapsed() > 10000) {
                verifyYawOk = verifyYawMax > 20f
                note("Prova finale destra: ${if (verifyYawOk == true) "ok" else "NO"} (massimo ${fmt(verifyYawMax)}°, atteso > +20°)")
                buzz(); go(Step.VERIFY_PITCH)
            }
        } else {
            if (abs(a[1]) > abs(verifyPitchMax)) verifyPitchMax = a[1]
            liveView.text = tr("rotazione %s° · massimo %s°", "rotation %s° · maximum %s°").format(fmt(a[1]), fmt(verifyPitchMax))
            if (verifyPitchMax > 15f || verifyPitchMax < -15f || elapsed() > 10000) {
                verifyPitchOk = verifyPitchMax > 15f
                note("Prova finale in alto: ${if (verifyPitchOk == true) "ok" else "NO"} (massimo ${fmt(verifyPitchMax)}°, atteso > +15°)")
                buzz(); finishTest()
            }
        }
    }

    // ------------------------------------------------------------------ rapporto

    private fun finishTest(skipped: Boolean = false) {
        step = Step.DONE
        synchronized(lock) { sampling = null }
        if (skipped) note("Movimenti saltati")
        say(tr("Preparo il rapporto…", "Preparing the report…"), "")
        setButtons()
        thread(name = "rapporto") {
            val text = buildReport()
            val file = try {
                val dir = getExternalFilesDir(null) ?: filesDir
                File(dir, "rayneo-test-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())}.txt")
                    .also { it.writeText(text) }
            } catch (_: Throwable) {
                null
            }
            ui.post {
                report = text
                val verdict = when {
                    skipped -> tr("Rapporto pronto.", "Report ready.")
                    verifyYawOk == true && verifyPitchOk == true -> tr("Tutto ok: gli assi funzionano. Gli occhiali sono pronti per il desktop in 3DoF.", "All good: the axes work. The glasses are ready for the 3DoF desktop.")
                    applied -> tr("Assi applicati, ma la prova finale non è riuscita del tutto: manda il rapporto.", "Axes applied, but the final check did not fully pass: send the report.")
                    else -> tr("Test finito senza applicare gli assi: manda il rapporto.", "Test finished without applying the axes: send the report.")
                }
                say(tr("Fatto", "Done"), verdict + "\n\n" + tr("Condividi il rapporto (Telegram, email, Drive…) per mandarlo a chi ti aiuta.", "Share the report (Telegram, email, Drive…) with whoever is helping you.") +
                    (file?.let { "\n" + tr("Salvato anche in", "Also saved in") + " ${it.path}" } ?: ""), tr("Test finito.", "Test finished."))
                liveView.text = "Real Dex for Glasses ${BuildConfig.VERSION_NAME}"
                reportView.text = text
                setButtons(
                    tr("Condividi il rapporto", "Share the report") to { share() },
                    tr("Copia il rapporto", "Copy the report") to { copy() },
                    tr("Ripeti il test", "Repeat the test") to { go(Step.INTRO) },
                    tr("Chiudi", "Close") to { finish() },
                )
            }
        }
    }

    private fun share() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Real Dex for Glasses – rapporto del test occhiali")
            putExtra(Intent.EXTRA_TEXT, report)
        }
        startActivity(Intent.createChooser(send, tr("Condividi il rapporto", "Share the report")))
    }

    private fun copy() {
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Real Dex for Glasses", report))
        Toast.makeText(this, tr("Rapporto copiato", "Report copied"), Toast.LENGTH_SHORT).show()
    }

    private fun buildReport(): String {
        val sb = StringBuilder()
        sb.append("Real Dex for Glasses – rapporto del test occhiali\n")
        sb.append("App ${BuildConfig.VERSION_NAME} · ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(Date())}\n")
        sb.append("Telefono: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), build ${Build.DISPLAY}\n")
        sb.append("Shizuku: ${if (ShizukuBridge.service != null) "collegato" else "NON collegato"} · desktop ${if (DesktopSession.displayId >= 0) "attivo (display ${DesktopSession.displayId})" else "spento"}\n")

        sb.append("\n== Test ==\n")
        for (l in log) sb.append("- ").append(l).append('\n')
        if (log.isEmpty()) sb.append("- (nessun passo eseguito)\n")
        sb.append("Assi in uso: ${if (Prefs.autoMount != null) "automatici" else "manuali"}, Giro inv. ${Prefs.invertGyro}, Assi A ${Prefs.flipX}, Assi B ${Prefs.flipUp}\n")

        sb.append("\n== Sensore (USB) ==\n")
        sb.append("Stato: ${GlassesImu.status} [${GlassesImu.transportMode}], ${fmt(GlassesImu.rateHz)} Hz, pacchetti ${GlassesImu.packets}, ${fmt(GlassesImu.temperature)} °C\n")
        val dev = GlassesImu.find(usb)
        if (dev == null) {
            sb.append("Occhiali non riconosciuti. Dispositivi USB: ")
            sb.append(usb.deviceList.values.joinToString { "%04x:%04x".format(it.vendorId, it.productId) }.ifEmpty { "nessuno" }).append('\n')
        } else {
            val names = try { "${dev.manufacturerName} ${dev.productName}" } catch (_: Throwable) { "(nomi non leggibili senza permesso)" }
            sb.append("${GlassesModel.of(dev)?.label}: dispositivo ${"%04x:%04x".format(dev.vendorId, dev.productId)} $names, permesso ${usb.hasPermission(dev)}\n")
            for (i in 0 until dev.interfaceCount) {
                val itf = dev.getInterface(i)
                sb.append("  interfaccia ${itf.id} classe ${itf.interfaceClass}/${itf.interfaceSubclass}:")
                for (e in 0 until itf.endpointCount) {
                    val ep = itf.getEndpoint(e)
                    val type = when (ep.type) {
                        UsbConstants.USB_ENDPOINT_XFER_INT -> "int"; UsbConstants.USB_ENDPOINT_XFER_BULK -> "bulk"
                        UsbConstants.USB_ENDPOINT_XFER_ISOC -> "isoc"; else -> "ctrl"
                    }
                    sb.append(" 0x%02x %s %s %d".format(ep.address, type, if (ep.direction == UsbConstants.USB_DIR_IN) "in" else "out", ep.maxPacketSize)).append(';')
                }
                sb.append('\n')
            }
        }

        sb.append("\n== Schermi ==\n")
        val presentation = displays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).map { it.displayId }.toSet()
        for (d in displays.displays) {
            val m = d.mode
            val modes = d.supportedModes.map { "${it.physicalWidth}x${it.physicalHeight}@${fmt(it.refreshRate)}" }.distinct()
            @Suppress("DEPRECATION")
            val hdr = d.hdrCapabilities?.supportedHdrTypes?.joinToString { hdrName(it) }.orEmpty().ifEmpty { "nessuno" }
            sb.append("#${d.displayId} «${d.name}» ${m.physicalWidth}x${m.physicalHeight}@${fmt(m.refreshRate)} flag 0x${Integer.toHexString(d.flags)} (${flagNames(d.flags)})")
            if (d.displayId in presentation) sb.append(" presentazione")
            if (d.displayId == GlassesDisplay.find(displays)?.displayId) sb.append(" ← OCCHIALI")
            sb.append("\n   modi: ${modes.joinToString()}\n   HDR: $hdr · gamut ampio ${d.isWideColorGamut} · stato ${d.state}\n")
        }

        val svc = ShizukuBridge.service
        if (svc != null) {
            sb.append("\n== Dettagli di sistema (Shizuku) ==\n")
            try {
                val dump = svc.exec("dumpsys display")
                dump.lineSequence()
                    .filter { it.contains("DisplayDeviceInfo{") }
                    .map { it.trim().replace(Regex("uniqueId \"[^\"]*\""), "uniqueId \"…\"") }
                    .take(12)
                    .forEach { sb.append(it.take(700)).append('\n') }
            } catch (t: Throwable) {
                sb.append("dumpsys display: errore $t\n")
            }
            try {
                val set = svc.exec("settings list global")
                set.lineSequence()
                    .filter { Regex("desktop|freeform|external_display|resizable|dex", RegexOption.IGNORE_CASE).containsMatchIn(it) }
                    .take(25)
                    .forEach { sb.append("  ").append(it.take(200)).append('\n') }
            } catch (t: Throwable) {
                sb.append("impostazioni: errore $t\n")
            }
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ utilità

    private fun note(s: String) { log += s }
    private fun label(s: Step) = when (s) { Step.YAW -> "Gira a destra"; Step.PITCH -> "Guarda in alto"; else -> "Inclina a destra" }
    private fun fmt(v: Float, d: Int = 1) = String.format(Locale.ROOT, "%.${d}f", v)
    private fun vec(v: FloatArray) = "(${fmt(v[0], 2)}, ${fmt(v[1], 2)}, ${fmt(v[2], 2)})"
    private fun pct(v: Float) = "${(v * 100).toInt().coerceIn(-100, 100)}%"
    private fun norm(v: FloatArray): FloatArray {
        val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
        return if (l < 1e-9f) v else floatArrayOf(v[0] / l, v[1] / l, v[2] / l)
    }

    private fun hdrName(t: Int) = when (t) {
        1 -> "Dolby Vision"; 2 -> "HDR10"; 3 -> "HLG"; 4 -> "HDR10+"; else -> "tipo $t"
    }

    private fun flagNames(f: Int): String {
        val names = ArrayList<String>()
        if (f and Display.FLAG_SUPPORTS_PROTECTED_BUFFERS != 0) names += "protetti"
        if (f and Display.FLAG_SECURE != 0) names += "sicuro"
        if (f and Display.FLAG_PRIVATE != 0) names += "privato"
        if (f and Display.FLAG_PRESENTATION != 0) names += "presentazione"
        if (f and Display.FLAG_ROUND != 0) names += "rotondo"
        return names.joinToString(",").ifEmpty { "-" }
    }

    companion object {
        private const val ACTION_USB_PERMISSION = "com.rayneodex.TEST_USB_PERMISSION"
    }
}

/** Riconosce lo schermo degli occhiali tra quelli collegati (esclusi il telefono e il desktop virtuale). */
object GlassesDisplay {
    fun find(dm: DisplayManager): Display? =
        dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull {
            it.displayId != Display.DEFAULT_DISPLAY &&
                it.displayId != DesktopSession.displayId &&
                !it.name.contains(DesktopSession.NAME) &&
                !it.name.contains("scrcpy")
        }
}
