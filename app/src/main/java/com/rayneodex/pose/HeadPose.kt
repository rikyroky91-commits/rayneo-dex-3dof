package com.rayneodex.pose

import com.rayneodex.Prefs
import com.rayneodex.math.Mat3
import com.rayneodex.math.Quat
import com.rayneodex.math.Vec3
import kotlin.math.sqrt

/**
 * Posa della testa dagli IMU degli occhiali: calibrazione, filtro, montaggio del sensore,
 * ricentraggio e predizione. onSample gira nel thread USB, computeHead nel thread del renderer.
 */
class HeadPose : PoseSource {
    /** [acc] = come sta cambiando la velocità, vedi [TurnAhead]. */
    class Snapshot(val q: Quat, val wx: Float, val wy: Float, val wz: Float, val t: Long, val acc: FloatArray)

    private class Scratch {
        val r = FloatArray(9)
        val r0 = FloatArray(9)
        val a = FloatArray(9)
        val t = FloatArray(9)
        val turn = FloatArray(3)
    }

    /** Come si muove la testa, negli assi degli schermi (X destra, Y alto, Z dietro): serve a [HandSplit]. */
    val motion = Motion()
    private val mr = FloatArray(9)
    private val mr0 = FloatArray(9)

    private val scratch = ThreadLocal.withInitial { Scratch() }

    @Volatile var snapshot: Snapshot? = null
    @Volatile var calibrated = false
    @Volatile var status = "in attesa dei dati"
    /** Errore del giroscopio stimato, in gradi/s (per la diagnostica). */
    fun biasDeg() = bias.map { Math.toDegrees(it.toDouble()).toFloat() }
    /** Correzione lenta del bias, buchi nei dati e ricentri dall'avvio (per il diario della posa). */
    val learnedDeg get() = worn.learnedDeg
    @Volatile var gaps = 0
        private set
    @Volatile var recenters = 0
        private set
    /** Salti dell'errore del giroscopio corretti dall'avvio. */
    @Volatile var jumps = 0
        private set
    val accel = FloatArray(3)
    val gyroDeg = FloatArray(3)

    private val calib = StillCalibration()
    private val worn = WornBias()
    private val check = BiasCheck()
    private val hold = StillHold()
    private val drift = YawDrift()
    /** Dice se la testa gira davvero ([Compass]); senza i suoi dati tutto funziona come prima. */
    val compass = Compass()
    private val field = FloatArray(3)
    @Volatile private var fieldOk = false
    private val up = FloatArray(3)
    /** Gradi già scivolati da restituire all'imbardata, piano. */
    private var owed = 0f
    /** Dopo quanti secondi si è capito che un salto era rientrato, l'ultima volta. */
    @Volatile var returnedS = 0f
        private set
    /** Derive attorno alla verticale corrette dall'avvio. */
    @Volatile var drifts = 0
        private set
    /** L'ultima, in gradi al secondo. */
    @Volatile var driftDeg = 0f
        private set
    /** Testa ferma: non si muove niente, nemmeno lo spostamento del 6DoF. */
    val still get() = hold.on
    private val filter = OrientationFilter()
    private val ahead = TurnAhead()
    private var bias = FloatArray(3)
    private var upBody = floatArrayOf(0f, 1f, 0f)
    @Volatile private var ref = Quat()
    @Volatile private var mount = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    @Volatile private var recenterRequested = false
    @Volatile private var recalibrateRequested = false
    private var lastT = 0L
    private var recenterSince = 0L
    private var centeredT = 0L

    // partenza rapida: basta la direzione della gravità (~0,2 s), il bias si affina dopo, da fermi
    private val sumA = DoubleArray(3)
    private var nA = 0
    private var startA = 0L
    private var biasReady = false

    override fun recenter() {
        recenterRequested = true
    }

    /** Campo magnetico, negli assi della sua bussola e in unità qualsiasi. Va detto prima di [onSample]. */
    fun onField(x: Float, y: Float, z: Float) {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite() || (x == 0f && y == 0f && z == 0f)) return
        field[0] = x; field[1] = y; field[2] = z
        fieldOk = true
    }

    fun recalibrate() {
        recalibrateRequested = true
    }

    /** Accelerometro in m/s², giroscopio in gradi/s, t in nanosecondi (arrivo del pacchetto). */
    fun onSample(ax: Float, ay: Float, az: Float, gxDeg: Float, gyDeg: Float, gzDeg: Float, t: Long) {
        accel[0] = ax; accel[1] = ay; accel[2] = az
        gyroDeg[0] = gxDeg; gyroDeg[1] = gyDeg; gyroDeg[2] = gzDeg
        val sign = if (Prefs.invertGyro) -1f else 1f
        val gx = Math.toRadians(gxDeg.toDouble()).toFloat() * sign
        val gy = Math.toRadians(gyDeg.toDouble()).toFloat() * sign
        val gz = Math.toRadians(gzDeg.toDouble()).toFloat() * sign
        val dt = if (lastT == 0L) 0f else (t - lastT) / 1e9f
        lastT = t

        if (recalibrateRequested) {
            recalibrateRequested = false
            calibrated = false
            snapshot = null
            calib.reset()
            worn.reset()
            check.reset()
            hold.reset()
            drift.reset()
            compass.reset()
            owed = 0f
            ahead.reset()
            biasReady = false
            bias = FloatArray(3)
            sumA.fill(0.0); nA = 0
        }

        if (!calibrated) {
            // Non serve stare fermi: con gli occhiali addosso la testa si muove sempre un po'.
            status = "avvio"
            sumA[0] += ax.toDouble(); sumA[1] += ay.toDouble(); sumA[2] += az.toDouble()
            if (nA++ == 0) startA = t
            if (nA < 5 || t - startA < 200_000_000L) return
            val up = floatArrayOf((sumA[0] / nA).toFloat(), (sumA[1] / nA).toFloat(), (sumA[2] / nA).toFloat())
            sumA.fill(0.0); nA = 0
            if (sqrt(up[0] * up[0] + up[1] * up[1] + up[2] * up[2]) !in 8f..11.6f) return
            upBody = up
            filter.reset(upBody)
            rebuildMount(recenterAfter = false)
            ref = levelRef(filter.q, mount)
            calibrated = true
            centeredT = t
            status = "pronto"
            return
        }

        calib.add(gx, gy, gz, t)?.let { b ->
            // Errore grande = la taratura interna degli occhiali è cambiata di colpo: si corregge subito.
            val d = Vec3.length(floatArrayOf(b[0] - bias[0], b[1] - bias[1], b[2] - bias[2]))
            // una girata lenta e regolarissima somiglia a occhiali appoggiati: la bussola dice di no
            if (d > 0.01f && compass.turning(t, 1f)) return@let
            val k = if (biasReady && d < 0.01f) 0.3f else 1f
            for (i in 0..2) bias[i] += k * (b[i] - bias[i])
            biasReady = true
            if (d > 0.01f) check.reset()
        }

        if (dt > 0.1f) { filter.settle(); check.settle(); drift.reset(); compass.reset() } // persi dei movimenti: l'inclinazione si riprende dalla gravità
        val wx = gx - bias[0]
        val wy = gy - bias[1]
        val wz = gz - bias[2]
        if (dt > 0.1f) {
            gaps++
            // L'imbardata persa nel buco non la ridà nessuno: si stima dalla velocità prima e dopo.
            val s = snapshot
            if (dt < 1f && s != null) {
                val h = dt / 2
                filter.q.set(filter.q * Quat.fromRotationVector((s.wx + wx) * h, (s.wy + wy) * h, (s.wz + wz) * h)).normalize()
            }
        }
        if (dt <= 0f || dt > 0.1f) return
        worn.add(wx, wy, wz, ax, ay, az, t, filter.tiltError, filter.tiltValid, filter.kp, check.gap(bias))?.let { c ->
            if (c.seenSec > 0f && compass.turning(t, c.seenSec)) return@let // la bussola dice che ci si sta girando davvero
            val before = bias.copyOf()
            for (i in 0..2) bias[i] += c.error[i]
            // Un errore grande l'aveva assorbito l'inclinazione; per i ritocchi lenti basta la correzione normale.
            if (c.seenSec > 0f) {
                jumps++
                check.jumped(before, t)
                filter.settle()
                // Lo schermo è già scivolato di lato mentre lo si misurava: quel pezzo si restituisce.
                val sec = minOf(c.seenSec, (t - centeredT) / 1e9f)
                giveBack(c.error, sec)
            }
        }
        filter.update(wx, wy, wz, ax, ay, az, dt)
        val used = bias.copyOf()
        val wrong = check.add(gx, gy, gz, ax, ay, az, dt, t, filter, bias)
        if (wrong > 0f) {
            jumps++
            worn.forget()
            returnedS = wrong
            giveBack(FloatArray(3) { bias[it] - used[it] }, minOf(wrong, (t - centeredT) / 1e9f))
        }
        askCompass(wx, wy, wz, ax, ay, az, t)
        val around = Math.toDegrees(filter.aroundUp(wx, wy, wz).toDouble()).toFloat()
        stopDrift(around, wx, wy, wz, dt, t)
        val back = hold.add(
            around,
            Math.toDegrees(sqrt(wx * wx + wy * wy + wz * wz).toDouble()).toFloat(), dt,
        )
        if (back != 0f) filter.turn(Math.toRadians(back.toDouble()).toFloat())
        if (recenterRequested && recenterSince == 0L) {
            recenterSince = t
            filter.settle()
        }
        // Il ricentro parte da una verticale appena riallineata alla gravità (di solito 0,2 s, al massimo 1,5 s).
        if (recenterRequested && (!filter.settling || t - recenterSince > 1_500_000_000L)) {
            recenterRequested = false
            recenterSince = 0L
            recenters++
            owed = 0f
            centeredT = t
            // Chi ricentra guarda dritto davanti: la verticale di adesso vale come "su" del montaggio
            // (gli occhiali possono essere partiti appoggiati sul tavolo, inclinati).
            val r = FloatArray(9)
            filter.q.toMatrix(r)
            upBody = floatArrayOf(r[6], r[7], r[8])
            rebuildMount(recenterAfter = false)
            ref = levelRef(filter.q, mount)
        }
        ahead.add(wx, wy, wz, t)
        snapshot = Snapshot(filter.q.copy(), wx, wy, wz, t, ahead.a.copyOf())
        if (motion.on) {
            motion.spin = Math.toDegrees(sqrt(wx * wx + wy * wy + wz * wz).toDouble()).toFloat()
            // corpo → mondo, via la gravità, mondo → corpo al ricentro → assi della testa
            filter.q.toMatrix(mr)
            ref.toMatrix(mr0)
            val gx0 = mr[0] * ax + mr[1] * ay + mr[2] * az
            val gy0 = mr[3] * ax + mr[4] * ay + mr[5] * az
            val gz0 = mr[6] * ax + mr[7] * ay + mr[8] * az - 9.81f
            val bx = mr0[0] * gx0 + mr0[3] * gy0 + mr0[6] * gz0
            val by = mr0[1] * gx0 + mr0[4] * gy0 + mr0[7] * gz0
            val bz = mr0[2] * gx0 + mr0[5] * gy0 + mr0[8] * gz0
            val h = mount
            motion.add(t, h[0] * bx + h[1] * by + h[2] * bz, h[3] * bx + h[4] * by + h[5] * bz, h[6] * bx + h[7] * by + h[8] * bz)
        }
    }

    /** Restituisce quanto l'errore [e] (rad/s) ha fatto scivolare l'imbardata in [sec] secondi, ma piano: tutto in un colpo era uno scatto di 5-16 gradi (2026-12-30). */
    private fun giveBack(e: FloatArray, sec: Float) {
        owed -= Math.toDegrees(filter.aroundUp(e[0], e[1], e[2]).toDouble()).toFloat() * sec
    }

    private fun askCompass(wx: Float, wy: Float, wz: Float, ax: Float, ay: Float, az: Float, t: Long) {
        if (!fieldOk) return
        filter.q.toMatrix(mr)
        up[0] = mr[6]; up[1] = mr[7]; up[2] = mr[8]
        val deg = Math.toDegrees(1.0).toFloat()
        val e = compass.add(t, floatArrayOf(wx * deg, wy * deg, wz * deg), field, floatArrayOf(ax, ay, az), up) ?: return
        for (i in 0..2) { e[i] /= deg; bias[i] += e[i] }
        giveBack(e, minOf(Compass.SEEN_S, (t - centeredT) / 1e9f))
        // chi stava misurando l'errore di prima ricomincia
        worn.forget(); check.reset(); drift.reset(); hold.reset()
    }

    /** Rotazione regolare solo attorno alla verticale: è il giroscopio, vedi [YawDrift]. */
    private fun stopDrift(around: Float, wx: Float, wy: Float, wz: Float, dt: Float, t: Long) {
        filter.q.toMatrix(mr)
        val deg = Math.toDegrees(1.0).toFloat()
        val e = drift.add(around, wx * deg - around * mr[6], wy * deg - around * mr[7], wz * deg - around * mr[8], dt)
        if (e != 0f && !compass.turning(t, YawDrift.SEEN_S)) {
            for (i in 0..2) bias[i] += e / deg * mr[6 + i]
            owed -= e * minOf(YawDrift.SEEN_S, (t - centeredT) / 1e9f)
            drifts++
            hold.reset()
            driftDeg = e
        }
        if (owed == 0f) return
        val step = if (kotlin.math.abs(owed) < 0.02f) owed else owed * (dt / 0.8f)
        owed -= step
        filter.turn(step / deg)
    }

    /**
     * Montaggio del sensore: X = asse del beccheggio (destra), "su" = gravità a riposo
     * proiettata nel piano Y/Z. Le due inversioni correggono segni diversi da quelli attesi.
     */
    fun rebuildMount(recenterAfter: Boolean = true) {
        Prefs.autoMount?.let { auto ->
            mount = auto.copyOf()
            if (recenterAfter) recenter()
            return
        }
        var up = Vec3.normalized(floatArrayOf(0f, upBody[1], upBody[2]))
        if (Prefs.flipUp) up = floatArrayOf(-up[0], -up[1], -up[2])
        val right = floatArrayOf(if (Prefs.flipX) -1f else 1f, 0f, 0f)
        val back = Vec3.cross(right, up)
        mount = floatArrayOf(
            right[0], right[1], right[2],
            up[0], up[1], up[2],
            back[0], back[1], back[2],
        )
        if (recenterAfter) recenter()
    }

    override fun computeHead(nowNanos: Long, out: FloatArray): Boolean {
        val s = snapshot ?: return false
        val h = mount
        val r0q = ref
        val dt = ((nowNanos - s.t) / 1e9f + Prefs.predictionMs / 1000f).coerceIn(0f, 0.07f)
        val w = scratch.get()!!
        TurnAhead.turn(s.wx, s.wy, s.wz, s.acc, dt, w.turn)
        val qp = s.q * Quat.fromRotationVector(w.turn[0], w.turn[1], w.turn[2])
        qp.toMatrix(w.r)
        r0q.toMatrix(w.r0)
        Mat3.mulAtB(w.r0, w.r, w.a)   // corpo(t) -> corpo(riferimento)
        Mat3.mul(h, w.a, w.t)
        Mat3.mulABt(w.t, h, out)      // espresso negli assi della testa
        return true
    }

    companion object {
        /**
         * Riferimento del ricentro: dritto davanti a dove si guarda, ma con l'orizzonte secondo la gravità.
         * Se si copiasse la posa così com'è, ricentrando con la testa piegata di lato lo schermo resterebbe storto.
         */
        fun levelRef(q: Quat, mount: FloatArray): Quat {
            val r = FloatArray(9)
            q.toMatrix(r)
            fun world(k: Int) = FloatArray(3) { i ->
                r[3 * i] * mount[3 * k] + r[3 * i + 1] * mount[3 * k + 1] + r[3 * i + 2] * mount[3 * k + 2]
            }
            val back = Vec3.normalized(world(2))
            // "su" del mondo, dalla parte in cui sta la testa (vale anche con gli assi invertiti a mano)
            val z = floatArrayOf(0f, 0f, if (world(1)[2] < 0f) -1f else 1f)
            val side = Vec3.cross(z, back)
            if (Vec3.length(side) < 0.2f) return q.copy() // si guarda quasi in verticale: orizzonte indefinito
            val right = Vec3.normalized(side)
            val up = Vec3.cross(back, right)
            val m = FloatArray(9)
            for (i in 0..2) for (j in 0..2) {
                m[3 * i + j] = right[i] * mount[j] + up[i] * mount[3 + j] + back[i] * mount[6 + j]
            }
            return Quat.fromMatrix(m)
        }
    }
}
