package com.rayneodex.render

import android.util.Log
import android.view.SurfaceControl
import com.rayneodex.shizuku.ShizukuBridge
import java.util.concurrent.Executors

/** Tiene la copia del 3DoF sopra a barra e pannelli di Samsung sul display degli occhiali, finché il 3DoF è aperto. */
object GlassesCover {
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "glasses-cover") }
    private var displayId = -1
    private var content: SurfaceControl? = null

    fun show(display: Int, sc: SurfaceControl) = worker.execute {
        displayId = display
        content = sc
        apply()
    }

    /** Toglie la copia, ma solo se è ancora quella di [sc] (la finestra nuova può aprirsi prima che chiuda la vecchia). */
    fun hide(sc: SurfaceControl) = worker.execute {
        if (content !== sc) return@execute
        content = null
        displayId = -1
        apply()
    }

    fun onServiceReady() = worker.execute { if (content != null) apply() }

    private fun apply() {
        val sc = content
        if (sc != null && !sc.isValid) return
        val svc = ShizukuBridge.service ?: return
        val r = try { svc.coverDisplay(displayId, sc) } catch (t: Throwable) { "errore: $t" }
        Log.i("RayNeoDesk", "3DoF sopra a tutto (${sc != null}): $r")
    }
}
