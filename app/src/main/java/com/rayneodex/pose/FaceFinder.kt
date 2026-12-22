package com.rayneodex.pose

import android.content.Context
import android.graphics.Bitmap
import android.media.Image
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facedetector.FaceDetector
import com.rayneodex.hands.Yuv
import kotlin.math.cos
import kotlin.math.sin

/**
 * Cerca il viso quando la camera non lo riconosce da sola: col telefono basso lo vede da sotto, e il 6DoF si perdeva a tratti anche a
 * testa ferma (2026-12-22). MediaPipe, modello Google Apache-2.0, sul telefono: l'immagine vive il tempo di leggerla.
 * Tutto sul thread della camera. [focalPx] = focale in pixel dell'immagine; [orientation] = come è montato il sensore.
 */
internal class FaceFinder(context: Context, private val orientation: Int, private val focalPx: Float) {
    private val net = FaceDetector.createFromOptions(
        context,
        FaceDetector.FaceDetectorOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_detector.tflite").build())
            .setRunningMode(RunningMode.IMAGE)
            .setMinDetectionConfidence(0.5f)
            .build(),
    )
    private val planes = Array(3) { ByteArray(0) }
    private var pixels = IntArray(0)
    private var bitmap: Bitmap? = null

    /**
     * Il viso più grande: direzione (destra e giù, in frazioni della distanza, nell'immagine dritta per il telefono in verticale) e
     * larghezza, sempre in frazioni della distanza. [extra] = quarti di giro oltre a quelli del sensore.
     */
    fun look(image: Image, extra: Int, out: FloatArray): Boolean {
        val w = image.width
        val h = image.height
        val turn = (orientation + extra) % 360
        val p = image.planes
        for (i in 0..2) {
            val b = p[i].buffer
            if (planes[i].size < b.capacity() + 1) planes[i] = ByteArray(b.capacity() + 1)
            b.rewind()
            b.get(planes[i], 0, b.remaining())
        }
        if (pixels.size != w * h) pixels = IntArray(w * h)
        Yuv.upright(planes[0], planes[1], planes[2], w, h, p[0].rowStride, p[1].rowStride, p[1].pixelStride, turn, pixels)
        val ow = if (turn % 180 != 0) h else w
        val oh = if (turn % 180 != 0) w else h
        val bm = bitmap?.takeIf { it.width == ow && it.height == oh } ?: Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888).also { bitmap = it }
        bm.setPixels(pixels, 0, ow, 0, 0, ow, oh)
        val box = net.detect(BitmapImageBuilder(bm).build()).detections().maxByOrNull { it.boundingBox().width() }?.boundingBox() ?: return false
        if (box.width() < 8) return false
        back((box.centerX() - ow / 2f) / focalPx, (box.centerY() - oh / 2f) / focalPx, extra, out)
        out[2] = minOf(box.width(), box.height()) / focalPx
        return true
    }

    fun close() = net.close()

    companion object {
        /** Da immagine girata di [extra] gradi a quella per il telefono in verticale, come in [com.rayneodex.hands.PhoneTurn.toDevice]. */
        fun back(x: Float, y: Float, extra: Int, out: FloatArray) {
            val a = Math.toRadians(extra.toDouble())
            out[0] = (x * cos(a) + y * sin(a)).toFloat()
            out[1] = (-x * sin(a) + y * cos(a)).toFloat()
        }
    }
}
