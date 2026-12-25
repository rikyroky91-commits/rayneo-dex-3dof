package com.rayneodex

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.SystemClock
import com.rayneodex.shizuku.ShizukuBridge
import com.rayneodex.usb.GlassesImu
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Temperature in °C. Superficie e processore arrivano dal servizio termico via Shizuku, la batteria anche senza;
 * quella degli occhiali è nel pacchetto dei sensori (è la temperatura del chip, non della montatura).
 */
object Temps {
    @Volatile var skin: Float? = null
        private set
    @Volatile var cpu: Float? = null
        private set
    @Volatile var battery: Float? = null
        private set
    val glasses: Float? get() = GlassesImu.temperature.takeIf { GlassesImu.isStreaming() && it in 1f..120f }

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "temperature") }
    private var lastPoll = -PERIOD_MS

    /** Da chiamare quando serve (thread principale): legge al massimo ogni 5 s, fuori dal thread principale. */
    fun poll(context: Context) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastPoll < PERIOD_MS) return
        lastPoll = now
        val app = context.applicationContext
        worker.execute {
            battery = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)?.takeIf { it > 0 }?.let { it / 10f }
            val t = try {
                parse(ShizukuBridge.service?.exec("dumpsys thermalservice").orEmpty())
            } catch (_: Throwable) {
                emptyMap()
            }
            skin = t["SKIN"]
            cpu = t["AP"]
        }
    }

    /** Valori attuali di `dumpsys thermalservice`: nome → °C (quelli a 0 non sono collegati). */
    fun parse(dump: String): Map<String, Float> {
        val out = HashMap<String, Float>()
        for (m in LINE.findAll(dump.substringAfter("Current temperatures from HAL", ""))) {
            val v = m.groupValues[1].toFloatOrNull() ?: continue
            if (v > 0f) out[m.groupValues[2]] = v
        }
        return out
    }

    fun text(): String = listOfNotNull(
        skin?.let { tr("telefono", "phone") + " ${it.roundToInt()}°" },
        cpu?.let { tr("processore", "processor") + " ${it.roundToInt()}°" },
        battery?.let { tr("batteria", "battery") + " ${it.roundToInt()}°" },
        glasses?.let { tr("occhiali", "glasses") + " ${it.roundToInt()}°" },
    ).joinToString(" · ")

    /** Una sola temperatura, per i menu: quella che si sente in mano, o quella della batteria. */
    fun brief(): String = (skin ?: battery)?.let { "${it.roundToInt()}°" }.orEmpty()

    /** 0 normale, 1 caldo (Android inizia a rallentare: superficie da 40°), 2 troppo caldo (da 45°). */
    fun level(): Int {
        val s = skin ?: battery ?: return 0
        return if (s >= 45f) 2 else if (s >= 40f) 1 else 0
    }

    private const val PERIOD_MS = 5000L
    private val LINE = Regex("""Temperature\{mValue=([-0-9.]+), mType=\d+, mName=([^,]+),""")
}
