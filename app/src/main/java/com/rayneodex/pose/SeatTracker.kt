package com.rayneodex.pose

import com.rayneodex.math.OneEuro
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 6DoF da seduti: di quanto si è spostata la testa rispetto al ricentro, vista dalla camera frontale del telefono.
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
    fun sample(rot: FloatArray, ix: Float, iy: Float, depth: Float, t: Long, neck: FloatArray) {
        if (depth !in 0.12f..1.5f || (lastT != 0L && t <= lastT)) return
        // la camera guarda come lo schermo (+Z); la sua destra è la sinistra del telefono
        val dx = -ix * depth
        val dy = -iy * depth + LEVER
        val x = rot[0] * dx + rot[1] * dy + rot[2] * depth
        val y = rot[3] * dx + rot[4] * dy + rot[5] * depth
        val z = rot[6] * dx + rot[7] * dy + rot[8] * depth

        val again = lastT == 0L || t - lastT > LOST_NS
        val dt = if (lastT == 0L) 0.033f else ((t - lastT) / 1e9f).coerceIn(0.005f, 0.2f)
        lastT = t
        if (wantRef || !hasRef) {
            heading = forward(rot)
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

    private fun resetFilters() {
        fx.reset(); fy.reset(); fz.reset()
    }

    private fun toAxes(x: Float, y: Float, z: Float, neck: FloatArray) {
        val (fwx, fwy) = heading
        raw[0] = x * fwy - y * fwx - neck[0] // destra = avanti × su
        raw[1] = z - neck[1]
        raw[2] = -(x * fwx + y * fwy) - neck[2]
    }

    /** Dove punta il telefono, in orizzontale: il lato alto o il dorso, quello meno inclinato (come il mouse aereo). */
    private fun forward(r: FloatArray): FloatArray {
        val a = r[1] * r[1] + r[4] * r[4]
        val b = r[2] * r[2] + r[5] * r[5]
        val x = if (a >= b) r[1] else -r[2]
        val y = if (a >= b) r[4] else -r[5]
        val l = sqrt(x * x + y * y)
        return if (l < 0.05f) heading else floatArrayOf(x / l, y / l)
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
