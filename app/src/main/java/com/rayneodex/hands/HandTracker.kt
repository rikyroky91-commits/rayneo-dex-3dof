package com.rayneodex.hands

import android.content.Context
import android.graphics.Bitmap
import android.media.Image
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult

/**
 * Riconosce le mani nelle immagini della camera (MediaPipe, modello Google Apache-2.0), tutto sul telefono:
 * l'immagine vive il tempo di leggerla e non viene salvata né mandata da nessuna parte. Tutto sul thread della camera.
 */
internal class HandTracker(context: Context, private val orientation: Int, private val front: Boolean, private val focalPx: Float) {
    /** Una mano: punti in metri (x, y, z) e in pixel dal centro dell'immagine raddrizzata (x a destra, y in giù). */
    class Hand(val label: String, val world: FloatArray, val px: FloatArray)

    private var bitmap: Bitmap? = null
    private var pixels = IntArray(0)
    private var planes = Array(3) { ByteArray(0) }
    @Volatile private var pending = 0L
    private var lastMs = 0L
    /** Giro dell'immagine in lavorazione: ce n'è una sola alla volta. */
    @Volatile private var sentTurn = 0

    private val net = HandLandmarker.createFromOptions(
        context,
        HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build())
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumHands(2)
            .setMinHandDetectionConfidence(0.55f)
            .setMinTrackingConfidence(0.5f)
            .setResultListener { r, image -> found(r, image.width, image.height) }
            .setErrorListener { e -> Log.w("RayNeoDesk", "mani", e); pending = 0L }
            .build(),
    )

    /** [t] = istante dello scatto su System.nanoTime. Se sta ancora lavorando sull'immagine di prima, questa si salta. */
    fun frame(image: Image, t: Long, extra: Int) {
        if (pending != 0L && System.nanoTime() - pending < 500_000_000L) return
        val turn = (orientation + extra) % 360
        val w = image.width
        val h = image.height
        val p = image.planes
        for (i in 0..2) {
            val b = p[i].buffer
            if (planes[i].size < b.capacity() + 1) planes[i] = ByteArray(b.capacity() + 1)
            b.rewind()
            b.get(planes[i], 0, b.remaining())
        }
        if (pixels.size != w * h) pixels = IntArray(w * h)
        Yuv.upright(planes[0], planes[1], planes[2], w, h, p[0].rowStride, p[1].rowStride, p[1].pixelStride, turn, pixels)
        val sideways = turn % 180 != 0
        val ow = if (sideways) h else w
        val oh = if (sideways) w else h
        val bm = bitmap?.takeIf { it.width == ow && it.height == oh } ?: Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888).also { bitmap = it }
        bm.setPixels(pixels, 0, ow, 0, 0, ow, oh)
        val ms = maxOf(t / 1_000_000, lastMs + 1)
        lastMs = ms
        sentTurn = extra
        pending = System.nanoTime()
        net.detectAsync(BitmapImageBuilder(bm).build(), ms)
    }

    private fun found(r: HandLandmarkerResult, w: Int, h: Int) {
        val turned = sentTurn
        val took = (System.nanoTime() - pending) / 1e6f
        pending = 0L
        costMs = if (costMs == 0f) took else costMs + (took - costMs) * 0.1f
        val out = ArrayList<Hand>(2)
        val points = r.landmarks()
        val world = r.worldLandmarks()
        val names = r.handedness()
        for (i in points.indices) {
            if (points[i].size != 21 || world.size <= i || world[i].size != 21) continue
            val wm = FloatArray(63)
            val px = FloatArray(42)
            for (k in 0 until 21) {
                wm[k * 3] = world[i][k].x(); wm[k * 3 + 1] = world[i][k].y(); wm[k * 3 + 2] = world[i][k].z()
                px[k * 2] = (points[i][k].x() - 0.5f) * w; px[k * 2 + 1] = (points[i][k].y() - 0.5f) * h
            }
            var name = names.getOrNull(i)?.firstOrNull()?.categoryName() ?: "mano"
            if (out.any { it.label == name }) name += " 2"
            out += Hand(name, wm, px)
        }
        HandInput.onHands(out, focalPx, turned, front, r.timestampMs() * 1_000_000)
    }

    fun close() {
        try { net.close() } catch (t: Throwable) { Log.w("RayNeoDesk", "mani", t) }
    }

    companion object {
        @Volatile var costMs = 0f
            private set
    }
}
