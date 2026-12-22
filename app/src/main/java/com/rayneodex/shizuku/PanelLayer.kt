package com.rayneodex.shizuku

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.view.Surface
import android.view.SurfaceControl

/**
 * Holo Desk sopra al video del Cinema: lì non c'è il disegno 3D dell'app, quindi il pannello sta fermo davanti agli occhi.
 * Il puntatore è uno strato a parte: muoverlo non costa una nuova immagine.
 */
internal class PanelLayer(val displayId: Int, val width: Int, val height: Int) {
    private val panel = layer("RayNeoPanel", width, height)
    private val dot = layer("RayNeoPanelDot", DOT, DOT)
    private val surface = Surface(panel)
    private var placed = false

    private fun layer(name: String, w: Int, h: Int) =
        SurfaceControl.Builder().setName(name).setBufferSize(w, h).setFormat(PixelFormat.TRANSLUCENT).build()

    private fun Surface.paint(draw: (Canvas) -> Unit) {
        val c = lockCanvas(null)
        try {
            c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            draw(c)
        } finally {
            unlockCanvasAndPost(c)
        }
    }

    fun show(x: Int, y: Int, image: Bitmap) {
        surface.paint { it.drawBitmap(image, 0f, 0f, null) }
        if (placed) return
        placed = true
        Surface(dot).let { s ->
            s.paint {
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                p.color = Color.argb(200, 0, 0, 0); it.drawCircle(DOT / 2f, DOT / 2f, DOT / 2f - 1, p)
                p.color = Color.WHITE; it.drawCircle(DOT / 2f, DOT / 2f, DOT / 2f - 6, p)
            }
            s.release()
        }
        SurfaceControl.Transaction().use { t ->
            t.reparent(dot, panel).setLayer(dot, 1).setVisibility(dot, false)
            t.onTop(panel, displayId, Int.MAX_VALUE).trusted(panel).trusted(dot)
                .setPosition(panel, x.toFloat(), y.toFloat()).setVisibility(panel, true).apply()
        }
    }

    fun dot(x: Float, y: Float) = SurfaceControl.Transaction().use {
        it.setPosition(dot, x - DOT / 2, y - DOT / 2).setVisibility(dot, x >= 0).apply()
    }

    fun release() {
        SurfaceControl.Transaction().use { it.setVisibility(panel, false).reparent(dot, null).reparent(panel, null).apply() }
        surface.release()
        dot.release()
        panel.release()
    }

    private companion object {
        const val DOT = 34
    }
}
