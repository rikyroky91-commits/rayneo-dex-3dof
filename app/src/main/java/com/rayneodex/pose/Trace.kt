package com.rayneodex.pose

import android.content.Context
import java.io.File
import java.util.concurrent.Executors

/**
 * Diario di mani e viso, solo numeri (posizioni, dita, puntatore), in Android/data/com.rayneodex/files/mani-diario.csv: si
 * capisce cosa è andato storto in una prova senza doverla rifare. Mai immagini né testi; resta sul telefono e ogni avvio delle
 * mani butta quello di due volte prima.
 */
object Trace {
    private const val MAX = 80_000
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "diario") }
    private var file: File? = null
    private var lines = 0
    private val pending = StringBuilder()

    fun start(c: Context) {
        val dir = c.getExternalFilesDir(null) ?: return
        worker.execute {
            try {
                val f = File(dir, "mani-diario.csv")
                if (f.length() > 2000) f.renameTo(File(dir, "mani-diario-prima.csv").also { it.delete() })
                f.writeText("")
                file = f
                lines = 0
                pending.setLength(0)
            } catch (_: Throwable) {
            }
        }
    }

    fun add(line: String) = worker.execute {
        val f = file ?: return@execute
        if (lines++ >= MAX) return@execute
        pending.append(line).append('\n')
        if (pending.length > 6000) flushNow(f)
    }

    fun flush() = worker.execute { file?.let { flushNow(it) } }

    private fun flushNow(f: File) {
        try { f.appendText(pending.toString()) } catch (_: Throwable) {}
        pending.setLength(0)
    }
}
