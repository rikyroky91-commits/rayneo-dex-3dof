package com.rayneodex.hands

import android.content.Context
import android.graphics.Bitmap
import android.media.Image
import android.os.Handler
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import com.rayneodex.Prefs

/**
 * Riconosce le mani nelle immagini della camera (MediaPipe, modello Google Apache-2.0), tutto sul telefono:
 * l'immagine vive il tempo di leggerla e non viene salvata né mandata da nessuna parte. Tutto sul thread della camera [on],
 * dove va anche creato: i thread di MediaPipe ne ereditano la priorità.
 *
 * Mentre la rete lavora, l'immagine più nuova si prepara già e parte appena la rete è libera: aspettando quella dopo, con la
 * camera a 15-30 al secondo si perdeva una su due (2026-12-22: 7-8 mani al secondo).
 *
 * Due reti: finché MediaPipe ne aspetta due e ne vede una, a ogni immagine rifà anche la ricerca dei palmi, la parte lenta.
 * Con una mano quindi lavora [one]; ogni [LOOK_NS] tocca a [two], e se le vede tutte e due resta lei.
 */
internal class HandTracker(private val context: Context, private val orientation: Int, private val front: Boolean, private val focalPx: Float, private val on: Handler) {
    private class Slot { var bitmap: Bitmap? = null; var t = 0L; var extra = 0 }
    private val slots = arrayOf(Slot(), Slot())
    /** Quella che la rete sta (o stava) leggendo; nell'altra si può scrivere. */
    private var inNet = 0
    private var ready = false
    private var closed = false
    private var errors = 0
    /** Una mano: punti in metri (x, y, z) e in pixel dal centro dell'immagine raddrizzata (x a destra, y in giù). */
    class Hand(val label: String, val world: FloatArray, val px: FloatArray)

    private var pixels = IntArray(0)
    private var planes = Array(3) { ByteArray(0) }
    @Volatile private var pending = 0L
    private var lastMs = 0L
    /** Giro dell'immagine in lavorazione: ce n'è una sola alla volta. */
    @Volatile private var sentTurn = 0

    private var one = open(1)
    private var two = open(2)
    @Volatile private var both = false
    @Volatile private var bothAt = 0L
    @Volatile private var sentTwo = false
    private var lookedAt = 0L

    private fun open(n: Int, gpu: Boolean = Prefs.handsGpu): HandLandmarker = try {
        create(n, gpu)
    } catch (t: Throwable) {
        if (!gpu) throw t
        Log.w("RayNeoDesk", "mani sulla scheda grafica: $t")
        Prefs.handsGpu = false
        create(n, false)
    }

    private fun create(n: Int, gpu: Boolean) = HandLandmarker.createFromOptions(
        context,
        HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("hand_landmarker.task").setDelegate(if (gpu) Delegate.GPU else Delegate.CPU).build())
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumHands(n)
            .setMinHandDetectionConfidence(0.55f)
            .setMinTrackingConfidence(0.5f)
            .setResultListener { r, image -> found(r, image.width, image.height) }
            .setErrorListener { e -> Log.w("RayNeoDesk", "mani", e); pending = 0L; on.post { failed() } }
            .build(),
    )

    private val busy get() = pending != 0L && System.nanoTime() - pending < 500_000_000L

    /** La scheda grafica può rifiutarsi anche a metà: si torna al processore. */
    private fun failed() {
        if (closed || !Prefs.handsGpu || ++errors < 3) return
        Prefs.handsGpu = false
        for (n in listOf(one, two)) try { n.close() } catch (_: Throwable) {}
        one = create(1, false)
        two = create(2, false)
    }

    /** [t] = istante dello scatto su System.nanoTime. */
    fun frame(image: Image, t: Long, extra: Int) {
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
        val s = slots[1 - inNet]
        val bm = s.bitmap?.takeIf { it.width == ow && it.height == oh } ?: Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888).also { s.bitmap = it }
        bm.setPixels(pixels, 0, ow, 0, 0, ow, oh)
        s.t = t
        s.extra = extra
        ready = true
        if (!busy) send()
    }

    private fun send() {
        if (closed || !ready || busy) return
        ready = false
        inNet = 1 - inNet
        val s = slots[inNet]
        val bm = s.bitmap ?: return
        val ms = maxOf(s.t / 1_000_000, lastMs + 1)
        lastMs = ms
        sentTurn = s.extra
        val now = System.nanoTime()
        sentTwo = both || now - lookedAt > LOOK_NS
        if (sentTwo) lookedAt = now
        pending = now
        (if (sentTwo) two else one).detectAsync(BitmapImageBuilder(bm).build(), ms)
    }

    private fun found(r: HandLandmarkerResult, w: Int, h: Int) {
        val turned = sentTurn
        if (sentTwo) {
            val now = System.nanoTime()
            if (r.landmarks().size > 1) { both = true; bothAt = now } else if (now - bothAt > 400_000_000L) both = false
        }
        val took = (System.nanoTime() - pending) / 1e6f
        pending = 0L
        on.post { send() }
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
        closed = true
        for (n in listOf(one, two)) try { n.close() } catch (t: Throwable) { Log.w("RayNeoDesk", "mani", t) }
    }

    companion object {
        private const val LOOK_NS = 500_000_000L
        @Volatile var costMs = 0f
            private set
    }
}
