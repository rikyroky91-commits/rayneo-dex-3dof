package com.rayneodex.shizuku

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.SurfaceControl

/**
 * Freccia del mouse disegnata dal servizio shell direttamente in SurfaceFlinger, sopra a tutto il display.
 * Una finestra dell'app (TYPE_APPLICATION_OVERLAY) finirebbe sotto la barra e il menu delle app di DeX e sparirebbe
 * nelle Impostazioni. Dopo 2,5 s ferma si nasconde, così sopra un video HDR non resta nessuno strato.
 */
@SuppressLint("NewApi", "BlockedPrivateApi", "PrivateApi", "SoonBlockedPrivateApi")
internal class PointerLayer(val displayId: Int) {
    private val thread = HandlerThread("pointer").apply { start() }
    private val handler = Handler(thread.looper)
    private val sc: SurfaceControl
    private val surface: Surface
    private var shown = false
    private var released = false
    private val hide = Runnable { hideNow() }

    init {
        val global = Class.forName("android.hardware.display.DisplayManagerGlobal")
        val info = global.getMethod("getDisplayInfo", Int::class.java)
            .invoke(global.getMethod("getInstance").invoke(null), displayId)
            ?: throw IllegalStateException("display $displayId assente")
        val stack = info.javaClass.getField("layerStack").getInt(info)

        sc = SurfaceControl.Builder()
            .setName("RayNeoPointer")
            .setBufferSize(SIZE, SIZE)
            .setFormat(PixelFormat.TRANSLUCENT)
            .build()
        SurfaceControl.Transaction().use { t ->
            SurfaceControl.Transaction::class.java
                .getMethod("setLayerStack", SurfaceControl::class.java, Int::class.java)
                .invoke(t, sc, stack)
            t.setLayer(sc, Int.MAX_VALUE).setVisibility(sc, false).apply()
        }
        surface = Surface(sc)
        val c = surface.lockCanvas(null)
        try {
            draw(c)
        } finally {
            surface.unlockCanvasAndPost(c)
        }
    }

    private fun draw(c: Canvas) {
        c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        val arrow = Path().apply {
            moveTo(0f, 0f); lineTo(0f, 34f); lineTo(9f, 26f); lineTo(15f, 40f)
            lineTo(21f, 37f); lineTo(15f, 24f); lineTo(27f, 24f); close()
        }
        c.translate(MARGIN, MARGIN)
        c.drawPath(arrow, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        c.drawPath(arrow, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 2.5f
        })
    }

    @Synchronized
    fun moveTo(x: Float, y: Float) {
        if (released) return
        SurfaceControl.Transaction().use { t ->
            t.setPosition(sc, x - MARGIN, y - MARGIN)
            if (!shown) t.setVisibility(sc, true)
            t.apply()
        }
        shown = true
        handler.removeCallbacks(hide)
        handler.postDelayed(hide, 2500)
    }

    @Synchronized
    private fun hideNow() {
        if (released || !shown) return
        SurfaceControl.Transaction().use { it.setVisibility(sc, false).apply() }
        shown = false
    }

    @Synchronized
    fun release() {
        if (released) return
        released = true
        handler.removeCallbacks(hide)
        thread.quitSafely()
        SurfaceControl.Transaction().use { it.setVisibility(sc, false).reparent(sc, null).apply() }
        surface.release()
        sc.release()
    }

    private companion object {
        const val SIZE = 48
        const val MARGIN = 3f
    }
}
