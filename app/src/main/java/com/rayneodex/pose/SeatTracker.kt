package com.rayneodex.pose

import com.rayneodex.hands.CameraSpot
import com.rayneodex.hands.PhoneTurn
import com.rayneodex.math.OneEuro
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 6DoF da seduti: di quanto si è spostata la testa rispetto al ricentro, vista dalla camera del telefono (frontale o posteriore).
 * La camera dice dov'è il viso rispetto al telefono; i sensori del telefono tolgono la sua rotazione. Lo spostamento
 * della mano invece non si può distinguere: si riduce contando la distanza dal polso, attorno a cui il telefono gira.
 *
 * Solo conti, niente Android. Assi in uscita come [PositionSource]: X destra, Y alto, Z dietro, in metri.
 */
class SeatTracker {
    private val fx = OneEuro(minCutoff = 1f, beta = 4f)
    private val fy = OneEuro(minCutoff = 1f, beta = 4f)
    private val fz = OneEuro(minCutoff = 0.7f, beta = 3f)
    private val ref = FloatArray(3)
    private val still = FloatArray(3)
    private val shown = FloatArray(3)
    private val raw = FloatArray(3)
    private var heading = floatArrayOf(0f, 1f)
    private val seen = FloatArray(3)
    private var sideways = false
    private var spot = CameraSpot.FRONT
    private var hasRef = false
    private var wantRef = true
    private var lastT = 0L
    private var strange = 0
    private var weight = 0f
    private var lastOut = 0L

    @Synchronized
    fun recenter() {
        wantRef = true
    }

    @Synchronized
    fun reset() {
        hasRef = false; wantRef = true; lastT = 0L; strange = 0; weight = 0f; lastOut = 0L
        shown.fill(0f); still.fill(0f)
    }

    /**
     * Un viso visto all'istante [t]. [rot] = telefono → mondo (3x3 a righe, Z verso l'alto), [ix],[iy] = direzione del viso
     * nell'immagine raddrizzata (destra e giù, in frazioni della distanza), [depth] = distanza in metri,
     * [neck] = spostamento già previsto dal modello del collo in quell'istante, da non contare due volte.
     */
    @Synchronized
    fun sample(rot: FloatArray, ix: Float, iy: Float, depth: Float, t: Long, neck: FloatArray, front: Boolean = true) {
        if (depth !in 0.12f..1.5f || (lastT != 0L && t <= lastT)) return
        PhoneTurn.toDevice(ix, iy, depth, 0, front, seen)
        // in orizzontale il polso non sta sotto alla camera: si conta la camera stessa
        val side = abs(rot[6]) > abs(rot[7]) + if (sideways) -0.3f else 0.3f
        if (side != sideways) {
            sideways = side
            wantRef = true
        }
        spot = if (front) CameraSpot.FRONT else CameraSpot.REAR
        val dx = seen[0]
        val dy = seen[1] + if (side) 0f else LEVER
        val dz = seen[2]
        val x = rot[0] * dx + rot[1] * dy + rot[2] * dz
        val y = rot[3] * dx + rot[4] * dy + rot[5] * dz
        val z = rot[6] * dx + rot[7] * dy + rot[8] * dz

        val again = lastT == 0L || t - lastT > LOST_NS
        val dt = if (lastT == 0L) 0.033f else ((t - lastT) / 1e9f).coerceIn(0.005f, 0.2f)
        lastT = t
        if (wantRef || !hasRef) {
            heading = PhoneTurn.forward(rot, spot) ?: heading
            wantRef = false
            hasRef = true
            strange = 0
            toAxes(x, y, z, neck)
            raw.copyInto(ref)
            resetFilters()
            still.fill(0f)
            return
        }
        toAxes(x, y, z, neck)
        for (i in 0..2) raw[i] -= ref[i]
        val jump = sqrt((0..2).sumOf { ((raw[it] - still[it]) * (raw[it] - still[it])).toDouble() })
        if (jump > JUMP) {
            // un altro viso, o il telefono spostato di colpo: se insiste si riparte da lì senza far saltare lo schermo
            if (++strange < 6) return
            for (i in 0..2) ref[i] += raw[i] - still[i]
            for (i in 0..2) raw[i] = still[i]
            resetFilters()
        } else if (again) resetFilters()
        strange = 0
        val v = floatArrayOf(fx.filter(raw[0], dt), fy.filter(raw[1], dt), fz.filter(raw[2], dt))
        // tremolio della misura: sotto pochi mm lo schermo non si muove
        for (i in 0..2) {
            val d = v[i] - still[i]
            val dead = if (i == 2) DEAD_Z else DEAD
            if (abs(d) > dead) still[i] = v[i] - if (d > 0) dead else -dead
        }
    }

    /** Spostamento attuale in cm, per il registro. */
    @Synchronized
    fun text() = still.joinToString(" ") { "%.0f".format(it * 100) }

    private fun resetFilters() {
        fx.reset(); fy.reset(); fz.reset()
    }

    private fun toAxes(x: Float, y: Float, z: Float, neck: FloatArray) {
        val (fwx, fwy) = heading
        raw[0] = x * fwy - y * fwx - neck[0] // destra = avanti × su
        raw[1] = z - neck[1]
        raw[2] = -(x * fwx + y * fwy) - neck[2]
    }

    /** Spostamento da applicare adesso. Perso il viso torna a zero piano, senza scatti. Falso = niente da aggiungere. */
    @Synchronized
    fun offset(now: Long, out: FloatArray): Boolean {
        val dt = if (lastOut == 0L) 0f else ((now - lastOut) / 1e9f).coerceIn(0f, 0.1f)
        lastOut = now
        val live = hasRef && lastT != 0L && now - lastT < LOST_NS
        weight = (weight + if (live) dt / 0.5f else -dt / 1.5f).coerceIn(0f, 1f)
        val k = (dt / 0.05f).coerceAtMost(1f) // la camera va a 30 al secondo, gli occhiali a 60
        for (i in 0..2) {
            shown[i] += k * (still[i] - shown[i])
            out[i] = shown[i] * weight
        }
        return weight > 0f
    }

    private companion object {
        const val LEVER = 0.12f // dalla camera al polso
        const val LOST_NS = 500_000_000L
        const val JUMP = 0.25f
        const val DEAD = 0.004f
        const val DEAD_Z = 0.008f // la distanza viene dalla larghezza del viso: più incerta
    }
}
