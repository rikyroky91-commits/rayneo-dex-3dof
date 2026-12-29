package com.rayneodex.hands

import android.util.Log
import java.io.File

/**
 * I 21 punti (in metri, poi nell'immagine in pixel) di ogni mano per qualche secondo, in Android/data/com.rayneodex/files/mani.csv: si rifà [HandPose] sul PC e si
 * vedono le soglie giuste. Parte solo da adb (`am broadcast -a com.rayneodex.RECORD --ei mani 40`). Nessuna immagine.
 */
class HandRecord(private val file: File, private val untilNs: Long, private val label: ((Long) -> String)? = null) {
    private val out = StringBuilder("t,mano,gap,pizzico,segno,x0,y0,z0...,px0,py0...,bordo${if (label != null) ",fase,msDalSuono" else ""}\n")
    private var done = false

    @Synchronized
    internal fun add(h: HandTracker.Hand, p: HandPose, t: Long) {
        if (done) return
        out.append(t / 1_000_000).append(',').append(h.label).append(',').append(p.gap).append(',').append(if (p.pinched) 1 else 0).append(',').append(p.sign)
        for (v in h.world) out.append(',').append((v * 10000).toInt() / 10000f)
        for (v in h.px) out.append(',').append((v * 10).toInt() / 10f)
        out.append(',').append(if (h.edge) 1 else 0)
        label?.let { out.append(',').append(it(t)) }
        out.append('\n')
        if (System.nanoTime() > untilNs) finish()
    }

    /** Anche se la mano non c'è più quando scade il tempo. */
    @Synchronized
    fun finish() {
        if (done) return
        done = true
        HandInput.record = null
        val text = out.toString()
        Thread {
            try {
                file.writeText(text)
                Log.i("RayNeoDesk", "mani registrate: ${text.count { it == '\n' } - 1} righe")
            } catch (t: Throwable) {
                Log.w("RayNeoDesk", "mani registrate", t)
            }
        }.start()
    }
}
