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
    private var field: File? = null
    private var fields = 0
    private val rows = StringBuilder()
    /** Prossimità e luce lette dagli occhiali, com'arrivano: per capire quando sono indossati. */
    @Volatile var near = 0f
    @Volatile var light = 0f

    fun start(c: Context) {
        val dir = c.getExternalFilesDir(null) ?: return
        worker.execute {
            try {
                val f = File(dir, "posa.csv")
                if (f.length() > 2000) f.renameTo(File(dir, "posa-prima.csv").also { it.delete() })
                f.writeText("s,imbardata,beccheggio,rollio,bias_x,bias_y,bias_z,appreso,hz,buchi,ricentri,salti,derive,bussola,scarto,alzata\n")
                file = f
                lines = 0
                val b = File(dir, "bussola.csv")
                if (b.length() > 20_000) b.renameTo(File(dir, "bussola-prima.csv").also { it.delete() })
                b.writeText("ms,gx,gy,gz,mx,my,mz,ax,ay,az,prossimita,luce\n")
                field = b
                fields = 0
            } catch (_: Throwable) {
            }
        }
    }

    fun add(line: String) = worker.execute {
        val f = file ?: return@execute
        if (lines++ < MAX_LINES) try { f.appendText(line + "\n") } catch (_: Throwable) {}
    }

    /** Giroscopio corretto, campo magnetico e accelerometro 8 volte al secondo: serve a provare sul PC come si toglie la deriva ([North]). */
    fun compass(t: Long, w: FloatArray, m: FloatArray, a: FloatArray) {
        if (field == null) return
        val s = "%d,%.3f,%.3f,%.3f,%.2f,%.2f,%.2f,%.3f,%.3f,%.3f,%.0f,%.1f\n".format(java.util.Locale.ROOT, t / 1_000_000, w[0], w[1], w[2], m[0], m[1], m[2], a[0], a[1], a[2], near, light)
        worker.execute {
            if (fields++ > 8 * 3600) return@execute
            rows.append(s)
            if (fields % 40 == 0) try { field?.appendText(rows.toString()); rows.setLength(0) } catch (_: Throwable) {}
        }
    }
}
