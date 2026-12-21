package com.rayneodex.desktop

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log
import com.rayneodex.Prefs
import com.rayneodex.shizuku.ShizukuBridge
import java.util.concurrent.Executors

/**
 * Fa uscire l'audio dagli occhiali. Samsung, con uno schermo esterno, lo lascia sulla cassa del telefono finché
 * l'impostazione globale `external_display_audio_output` è 0: scriverla (via Shizuku) sposta l'uscita su HDMI.
 */
object GlassesAudio {
    private const val KEY = "external_display_audio_output"

    /** Quando spostare l'audio: separato da Android per poterlo provare. */
    class Policy {
        private var tries = 0
        private var done = false

        /** [route] = tipo di uscita in uso ora. Vero = va chiesto lo spostamento adesso. */
        fun shouldMove(wanted: Boolean, connected: Boolean, route: Int): Boolean {
            if (!wanted || !connected) {
                reset()
                return false
            }
            // arrivato: da qui in poi, se si torna al telefono dal pannello di Samsung, è una scelta da rispettare
            if (route == AudioDeviceInfo.TYPE_HDMI) done = true
            // cuffie e auricolari hanno la precedenza: si sposta solo dalla cassa del telefono
            if (done || route != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || tries >= 3) return false
            tries++
            return true
        }

        fun reset() {
            tries = 0
            done = false
        }
    }

    private val policy = Policy()
    private val worker = Executors.newSingleThreadExecutor()
    private var lastTry = 0L

    /** Da dove esce adesso l'audio dei video, per la schermata; vuoto se non si sa. */
    @Volatile var output = ""
        private set

    /** Da chiamare circa ogni secondo, dal thread dell'interfaccia. */
    fun poll(context: Context, glasses: Boolean) {
        val audio = context.getSystemService(AudioManager::class.java)
        val route = route(audio)
        output = when (route) {
            0 -> ""
            AudioDeviceInfo.TYPE_HDMI -> "dagli occhiali"
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "dal telefono"
            else -> "dalle cuffie o da un altro dispositivo"
        }
        val service = ShizukuBridge.service ?: return
        val now = System.nanoTime()
        if (now - lastTry < 3_000_000_000L) return // il cambio di uscita non è immediato
        // l'uscita HDMI compare poco dopo lo schermo
        val hdmi = glasses && audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type == AudioDeviceInfo.TYPE_HDMI }
        if (!policy.shouldMove(Prefs.glassesAudio, hdmi, route)) return
        lastTry = now
        worker.execute {
            // se vale già 1 ma l'audio è rimasto sul telefono, serve un cambiamento perché Samsung la rilegga
            val r = try {
                service.exec("[ \"\$(settings get global $KEY)\" = 1 ] && settings put global $KEY 0 && sleep 0.5; settings put global $KEY 1")
            } catch (t: Throwable) {
                "$t"
            }
            Log.i("RayNeoDesk", "audio verso gli occhiali $r")
        }
    }

    /** Cambio dal pulsante dell'app. */
    fun set(context: Context, on: Boolean, glasses: Boolean) {
        Prefs.glassesAudio = on
        policy.reset()
        lastTry = 0L
        if (on) poll(context, glasses)
        else ShizukuBridge.service?.let { s ->
            worker.execute {
                try { s.exec("settings put global $KEY 0") } catch (_: Throwable) {}
                Log.i("RayNeoDesk", "audio verso il telefono")
            }
        }
    }

    private fun route(audio: AudioManager): Int {
        if (Build.VERSION.SDK_INT < 33) return 0
        return try {
            audio.getAudioDevicesForAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build(),
            ).firstOrNull()?.type ?: 0
        } catch (_: Throwable) {
            0
        }
    }
}
