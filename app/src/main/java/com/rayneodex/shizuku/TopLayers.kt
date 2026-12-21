package com.rayneodex.shizuku

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.view.Surface
import android.view.SurfaceControl

/** Strato grafico di SurfaceFlinger a cui appartiene un display. */
@SuppressLint("PrivateApi", "BlockedPrivateApi")
internal fun layerStackOf(displayId: Int): Int {
    val global = Class.forName("android.hardware.display.DisplayManagerGlobal")
    val info = global.getMethod("getDisplayInfo", Int::class.java)
        .invoke(global.getMethod("getInstance").invoke(null), displayId)
        ?: throw IllegalStateException("display $displayId assente")
    return info.javaClass.getField("layerStack").getInt(info)
}

/** Mette [sc] sopra a tutto il display: nessuna finestra, nemmeno di sistema, gli sta davanti. */
@SuppressLint("BlockedPrivateApi", "SoonBlockedPrivateApi")
internal fun SurfaceControl.Transaction.onTop(sc: SurfaceControl, displayId: Int, z: Int): SurfaceControl.Transaction {
    SurfaceControl.Transaction::class.java
        .getMethod("setLayerStack", SurfaceControl::class.java, Int::class.java)
        .invoke(this, sc, layerStackOf(displayId))
    return setLayer(sc, z)
}

/**
 * Copia dal vivo della superficie 3DoF sopra a tutto il display degli occhiali. Con i tasti volume Samsung apre lì il
 * suo pannello e la barra di DeX, che stanno sopra alle finestre delle app e si vedevano fissi davanti al 3DoF.
 * L'originale resta sotto: se la copia non riesce si vede comunque il desktop.
 */
@SuppressLint("BlockedPrivateApi", "SoonBlockedPrivateApi")
internal class CoverLayer(displayId: Int, content: SurfaceControl) {
    private val root: SurfaceControl
    private val mirror: SurfaceControl

    init {
        val b = SurfaceControl.Builder().setName("RayNeoCover")
        b.javaClass.getMethod("setContainerLayer").invoke(b)
        root = b.build()
        mirror = SurfaceControl::class.java.getMethod("mirrorSurface", SurfaceControl::class.java)
            .invoke(null, content) as SurfaceControl
        SurfaceControl.Transaction().use { t ->
            t.reparent(mirror, root).setVisibility(mirror, true)
            t.onTop(root, displayId, Int.MAX_VALUE - 1).setVisibility(root, true).apply()
        }
    }

    fun release() {
        SurfaceControl.Transaction().use { it.reparent(mirror, null).reparent(root, null).apply() }
        mirror.release()
        root.release()
    }
}

/** Un pulsante disegnato sopra a tutto; il clic lo riconosce l'app prima di mandarlo al desktop. */
internal class ButtonLayer(displayId: Int, x: Int, y: Int, private val w: Int, private val h: Int, private val label: String) {
    private val sc = SurfaceControl.Builder().setName("RayNeoButton").setBufferSize(w, h)
        .setFormat(PixelFormat.TRANSLUCENT).build()
    private val surface: Surface

    init {
        SurfaceControl.Transaction().use { t ->
            t.onTop(sc, displayId, Int.MAX_VALUE - 1).setPosition(sc, x.toFloat(), y.toFloat()).setVisibility(sc, true).apply()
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
        val r = h / 2f
        c.drawRoundRect(1f, 1f, w - 1f, h - 1f, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2F6BFF.toInt() })
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = (h * 0.42f).coerceAtMost(26f)
            typeface = Typeface.DEFAULT_BOLD
        }
        c.drawText(label, w / 2f, h / 2f - (p.ascent() + p.descent()) / 2f, p)
    }

    fun release() {
        SurfaceControl.Transaction().use { it.setVisibility(sc, false).reparent(sc, null).apply() }
        surface.release()
        sc.release()
    }
}
