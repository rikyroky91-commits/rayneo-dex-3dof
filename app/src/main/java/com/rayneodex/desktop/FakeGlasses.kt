package com.rayneodex.desktop

import android.graphics.ImageFormat
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import com.rayneodex.shizuku.ShizukuBridge
import java.util.Locale

/**
 * Occhiali finti per provare senza quelli veri: uno schermo virtuale che l'app scambia per loro. Solo da adb:
 * `am broadcast -a com.rayneodex.RECORD --es occhiali 1920x1080@120` (HDR = @60, 3D = 3840x1080@60), `--es occhiali no` per toglierli.
 * Nel registro, ogni 5 secondi, le immagini arrivate davvero e il vuoto più lungo. Non dicono niente su HDR, sensori, cavo e calore dello schermo vero.
 */
internal object FakeGlasses {
    const val NAME = "Occhiali finti"
    class Mode(val width: Int, val height: Int, val hz: Int)

    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null

    fun parse(text: String): Mode? {
        val m = Regex("""(\d{3,4})x(\d{3,4})@(\d{2,3})""").matchEntire(text.trim()) ?: return null
        val (w, h, hz) = m.destructured.toList().map { it.toInt() }
        return Mode(w, h, hz).takeIf { w in 640..3840 && h in 480..2160 && hz in 24..240 }
    }

    @Synchronized
    fun set(text: String) {
        remove()
        val m = parse(text) ?: return
        val t = HandlerThread("occhiali-finti").apply { start() }
        val r = ImageReader.newInstance(m.width, m.height, ImageFormat.PRIVATE, 3, HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE)
        val beat = Beat()
        r.setOnImageAvailableListener({ from ->
            try { from.acquireLatestImage()?.close() } catch (_: IllegalStateException) {}
            beat.frame(System.nanoTime())?.let { Log.i("RayNeoDesk", "occhiali finti: $it") }
        }, Handler(t.looper))
        thread = t
        reader = r
        val id = try { ShizukuBridge.service?.fakeGlasses(r.surface, m.width, m.height, m.hz) } catch (e: Throwable) { Log.w("RayNeoDesk", "occhiali finti", e); null }
        Log.i("RayNeoDesk", "occhiali finti ${m.width}x${m.height} a ${m.hz} Hz: display $id")
        if (id == null || id < 0) remove()
    }

    @Synchronized
    fun remove() {
        if (reader == null) return
        try { ShizukuBridge.service?.fakeGlasses(null, 0, 0, 0) } catch (_: Throwable) {}
        reader?.close()
        thread?.quitSafely()
        reader = null
        thread = null
    }

    /** Ritmo di quello che arriva; una riga ogni 5 secondi. */
    class Beat {
        private var since = 0L
        private var last = 0L
        private var count = 0
        private var gap = 0L
        private val gaps = ArrayList<Long>()

        fun frame(now: Long): String? {
            if (last != 0L) { gaps += now - last; gap = maxOf(gap, now - last) }
            last = now
            if (since == 0L) { since = now; return null }
            count++
            val t = now - since
            if (t < 5_000_000_000L) return null
            val usual = gaps.sorted()[gaps.size / 2]
            val long = gaps.count { it > usual * 3 / 2 }
            val line = "%.1f al secondo, %d salti su %d, vuoto più lungo %.0f ms".format(Locale.ROOT, count * 1e9 / t, long, gaps.size, gap / 1e6)
            since = now; count = 0; gap = 0; gaps.clear()
            return line
        }
    }
}
