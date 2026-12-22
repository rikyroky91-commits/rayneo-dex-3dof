package com.rayneodex.pose

import com.rayneodex.hands.CameraSpot
import com.rayneodex.hands.PhoneTurn
import com.rayneodex.math.OneEuro
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 6DoF da seduti: di quanto si è spostata la testa rispetto al ricentro, vista dalla camera del telefono (frontale o posteriore).
 * La camera dice dov'è il viso rispetto al telefono; i sensori del telefono tolgono la sua rotazione. Lo spostamento
 * della mano invece non si può distinguere: si riduce contando la distanza dal polso, attorno a cui il telefono gira, e
 * mentre il telefono si muove lo schermo resta dov'è. Se si resta lontani dal centro per un po' gli schermi tornano piano
 * davanti: senza, un urto al telefono li lasciava spostati di 20-30 cm per sempre (2026-12-22).
 *
 * Solo conti, niente Android. Assi in uscita come [PositionSource]: X destra, Y alto, Z dietro, in metri.
 */
class SeatTracker {
    private val fx = OneEuro(minCutoff = 0.7f, beta = 3f)
    private val fy = OneEuro(minCutoff = 0.7f, beta = 3f)
    private val fz = OneEuro(minCutoff = 0.4f, beta = 2f)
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
    /** Il ricentro è la media di più immagini: una sola sbaglia anche di 10 cm. */
    private var refN = 0
    private val refSum = FloatArray(3)
    private val lastRot = FloatArray(9)
    private var movedAt = 0L
    /** Ultima volta vicino al centro. */
    private var restAt = 0L
    /** La mano copriva il viso: alla ripresa si recupera piano la differenza [fade]. */
    private var held = false
    private val fade = FloatArray(3)

    @Synchronized
    fun recenter() {
        wantRef = true
        still.fill(0f) // anche se in questo momento il viso non si vede
    }

    /** Il viso lo misura un altro riconoscimento: gli schermi restano dove sono, cambia il punto di partenza. */
    @Synchronized
    fun rebase() {
        moveRef = true
    }
    private var moveRef = false

    /** Telefono in mano: come si muovono testa (assi degli schermi) e telefono (mondo). Nullo = telefono fermo su un supporto. */
    class InHand(val head: Motion, val phone: Motion)
    @Volatile var inHand: InHand? = null
    private val split = HandSplit()
    private val apart = FloatArray(3)
    private val none = FloatArray(3)
    private val w = FloatArray(3)

    /** Telefono e schermi: il viso si misura dal sensore del telefono, che sta al centro, e chi si è mosso lo dice [HandSplit]. */
    private fun sampleInHand(m: InHand, rot: FloatArray, t: Long, neck: FloatArray) {
        val again = lastT == 0L || t - lastT > LOST_NS
        val dt = if (lastT == 0L) 0.033f else ((t - lastT) / 1e9f).coerceIn(0.005f, 0.2f)
        lastT = t
        val dx = seen[0]
        val dy = seen[1] + CENTRE
        val dz = seen[2]
        val first = wantRef || !hasRef
        if (first) heading = PhoneTurn.forward(rot, spot) ?: heading
        toAxes(rot[0] * dx + rot[1] * dy + rot[2] * dz, rot[3] * dx + rot[4] * dy + rot[5] * dz, rot[6] * dx + rot[7] * dy + rot[8] * dz, none)
        raw.copyInto(apart)
        if (first) {
            wantRef = false; hasRef = true; held = false
            refN = REF_FRAMES
            resetFilters()
            still.fill(0f); fade.fill(0f)
            restAt = t
            split.start(neck, apart, t)
            return
        }
        if (again || moveRef) {
            // perso e ritrovato: non si sa chi si è mosso intanto, e gli schermi restano dove sono
            moveRef = false
            for (i in 0..2) raw[i] = still[i] + neck[i]
            split.start(raw, apart, t)
            resetFilters()
            return
        }
        split.face(apart, t, { at, out -> m.head.at(at, out) }) { at, out ->
            m.phone.at(at, w)
            out[0] = w[0] * heading[1] - w[1] * heading[0]
            out[1] = w[2]
            out[2] = -(w[0] * heading[0] + w[1] * heading[1])
        }
        for (i in 0..2) raw[i] = split.head[i] - neck[i]
        settle(t, dt) { i, back -> split.shift(i, -back) }
    }

    @Synchronized
    fun reset() {
        split.reset()
        hasRef = false; wantRef = true; lastT = 0L; strange = 0; weight = 0f; lastOut = 0L
        shown.fill(0f); still.fill(0f)
    }

    /** Il viso c'è ma non ci si può fidare (la mano ci passa davanti): lo schermo resta dov'è. */
    @Synchronized
    fun hold(t: Long) {
        if (!hasRef || refN < REF_FRAMES || t <= lastT) return
        lastT = t
        held = true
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
        inHand?.let {
            spot = if (front) CameraSpot.FRONT else CameraSpot.REAR
            return sampleInHand(it, rot, t, neck)
        }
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
            refN = 0
            refSum.fill(0f)
            resetFilters()
            still.fill(0f)
            fade.fill(0f)
            held = false
            restAt = t
            rot.copyInto(lastRot)
        }
        if (refN < REF_FRAMES) {
            toAxes(x, y, z, neck)
            refN++
            for (i in 0..2) { refSum[i] += raw[i]; ref[i] = refSum[i] / refN }
            return
        }
        toAxes(x, y, z, neck)
        for (i in 0..2) raw[i] -= ref[i]
        if (moveRef) {
            moveRef = false
            held = false
            for (i in 0..2) { ref[i] += raw[i] - still[i]; raw[i] = still[i] }
            fade.fill(0f)
            resetFilters()
        }
        if (again) held = true // ritrovato: ci si arriva piano
        if (held) {
            held = false
            for (i in 0..2) fade[i] = still[i] - raw[i]
            if (sqrt((0..2).sumOf { (fade[it] * fade[it]).toDouble() }) > JUMP) {
                for (i in 0..2) ref[i] -= fade[i]
                for (i in 0..2) raw[i] = still[i]
                fade.fill(0f)
            }
            resetFilters()
        }
        val left = kotlin.math.exp(-dt / FADE_S)
        for (i in 0..2) { raw[i] += fade[i]; fade[i] *= left }
        if (turned(rot) / dt > MOVING) movedAt = t
        if (movedAt != 0L && t - movedAt < 300_000_000L) {
            for (i in 0..2) { ref[i] += raw[i] - still[i]; raw[i] = still[i] }
            resetFilters()
        }
        val jump = sqrt((0..2).sumOf { ((raw[it] - still[it]) * (raw[it] - still[it])).toDouble() })
        if (jump > JUMP) {
            // un altro viso, o il telefono spostato di colpo: se insiste si riparte da lì senza far saltare lo schermo
            if (++strange < 6) return
            for (i in 0..2) ref[i] += raw[i] - still[i]
            for (i in 0..2) raw[i] = still[i]
            resetFilters()
        } else if (again) resetFilters()
        strange = 0
        settle(t, dt) { i, back -> ref[i] += back }
    }

    /** Da [raw] a [still]: toglie il tremolio e, se si resta lontani dal centro, riporta piano gli schermi davanti. */
    private inline fun settle(t: Long, dt: Float, moveCentre: (Int, Float) -> Unit) {
        val v = floatArrayOf(fx.filter(raw[0], dt), fy.filter(raw[1], dt), fz.filter(raw[2], dt))
        // tremolio della misura: sotto pochi mm lo schermo non si muove; a testa ferma ci vuole uno spostamento vero
        dead += ((if (calm) DEAD_CALM else DEAD) - dead) * (dt / 0.5f).coerceAtMost(1f)
        for (i in 0..2) {
            val d = v[i] - still[i]
            val band = if (i == 2) dead * 2 else dead
            if (abs(d) > band) still[i] = v[i] - if (d > 0) band else -band
        }
        if (sqrt((0..2).sumOf { (still[it] * still[it]).toDouble() }) < 0.05) restAt = t
        else if (t - restAt > SETTLED_NS && !calm) {
            for (i in 0..2) {
                val back = still[i] * dt / BACK_S
                moveCentre(i, back); still[i] -= back
            }
        }
    }

    /** Gradi di cui ha girato il telefono dall'immagine di prima. */
    private fun turned(rot: FloatArray): Float {
        var trace = 0f
        for (i in 0..8) trace += rot[i] * lastRot[i]
        rot.copyInto(lastRot)
        return Math.toDegrees(kotlin.math.acos(((trace - 1) / 2).coerceIn(-1f, 1f).toDouble())).toFloat()
    }

    /** Testa ferma ([StillHold]): lo schermo non si muove, e il ritorno al centro aspetta un movimento che lo nasconda. */
    @Volatile var calm = false
    private var dead = DEAD

    /** Spostamento attuale in cm, per il registro. */
    @Synchronized
    fun text() = still.joinToString(" ") { "%.0f".format(it * 100) } +
        if (inHand == null) "" else ", telefono in mano " + split.phone.joinToString(" ") { "%.0f".format(it * 100) }

    private fun resetFilters() {
        fx.reset(); fy.reset(); fz.reset()
    }

    private fun toAxes(x: Float, y: Float, z: Float, neck: FloatArray) {
        val (fwx, fwy) = heading
        raw[0] = x * fwy - y * fwx - neck[0] // destra = avanti × su
        raw[1] = z - neck[1]
        raw[2] = -(x * fwx + y * fwy) - neck[2]
    }

    /**
     * Spostamento da applicare adesso. Falso = niente da aggiungere. Perso il viso si resta dov'era: tornare al centro ogni volta faceva
     * scivolare gli schermi anche a testa ferma. Se non lo si ritrova si torna piano, e solo mentre la testa si muove.
     */
    @Synchronized
    fun offset(now: Long, out: FloatArray): Boolean {
        val dt = if (lastOut == 0L) 0f else ((now - lastOut) / 1e9f).coerceIn(0f, 0.1f)
        lastOut = now
        val live = hasRef && lastT != 0L && now - lastT < LOST_NS
        if (hasRef) weight = (weight + dt / 0.5f).coerceAtMost(1f)
        if (hasRef && !live && now - lastT > GONE_NS && !calm) for (i in 0..2) still[i] *= 1 - dt / BACK_S
        val k = (dt / 0.05f).coerceAtMost(1f) // la camera va a 30 al secondo, gli occhiali a 60
        for (i in 0..2) {
            shown[i] += k * (still[i] - shown[i])
            out[i] = shown[i] * weight
        }
        return weight > 0f
    }

    private companion object {
        const val LEVER = 0.12f // dalla camera al polso
        const val CENTRE = 0.065f // dalla camera al sensore, al centro del telefono
        const val LOST_NS = 500_000_000L
        const val GONE_NS = 20_000_000_000L
        const val JUMP = 0.25f
        const val REF_FRAMES = 12
        const val MOVING = 20f // gradi al secondo
        const val SETTLED_NS = 12_000_000_000L
        const val BACK_S = 12f
        const val FADE_S = 0.7f
        const val DEAD = 0.004f
        /** A testa ferma. Per la distanza vale il doppio: viene dalla larghezza del viso, più incerta. */
        const val DEAD_CALM = 0.012f
    }
}
