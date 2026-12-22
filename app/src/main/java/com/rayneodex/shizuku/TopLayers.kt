package com.rayneodex.shizuku

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.PorterDuff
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

/** Senza, Android scarta i clic nel punto coperto da [sc] («untrusted touch»): la freccia bloccava i propri clic. */
@SuppressLint("BlockedPrivateApi", "SoonBlockedPrivateApi")
internal fun SurfaceControl.Transaction.trusted(sc: SurfaceControl): SurfaceControl.Transaction {
    SurfaceControl.Transaction::class.java
        .getMethod("setTrustedOverlay", SurfaceControl::class.java, Boolean::class.java).invoke(this, sc, true)
    return this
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

/** Immagine sopra a tutto che si sposta e si allarga (barre e contorni delle finestre). Compare al primo [place]. */
internal class SpriteLayer(displayId: Int, image: Bitmap) {
    private val w = image.width
    private val h = image.height
    private val sc = SurfaceControl.Builder().setName("RayNeoBar").setBufferSize(w, h).setFormat(PixelFormat.TRANSLUCENT).build()
    private val surface = Surface(sc)

    init {
        try {
            val c = surface.lockCanvas(null)
            try {
                c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                c.drawBitmap(image, 0f, 0f, null)
            } finally {
                surface.unlockCanvasAndPost(c)
            }
            SurfaceControl.Transaction().use { it.onTop(sc, displayId, Int.MAX_VALUE - 2).trusted(sc).apply() }
        } catch (t: Throwable) {
            release()
            throw t
        }
    }

    @SuppressLint("NewApi")
    fun place(x: Int, y: Int, width: Int, height: Int) = SurfaceControl.Transaction().use {
        it.setPosition(sc, x.toFloat(), y.toFloat())
        if (width != w || height != h) it.setScale(sc, width / w.toFloat(), height / h.toFloat())
        it.setVisibility(sc, true).apply()
    }

    fun release() {
        SurfaceControl.Transaction().use { it.setVisibility(sc, false).reparent(sc, null).apply() }
        surface.release()
        sc.release()
    }
}

/** Un pulsante disegnato sopra a tutto; il clic lo riconosce l'app prima di mandarlo al desktop. */
internal class ButtonLayer(displayId: Int, x: Int, y: Int, image: Bitmap) {
    private val sc = SurfaceControl.Builder().setName("RayNeoButton").setBufferSize(image.width, image.height)
        .setFormat(PixelFormat.TRANSLUCENT).build()
    private val surface = Surface(sc)

    init {
        try {
            val c = surface.lockCanvas(null)
            try {
                c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                c.drawBitmap(image, 0f, 0f, null)
            } finally {
                surface.unlockCanvasAndPost(c)
            }
            SurfaceControl.Transaction().use { t ->
                t.onTop(sc, displayId, Int.MAX_VALUE - 1)
                    .setPosition(sc, x.toFloat(), y.toFloat()).setVisibility(sc, true).apply()
            }
        } catch (t: Throwable) {
            release()
            throw t
        }
    }

    fun release() {
        SurfaceControl.Transaction().use { it.setVisibility(sc, false).reparent(sc, null).apply() }
        surface.release()
        sc.release()
    }
}
