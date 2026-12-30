package com.rayneodex.hands

import android.content.Context
import android.graphics.Bitmap
import android.media.Image
import android.os.Handler
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.rayneodex.Heat
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult

/**
 * Riconosce le mani nelle immagini della camera (MediaPipe, modello Google Apache-2.0), tutto sul telefono:
 * l'immagine vive il tempo di leggerla e non viene salvata né mandata da nessuna parte. Tutto sul thread della camera [on],
 * dove va anche creato: i thread di MediaPipe ne ereditano la priorità.
 *
 * Mentre le reti lavorano, l'immagine più nuova si prepara già e parte appena una è libera.
 *
 * Quattro reti, al massimo due al lavoro insieme su immagini diverse. Finché MediaPipe aspetta due mani e ne vede una, a ogni
 * immagine rifà anche la ricerca dei palmi, la parte lenta: con una mano lavorano quindi [ones]; ogni [LOOK_NS] tocca a una
 * di [twos], e se le vede tutte e due restano loro.
 */
internal class HandTracker(private val context: Context, private val orientation: Int, private val front: Boolean, private val focalPx: Float, private val on: Handler) {
    private class Slot { var bitmap: Bitmap? = null; var t = 0L; var extra = 0 }
    private inner class Lane(val hands: Int) {
        var slot = Slot()
        @Volatile var sent = 0L
        @Volatile var extra = 0
        var lastMs = 0L
        /** Sta seguendo una mano fantasma: con un'immagine nera la lascia e torna a cercare. */
        @Volatile var flush = false
        @Volatile var blank = false
        val busy get() = sent != 0L && System.nanoTime() - sent < 500_000_000L
        val net: HandLandmarker = create(this)
    }
    private var waiting = Slot()
    private var ready = false
    @Volatile private var closed = false
    /** Una mano: punti in metri (x, y, z) e in pixel dal centro dell'immagine raddrizzata (x a destra, y in giù). */
    class Hand(val label: String, val world: FloatArray, val px: FloatArray, /** Tocca il bordo dell'immagine: sta per uscire. */ val edge: Boolean = false,
        /** Pollice, indice o medio al bordo o fuori: da lì in poi sono inventati. Il polso fuori invece non dà fastidio. */ val cut: Boolean = false,
        /** Il palmo è sul bordo: per ora si vede, ma basta un pizzico per farla uscire. */ val low: Boolean = false)

    private var pixels = IntArray(0)
    private var planes = Array(3) { ByteArray(0) }
    private var luma = ByteArray(0)
    private val boost = HandBoost(context)
    private val ones = List(2) { Lane(1) }
    private val twos = List(2) { Lane(2) }
    @Volatile private var both = false
    @Volatile private var bothAt = 0L
    private var lookedAt = 0L
    private var lastOut = 0L
    private val ghosts = GhostHands()
    private var usedT = 0L

    // sempre sul processore: sulla scheda grafica dell'S26 Plus la preparazione resta ferma oltre 15 secondi (2026-12-22)
    private fun create(lane: Lane) = HandLandmarker.createFromOptions(
        context,
        HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build())
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumHands(lane.hands)
            .setMinHandDetectionConfidence(0.45f)
            .setMinHandPresenceConfidence(0.5f)
            .setMinTrackingConfidence(0.5f)
            .setResultListener { r, image -> found(lane, r, image.width, image.height) }
            .setErrorListener { e -> Log.w("RayNeoDesk", "mani", e); lane.sent = 0L }
            .build(),
    )

    /** [t] = istante dello scatto su System.nanoTime. */
    fun frame(image: Image, t: Long, extra: Int) {
        fed++
        tape?.image(image.planes[0].buffer.duplicate(), image.planes[0].rowStride, image.width, image.height, focalPx, t, System.nanoTime())
        if (HandInput.pixels && !idle()) {
            val b = image.planes[0].buffer.duplicate()
            if (luma.size < b.capacity()) luma = ByteArray(b.capacity())
            b.rewind()
            b.get(luma, 0, b.remaining())
            HandInput.flow.image(luma, image.planes[0].rowStride, image.width, image.height, orientation, t, com.rayneodex.pose.FaceCamera.rotation())
        }
        // Senza mani in vista la rete cerca i palmi in tutta l'immagine, il lavoro più pesante, e da sola scaldava il telefono: bastano
        // 12 occhiate al secondo. A telefono caldo 30, costanti, invece di 60 che poi crollano.
        val gap = if (idle()) (if (com.rayneodex.desktop.Cinema.active && com.rayneodex.desktop.Cinema.game) 250_000_000L else 80_000_000L) else if (Heat.hot) 30_000_000L else 0L
        if (t - usedT in 0 until gap) return
        usedT = t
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
        val s = waiting
        val bm = s.bitmap?.takeIf { it.width == ow && it.height == oh } ?: Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888).also { s.bitmap = it }
        bm.setPixels(pixels, 0, ow, 0, 0, ow, oh)
        s.t = t
        s.extra = extra
        ready = true
        send()
    }

    private fun idle() = System.nanoTime() - HandInput.seenAt > 1_500_000_000L

    private fun send() {
        if (closed || !ready) return
        val all = ones + twos
        if (all.count { it.busy } >= 2) return
        val now = System.nanoTime()
        val look = both || (!idle() && now - lookedAt > (if (Heat.hot) 2 * LOOK_NS else LOOK_NS) && twos.none { it.busy })
        val lane = (if (look) twos else ones).firstOrNull { !it.busy } ?: return
        if (look) lookedAt = now
        ready = false
        val s = waiting
        waiting = lane.slot
        lane.slot = s
        val ms = maxOf(s.t / 1_000_000, lane.lastMs + 1)
        lane.lastMs = ms
        lane.extra = s.extra
        lane.sent = now
        lane.blank = lane.flush
        if (lane.flush) { lane.flush = false; s.bitmap?.eraseColor(android.graphics.Color.BLACK) }
        lane.net.detectAsync(BitmapImageBuilder(s.bitmap ?: return).build(), ms)
    }

    @Synchronized
    private fun found(lane: Lane, r: HandLandmarkerResult, w: Int, h: Int) {
        val turned = lane.extra
        val now = System.nanoTime()
        if (lane.blank) {
            lane.blank = false
            lane.sent = 0L
            if (!closed) on.post { send() }
            return
        }
        val points = r.landmarks()
        val pixels = points.map { p -> if (p.size != 21) FloatArray(42) else FloatArray(42) { if (it % 2 == 0) (p[it / 2].x() - 0.5f) * w else (p[it / 2].y() - 0.5f) * h } }
        val real = ghosts.real(pixels, now)
        if (real.any { !it }) { lane.flush = true; faked++ }
        if (lane.hands == 2) {
            if (real.count { it } > 1) { both = true; bothAt = now } else if (now - bothAt > 400_000_000L) both = false
        }
        val tookNs = now - lane.sent
        lane.sent = 0L
        if (closed) return
        on.post { send() }
        boost.worked(tookNs)
        costMs = if (costMs == 0f) tookNs / 1e6f else costMs + (tookNs / 1e6f - costMs) * 0.1f
        // era solo un'occhiata per la seconda mano, e non c'è: la prima la segue già l'altra rete, senza buchi
        if (lane.hands == 2 && !both && now - HandInput.seenAt < 300_000_000L) return
        // solo un fantasma: come se questa immagine non ci fosse
        if (points.isNotEmpty() && real.none { it }) return
        // due reti insieme: un risultato più vecchio di quello già mostrato non serve
        if (r.timestampMs() <= lastOut) return
        lastOut = r.timestampMs()
        val out = ArrayList<Hand>(2)
        val world = r.worldLandmarks()
        val names = r.handedness()
        for (i in points.indices) {
            if (!real[i] || points[i].size != 21 || world.size <= i || world[i].size != 21) continue
            val wm = FloatArray(63)
            val px = pixels[i]
            for (k in 0 until 21) {
                wm[k * 3] = world[i][k].x(); wm[k * 3 + 1] = world[i][k].y(); wm[k * 3 + 2] = world[i][k].z()
            }
            var name = names.getOrNull(i)?.firstOrNull()?.categoryName() ?: "mano"
            if (out.any { it.label == name }) name += " 2"
            out += Hand(name, wm, px, px.indices.any { kotlin.math.abs(px[it]) > (if (it % 2 == 0) w else h) * 0.485f },
                FINGERS.any { kotlin.math.abs(px[it * 2]) > w * 0.485f || kotlin.math.abs(px[it * 2 + 1]) > h * 0.485f },
                kotlin.math.abs(KNUCKLES.map { px[it * 2] }.average()) > w * 0.44 || kotlin.math.abs(KNUCKLES.map { px[it * 2 + 1] }.average()) > h * 0.44)
        }
        tape?.let { for (h in out) it.hand((orientation + turned) % 360, h.px, h.world, r.timestampMs() * 1_000_000, now) }
        HandInput.onHands(out, focalPx, turned, front, r.timestampMs() * 1_000_000)
    }

    fun close() {
        closed = true
        boost.close()
        for (n in ones + twos) try { n.net.close() } catch (t: Throwable) { Log.w("RayNeoDesk", "mani", t) }
    }

    companion object {
        private const val LOOK_NS = 500_000_000L
        @Volatile var costMs = 0f
            private set
        /** Immagini arrivate dalla camera, per il registro. */
        @Volatile var fed = 0
        /** Mani fantasma scartate, per il registro. */
        @Volatile var faked = 0
        /** Prova del flusso ottico in corso, chiesta dalle Impostazioni: l'unico caso in cui le immagini si salvano. */
        @Volatile var tape: FlowTape? = null
        private val KNUCKLES = intArrayOf(5, 9, 13, 17)
        private val FINGERS = intArrayOf(3, 4, 6, 7, 8, 12)
    }
}
