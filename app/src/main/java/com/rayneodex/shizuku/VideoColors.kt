package com.rayneodex.shizuku

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Rect
import android.view.SurfaceControl
import java.lang.reflect.Method

/** Colori di uno strato rimpicciolito, per la luce ambientale. Il nome della classe di sistema cambia con le versioni. */
@SuppressLint("PrivateApi", "BlockedPrivateApi")
internal object VideoColors {
    private val capture: Method by lazy {
        val names = listOf("android.window.ScreenCapture", "android.window.ScreenCaptureInternal", "android.view.SurfaceControl")
        names.firstNotNullOfOrNull { n ->
            try {
                Class.forName(n).methods.firstOrNull {
                    it.name == "captureLayers" && it.parameterTypes.contentEquals(
                        arrayOf(SurfaceControl::class.java, Rect::class.java, Float::class.javaPrimitiveType),
                    )
                }
            } catch (_: Throwable) {
                null
            }
        } ?: throw NoSuchMethodException("captureLayers")
    }

    /** [cols] x [rows] colori ARGB, per righe dall'alto. */
    fun read(layer: SurfaceControl, width: Int, height: Int, cols: Int, rows: Int): IntArray {
        val shot = capture.invoke(null, layer, Rect(0, 0, width, height), cols * 4f / width)
            ?: throw IllegalStateException("cattura vuota")
        val hard = shot.javaClass.getMethod("asBitmap").invoke(shot) as? Bitmap ?: throw IllegalStateException("immagine assente")
        try {
            val soft = hard.copy(Bitmap.Config.ARGB_8888, false) ?: throw IllegalStateException("copia non riuscita")
            val small = Bitmap.createScaledBitmap(soft, cols, rows, true)
            val out = IntArray(cols * rows)
            small.getPixels(out, 0, cols, 0, 0, cols, rows)
            if (small !== soft) small.recycle()
            soft.recycle()
            return out
        } finally {
            hard.recycle()
            try { (shot.javaClass.getMethod("getHardwareBuffer").invoke(shot) as? AutoCloseable)?.close() } catch (_: Throwable) {}
        }
    }
}
