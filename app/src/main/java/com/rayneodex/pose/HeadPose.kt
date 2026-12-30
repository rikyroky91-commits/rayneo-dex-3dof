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
    /** Tiene ferma l'imbardata col campo terrestre ([North]); senza i suoi dati tutto funziona come prima. */
    val north = North()
    private val field = FloatArray(3)
    private var fieldNew = false
    private val now3 = FloatArray(3)
    private val acc3 = FloatArray(3)
    /** Quanto guardava in basso chi ha ricentrato, rad rispetto agli occhiali: vedi [center]. */
    private var level = Float.NaN
    private var heading: FloatArray? = null
    private var usedHeight = 0f
    @Volatile private var raiseRequested = false
    /** Di quanto adesso si guarda più in alto dell'altezza presa ricentrando, gradi. */
    @Volatile var liftDeg = 0f
        private set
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
        // la bussola è montata girata di un quarto di giro rispetto al giroscopio (misurato il 2026-12-30)
        field[0] = y; field[1] = -x; field[2] = z
        fieldNew = true
    }

    /** Alza il centro fin dove si guarda adesso, senza toccare destra e sinistra. */
    fun raise() {
        raiseRequested = true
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
            north.reset()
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
            level = Float.NaN
            heading = null
            calibrated = true
            centeredT = t
            status = "pronto"
            return
        }

        calib.add(gx, gy, gz, t, ax, ay, az)?.let { b ->
            // Errore grande = la taratura interna degli occhiali è cambiata di colpo: si corregge subito.
            val d = Vec3.length(floatArrayOf(b[0] - bias[0], b[1] - bias[1], b[2] - bias[2]))
            val k = if (biasReady && d < 0.01f) 0.3f else 1f
            val e = FloatArray(3) { k * (b[it] - bias[it]) }
            // una girata lenta e regolarissima somiglia a occhiali appoggiati: attorno alla verticale decide la bussola
            flat(e)
            for (i in 0..2) bias[i] += e[i]
            biasReady = true
            if (d > 0.01f) check.reset()
        }

        if (dt > 0.1f) { filter.settle(); check.settle(); drift.reset(); north.gap() } // persi dei movimenti: l'inclinazione si riprende dalla gravità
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
            flat(c.error)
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
        if (north.on && wrong > 0f) {
            val e = FloatArray(3) { bias[it] - used[it] }
            flat(e)
            for (i in 0..2) bias[i] = used[i] + e[i]
        }
        if (wrong > 0f) {
            jumps++
            worn.forget()
            returnedS = wrong
            giveBack(FloatArray(3) { bias[it] - used[it] }, minOf(wrong, (t - centeredT) / 1e9f))
        }
        askNorth(wx, wy, wz, ax, ay, az, dt, t)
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
            val again = lastCenter != 0L && t - lastCenter < 10_000_000_000L
            lastCenter = t
            center(true, again)
        }
        val low = looking()
        if (!level.isNaN()) liftDeg = Math.toDegrees((level - low).toDouble()).toFloat()
        if (raiseRequested) {
            raiseRequested = false
            if (!level.isNaN()) { level = low; center(false, false) }
        } else if (!level.isNaN() && Prefs.screenHeight != usedHeight) center(false, false)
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

    /** Con la bussola attiva l'errore attorno alla verticale lo misura lei: agli altri, che lì indovinano, si toglie quella parte. */
    private fun flat(e: FloatArray) {
        if (!north.on) return
        filter.q.toMatrix(mr)
        val k = e[0] * mr[6] + e[1] * mr[7] + e[2] * mr[8]
        for (i in 0..2) e[i] -= k * mr[6 + i]
    }

    private fun askNorth(wx: Float, wy: Float, wz: Float, ax: Float, ay: Float, az: Float, dt: Float, t: Long) {
        filter.q.toMatrix(mr)
        now3[0] = wx; now3[1] = wy; now3[2] = wz
        acc3[0] = ax; acc3[1] = ay; acc3[2] = az
        val e = north.add(t, now3, acc3, if (fieldNew) field else null, mr)
        fieldNew = false
        if (e != 0f) for (i in 0..2) bias[i] += e * mr[6 + i]
        if (north.turn != 0f) filter.turn(north.turn * dt)
    }

    private var lastCenter = 0L

    /** Piano verticale degli occhiali: la direzione [mount] «destra» e, ad essa perpendicolari, la Y e la Z del sensore. */
    private fun side(k: Int): FloatArray {
        val r = floatArrayOf(mount[0], mount[1], mount[2])
        val y = Vec3.normalized(FloatArray(3) { (if (it == 1) 1f else 0f) - r[1] * r[it] })
        if (k == 1) return y
        val d = r[2]
        val z = FloatArray(3) { (if (it == 2) 1f else 0f) - d * r[it] }
        val c = z[0] * y[0] + z[1] * y[1] + z[2] * y[2]
        return Vec3.normalized(FloatArray(3) { z[it] - c * y[it] })
    }

    /** Verso del «guardare in basso» attorno alla destra degli occhiali: cambia se gli assi sono invertiti. */
    private fun down(z: FloatArray) = if (mount[6] * z[0] + mount[7] * z[1] + mount[8] * z[2] < 0f) -1f else 1f

    /** Quanto si guarda in basso adesso, rad rispetto agli occhiali. */
    private fun looking(): Float {
        filter.q.toMatrix(mr)
        val y = side(1); val z = side(2)
        fun dot(a: FloatArray) = a[0] * mr[6] + a[1] * mr[7] + a[2] * mr[8]
        return down(z) * kotlin.math.atan2(dot(z), dot(y))
    }

    /**
     * Mette il centro degli schermi. [turn] = anche destra e sinistra (ricentro), se no solo l'altezza.
     * L'orizzonte è sempre quello della gravità. L'altezza è quella dello sguardo, ma non scende se si guarda solo un po' più in basso di prima: facendo la V si guarda la mano, premendo
     * il menu si guarda sotto, e il centro finiva 5-6 gradi più giù (2026-12-30). Chi vuole proprio scendere ricentra due volte di fila ([again]).
     */
    private fun center(turn: Boolean, again: Boolean) {
        val low = looking()
        if (turn && (again || level.isNaN() || low - level !in LOW_MIN..LOW_MAX)) level = low
        usedHeight = Prefs.screenHeight
        val y = side(1); val z = side(2)
        val el = down(z) * (level - Math.toRadians(usedHeight.toDouble()).toFloat())
        val c = kotlin.math.cos(el); val s = kotlin.math.sin(el)
        val u = FloatArray(3) { c * y[it] + s * z[it] }
        upBody = u
        rebuildMount(recenterAfter = false)
        val back = floatArrayOf(mount[6], mount[7], mount[8])
        val k = back[0] * u[0] + back[1] * u[1] + back[2] * u[2]
        val b = Vec3.normalized(FloatArray(3) { back[it] - k * u[it] })
        if (turn || heading == null) {
            filter.q.toMatrix(mr)
            val x0 = mr[0] * back[0] + mr[1] * back[1] + mr[2] * back[2]
            val y0 = mr[3] * back[0] + mr[4] * back[1] + mr[5] * back[2]
            val n = sqrt(x0 * x0 + y0 * y0)
            if (n < 0.2f) { ref = levelRef(filter.q, mount); heading = null; return } // si guarda quasi in verticale
            heading = floatArrayOf(x0 / n, y0 / n, 0f)
        }
        val h = heading ?: return
        val side = floatArrayOf(-h[1], h[0], 0f) // verticale × direzione
        val d = Vec3.cross(u, b)
        val m = FloatArray(9)
        for (j in 0..2) {
            m[j] = h[0] * b[j] + side[0] * d[j]
            m[3 + j] = h[1] * b[j] + side[1] * d[j]
            m[6 + j] = u[j]
        }
        ref = Quat.fromMatrix(m)
    }

    /** Rotazione regolare solo attorno alla verticale: è il giroscopio, vedi [YawDrift]. */
    private fun stopDrift(around: Float, wx: Float, wy: Float, wz: Float, dt: Float, t: Long) {
        filter.q.toMatrix(mr)
        val deg = Math.toDegrees(1.0).toFloat()
        val e = drift.add(around, wx * deg - around * mr[6], wy * deg - around * mr[7], wz * deg - around * mr[8], dt)
        if (e != 0f && !north.on) {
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
        private const val LOW_MIN = 0.026f // 1,5 gradi
        private const val LOW_MAX = 0.26f // 15: di più è un'altra posizione, per esempio sdraiati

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
