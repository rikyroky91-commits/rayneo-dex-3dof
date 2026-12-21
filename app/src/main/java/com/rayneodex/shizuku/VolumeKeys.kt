package com.rayneodex.shizuku

import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import com.rayneodex.IKeyListener
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Tasti volume letti da /dev/input: dopo un clic il fuoco è sul desktop virtuale e Android li manda lì, non all'app.
 * Si legge soltanto, senza bloccare il dispositivo: Volume − sta insieme al tasto di accensione.
 */
internal class VolumeKeys(private val listener: IKeyListener, devices: List<String>) {
    @Volatile private var stopped = false

    init {
        for (d in devices) Thread({ read(d) }, "volume-keys").apply { isDaemon = true }.start()
    }

    fun stop() {
        stopped = true
    }

    private fun read(path: String) {
        try {
            FileInputStream(File(path)).use { input ->
                val poll = StructPollfd().apply { fd = input.fd; events = OsConstants.POLLIN.toShort() }
                val buf = ByteArray(EVENT_SIZE)
                val b = ByteBuffer.wrap(buf).order(ByteOrder.nativeOrder())
                while (!stopped) {
                    if (Os.poll(arrayOf(poll), 500) <= 0) continue
                    if (input.read(buf) != EVENT_SIZE || stopped) return
                    val type = b.getShort(16).toInt()
                    val code = b.getShort(18).toInt()
                    val value = b.getInt(20)
                    if (type == EV_KEY && value != REPEAT && (code == VOLUME_DOWN || code == VOLUME_UP)) {
                        listener.onVolumeKey(code == VOLUME_UP, value == 1)
                    }
                }
            }
        } catch (_: Throwable) {
            // dispositivo tolto o app chiusa: resta la strada normale dei tasti
        }
    }

    companion object {
        private const val EVENT_SIZE = 24 // struct input_event a 64 bit
        private const val EV_KEY = 1
        private const val VOLUME_DOWN = 114
        private const val VOLUME_UP = 115
        private const val REPEAT = 2

        /** Dispositivi con i tasti volume, dall'uscita di `getevent -lp`. */
        fun devices(getevent: String): List<String> {
            val out = LinkedHashSet<String>()
            var path = ""
            for (line in getevent.lineSequence()) {
                if (line.startsWith("add device")) path = line.substringAfter(": ").trim()
                else if (path.isNotEmpty() && ("KEY_VOLUMEDOWN" in line || "KEY_VOLUMEUP" in line)) out += path
            }
            return out.toList()
        }
    }
}
