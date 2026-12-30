package com.rayneodex.hands

import kotlin.math.hypot

/**
 * La mano che muove il puntatore, letta anche nei pixel ([PalmFlow]): 60 immagini al secondo invece di 40 letture, e 50 ms prima. Sulla mano vera (prova guidata del
 * 2026-12-30) il ritardo scende da 175 ms a 16-32 e lo sbaglio a un quarto, col tremolio di prima. Segue una mano sola, quella del puntatore; dita, gesti e distanza
 * restano di MediaPipe. Se si perde, [step] dice di no e si torna alle sole letture.
 *
 * Le immagini arrivano dal thread della camera ([image]), le letture da quello delle reti ([hand]), le domande dal disegno ([step]).
 */
class FlowMouse(private val make: (Int, Int) -> PointEye) {
    private val glide = HandFlow(CALM, LEAD, PULL)
    private var eye: PointEye? = null
    private var palm: PalmFlow? = null
    private var w = 0
    private var h = 0
    private var broken = false

    private var owner: Any? = null
    private var ready = false
    private var focal = 1f
    private var base = 0
    private var extra = 0
    private var front = true
    private var depth = 0f
    private var depthAt = 0L
    private var heading: FloatArray? = null
    private var jumps = 0
    private var known = false
    private var px = 0f
    private var py = 0f
    private var way = FloatArray(2)
    private val a = FloatArray(3)
    private val b = FloatArray(3)
    private val up = FloatArray(2)

    private val at = FloatArray(2)
    private val was = FloatArray(2)
    private var from = 0L

    /** Gradi al secondo della mano, prima della velocità scelta. */
    var speed = 0f
        private set
    /** Immagini in cui la mano si è seguita, per il registro. */
    var followed = 0

    @Synchronized
    fun reset() {
        owner = null
        palm?.reset()
        restart()
    }

    private fun restart() {
        glide.reset()
        ready = false
        known = false
        from = 0L
        speed = 0f
        depthAt = 0L
        heading = null
    }

    /** Immagine della camera, com'è uscita. [base] = di quanto va girata col telefono in verticale, [rot] = come sta il telefono. */
    @Synchronized
    fun image(luma: ByteArray, stride: Int, w: Int, h: Int, base: Int, t: Long, rot: FloatArray?) {
        if (broken) return
        if (w != this.w || h != this.h) {
            close()
            try { eye = make(w, h) } catch (_: Throwable) { broken = true; return }
            palm = PalmFlow(eye!!)
            this.w = w; this.h = h
            restart()
        }
        this.base = base
        val p = palm ?: return
        val moved = p.image(t, luma, stride)
        if (!p.live) { if (ready) restart(); return }
        if (!moved || owner == null || rot == null || depth == 0f) return
        val d = heading ?: PhoneTurn.forward(rot, com.rayneodex.Prefs.cameraSpot.coerceAtLeast(CameraSpot.FRONT))?.also { heading = it } ?: return
        // finito lontano e rimesso a posto da MediaPipe: non è strada fatta dalla mano
        if (known && p.jumps == jumps) {
            ray(px, py, a); ray(p.x, p.y, b)
            val x = b[0] - a[0]; val y = b[1] - a[1]; val z = b[2] - a[2]
            way[0] += ((rot[0] * x + rot[1] * y + rot[2] * z) * d[1] - (rot[3] * x + rot[4] * y + rot[5] * z) * d[0]) * depth * DEG_PER_M
            way[1] += (rot[6] * x + rot[7] * y + rot[8] * z) * depth * DEG_PER_M
        }
        jumps = p.jumps
        px = p.x; py = p.y
        known = true
        ready = true
        followed++
        glide.push(t, way[0], way[1])
    }

    private fun ray(x: Float, y: Float, out: FloatArray) {
        upright(x, y, (base + extra) % 360, w, h, up)
        PhoneTurn.toDevice(up[0] / focal, up[1] / focal, 1f, extra, front, out)
    }

    /** Lettura di MediaPipe della mano [who]: [points] = 21 punti dal centro dell'immagine raddrizzata, [z] = distanza in metri. */
    @Synchronized
    fun hand(who: Any, points: FloatArray, focal: Float, extra: Int, front: Boolean, z: Float, t: Long) {
        val p = palm ?: return
        if (who != owner || extra != this.extra || front != this.front) {
            p.reset()
            restart()
            owner = who
        }
        this.focal = focal; this.extra = extra; this.front = front
        // la distanza misurata balla: cambia piano, come in [HandMouse]
        depth = if (depthAt == 0L) z else depth + (z - depth) * ((t - depthAt) / 1e9f / 0.6f).coerceIn(0f, 0.5f)
        depthAt = t
        p.landmarks(t, FlowTape.raw(points, (base + extra) % 360, w, h))
    }

    /** Adesso si sta seguendo la mano [who]. */
    @Synchronized
    fun follows(who: Any) = ready && who == owner

    /** Dita che si chiudono, menu, pugno: la strada fatta intanto non conta. */
    @Synchronized
    fun skip() { from = 0L }

    /** Di quanti gradi spostare il puntatore dall'ultima volta, con la velocità [gain]. Falso = niente da dire. */
    @Synchronized
    fun step(now: Long, gain: Float, out: FloatArray): Boolean {
        out[0] = 0f; out[1] = 0f
        if (!ready || !glide.at(now, at)) { from = 0L; return false }
        val dt = (now - from) / 1e9f
        val first = from == 0L || dt > 0.15f
        if (!first && dt <= 0f) return true
        from = now
        val dx = at[0] - was[0]
        val dy = at[1] - was[1]
        at.copyInto(was)
        if (first) { speed = 0f; return true }
        speed += (hypot(dx, dy) / dt - speed) * (dt / 0.1f).coerceAtMost(1f)
        val k = gain * HandMouse.boost(speed)
        out[0] = dx * k; out[1] = dy * k
        return true
    }

    @Synchronized
    fun close() {
        (eye as? AutoCloseable)?.close()
        eye = null; palm = null
        w = 0; h = 0
        restart()
    }

    companion object {
        private const val DEG_PER_M = 220f
        // gli stessi della prova ([FlowLab])
        private const val CALM = 1.5f
        private const val LEAD = 0.8f
        private const val PULL = 60f

        /** Il contrario di [FlowTape.raw], per un punto. */
        fun upright(rx: Float, ry: Float, turn: Int, w: Int, h: Int, out: FloatArray) {
            val x = rx - w / 2f + 0.5f
            val y = ry - h / 2f + 0.5f
            out[0] = when (turn) { 90 -> -y; 180 -> -x; 270 -> y; else -> x }
            out[1] = when (turn) { 90 -> x; 180 -> -y; 270 -> -x; else -> y }
        }
    }
}

/** Dov'era il puntatore poco fa. Le dita che si chiudono si vedono 100 ms dopo, e intanto col flusso il puntatore le ha già seguite. */
class Footsteps {
    private val t = LongArray(64)
    private val x = FloatArray(64)
    private val y = FloatArray(64)
    private var n = 0

    fun reset() { n = 0 }

    fun add(now: Long, px: Float, py: Float) {
        if (n > 0 && now - t[(n - 1) % 64] in 0 until 6_000_000L) return
        val i = n++ % 64
        t[i] = now; x[i] = px; y[i] = py
    }

    /** Falso = non si sa. */
    fun at(time: Long, out: FloatArray): Boolean {
        for (back in 0 until minOf(n, 64)) {
            val i = (n - 1 - back) % 64
            if (t[i] > time) continue
            if (time - t[i] > 100_000_000L) return false
            out[0] = x[i]; out[1] = y[i]
            return true
        }
        return false
    }
}
