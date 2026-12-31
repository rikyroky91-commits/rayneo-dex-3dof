package com.rayneodex.render

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import com.rayneodex.desktop.Gamepad
import java.util.Locale

/**
 * Telemetria leggera dei fotogrammi effettivamente prodotti da un gioco sul display virtuale.
 * Ogni 5 secondi produce una riga `gioco:` nel registro con: FPS reali arrivati allo schermo virtuale,
 * numero di buchi > 50 ms, buco peggiore, tasti del joypad finiti per sbaglio alla nostra app e link Wi-Fi.
 */
class GameStats(private val windowNs: Long = 5_000_000_000L, private val gapThresholdNs: Long = 50_000_000L) {
    data class Snapshot(
        val fps: Double,
        val frames: Int,
        val gaps: Int,
        val maxGapMs: Int,
        val strayKeys: Int,
    )

    private var windowStartNs = 0L
    private var lastFrameNs = 0L
    private var frames = 0
    private var gaps = 0
    private var maxGapNs = 0L
    private var lastStray = 0

    fun reset() {
        windowStartNs = 0L
        lastFrameNs = 0L
        frames = 0
        gaps = 0
        maxGapNs = 0L
        lastStray = Gamepad.strayCount
    }

    /** Chiamato quando il display virtuale del gioco consegna una nuova immagine (`updateTexImage`). */
    fun onFrame(nowNs: Long) {
        if (windowStartNs == 0L) {
            windowStartNs = nowNs
            lastFrameNs = nowNs
            frames = 1
            return
        }
        val dt = nowNs - lastFrameNs
        lastFrameNs = nowNs
        frames++
        if (dt > maxGapNs) maxGapNs = dt
        if (dt > gapThresholdNs) gaps++
    }

    /** Se è passata una finestra da [windowNs], chiude e ritorna le misure; altrimenti null. */
    fun poll(nowNs: Long, totalStrayKeys: Int = Gamepad.strayCount): Snapshot? {
        if (windowStartNs == 0L) return null
        val elapsed = nowNs - windowStartNs
        if (elapsed < windowNs) return null
        val fps = if (elapsed > 0L) frames * 1e9 / elapsed else 0.0
        val strayDelta = (totalStrayKeys - lastStray).coerceAtLeast(0)
        val snap = Snapshot(
            fps = fps,
            frames = frames,
            gaps = gaps,
            maxGapMs = (maxGapNs / 1_000_000L).toInt(),
            strayKeys = strayDelta,
        )
        windowStartNs = nowNs
        frames = 0
        gaps = 0
        maxGapNs = 0L
        lastStray = totalStrayKeys
        return snap
    }

    fun pollAndLog(context: Context, nowNs: Long) {
        val s = poll(nowNs) ?: return
        val wifi = readWifi(context)
        Log.i(
            "RayNeoDesk",
            String.format(
                Locale.ROOT,
                "gioco: %.1f fps (%d img), buchi>50ms %d (max %d ms), tasti persi %d%s",
                s.fps, s.frames, s.gaps, s.maxGapMs, s.strayKeys, wifi,
            ),
        )
    }

    @Suppress("DEPRECATION")
    private fun readWifi(context: Context): String = try {
        val wm = context.applicationContext.getSystemService(WifiManager::class.java)
        val info = wm?.connectionInfo
        if (info != null && info.linkSpeed > 0) ", wifi ${info.linkSpeed} Mbit/s (${info.rssi} dBm)" else ""
    } catch (_: Throwable) {
        ""
    }
}
