package com.rayneodex.pose

import android.content.Context
import java.io.File
import java.util.concurrent.Executors

/**
 * Diario della posa, una riga al secondo, in Android/data/com.rayneodex/files/posa.csv (e posa-prima.csv per la volta
 * precedente): serve a misurare la deriva con gli occhiali indossati, che dal PC non si vede. Resta sul telefono.
 */
object PoseLog {
    private const val MAX_LINES = 4 * 3600
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "pose-log") }
    private var file: File? = null
    private var lines = 0

    fun start(c: Context) {
        val dir = c.getExternalFilesDir(null) ?: return
        worker.execute {
            try {
                val f = File(dir, "posa.csv")
                if (f.length() > 2000) f.renameTo(File(dir, "posa-prima.csv").also { it.delete() })
                f.writeText("s,imbardata,beccheggio,rollio,bias_x,bias_y,bias_z,appreso,hz,buchi,ricentri,salti,derive\n")
                file = f
                lines = 0
            } catch (_: Throwable) {
            }
        }
    }

    fun add(line: String) = worker.execute {
        val f = file ?: return@execute
        if (lines++ < MAX_LINES) try { f.appendText(line + "\n") } catch (_: Throwable) {}
    }
}
