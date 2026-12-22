package com.rayneodex.pose

import com.rayneodex.tr
import com.rayneodex.math.Vec3
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Ricava da tre movimenti della testa come è montato il sensore negli occhiali, senza indovinare i segni.
 *
 * Ingressi, tutti negli assi grezzi del sensore:
 * - [gravity]: accelerometro medio a testa ferma (solo la retta conta: il segno dell'accelerometro può essere qualsiasi);
 * - [yaw]: integrale del giroscopio (rad, già senza bias) al picco di "gira la testa a destra";
 * - [pitch]: idem per "guarda in alto";
 * - [roll]: idem per "inclina la testa verso la spalla destra".
 *
 * Convenzione della testa (come il renderer): x = destra, y = su, z = dietro. Con la regola della mano destra
 * girare a destra è una rotazione negativa attorno a +y, guardare in alto positiva attorno a +x, orecchio destro
 * verso la spalla negativa attorno a +z.
 *
 * Uscita: [Result.mount] (righe = destra, su, dietro negli assi del sensore; rotazione propria) e il segno del
 * giroscopio [Result.gyroSign], tali che mount · (segno · ω_grezzo) = ω nella testa. Il segno è quello che rende
 * coerente il giroscopio con l'accelerometro nel filtro: è deciso dal terzo movimento (rollio), perché con solo due
 * rotazioni le soluzioni "segno giusto" e "segno sbagliato con assi ruotati di 180°" sono indistinguibili.
 */
object AxisSolver {
    class Result(
        val mount: FloatArray,
        val gyroSign: Float,
        /** Ampiezza dei tre movimenti in gradi. */
        val yawDeg: Float,
        val pitchDeg: Float,
        val rollDeg: Float,
        /** Angolo tra l'asse del "gira a destra" e la verticale, in gradi (piccolo = testa dritta). */
        val yawTiltDeg: Float,
        /** Quanto ogni movimento è vicino al suo asse ideale (1 = perfetto, < 0,6 = movimento sbagliato). */
        val yawFit: Float,
        val pitchFit: Float,
        val rollFit: Float,
        /** Problemi trovati, in italiano; vuoto = tutto bene. */
        val problems: List<String>,
    ) {
        val ok get() = problems.isEmpty()
    }

    const val MIN_MOVE_DEG = 15f
    private const val RAD2DEG = 57.29578f

    fun solve(gravity: FloatArray, yaw: FloatArray, pitch: FloatArray, roll: FloatArray): Result {
        val problems = ArrayList<String>()
        val yawDeg = Vec3.length(yaw) * RAD2DEG
        val pitchDeg = Vec3.length(pitch) * RAD2DEG
        val rollDeg = Vec3.length(roll) * RAD2DEG
        if (yawDeg < MIN_MOVE_DEG) problems += "movimento «gira a destra» troppo piccolo (${yawDeg.toInt()}°)"
        if (pitchDeg < MIN_MOVE_DEG) problems += "movimento «guarda in alto» troppo piccolo (${pitchDeg.toInt()}°)"
        if (rollDeg < MIN_MOVE_DEG) problems += "movimento «inclina a destra» troppo piccolo (${rollDeg.toInt()}°)"
        if (Vec3.length(gravity) < 5f) problems += "accelerometro senza gravità (${Vec3.length(gravity)} m/s²)"

        // Segno +1: "su" = opposto all'asse del girare a destra, "destra" = asse del guardare in alto.
        // Il segno −1 capovolge su e destra ma lascia uguale "dietro" = destra × su: decide il rollio.
        val yawAxis = Vec3.normalized(yaw)
        val pitchAxis = Vec3.normalized(pitch)
        val rollAxis = Vec3.normalized(roll)
        val u1 = scale(yawAxis, -1f)
        val r1 = Vec3.normalized(sub(pitchAxis, scale(u1, Vec3.dot(pitchAxis, u1))))
        val back = Vec3.cross(r1, u1)
        val sign = if (Vec3.dot(rollAxis, back) <= 0f) 1f else -1f

        // "Su": la verticale misurata a riposo è più precisa dell'asse del collo; il verso lo dà il girare a destra.
        val uYaw = scale(yawAxis, -sign)
        val gLine = Vec3.normalized(gravity)
        val gDot = Vec3.dot(gLine, uYaw)
        val yawTiltDeg = acos(abs(gDot).coerceIn(0f, 1f)) * RAD2DEG
        val up = if (yawTiltDeg <= 35f) scale(gLine, if (gDot >= 0f) 1f else -1f) else uYaw
        if (yawTiltDeg > 35f) {
            problems += tr("girando la testa l'asse era inclinato di %d° rispetto alla verticale", "while turning your head the axis was tilted %d° from vertical").format(yawTiltDeg.toInt())
        }
        val pSigned = scale(pitchAxis, sign)
        val right = Vec3.normalized(sub(pSigned, scale(up, Vec3.dot(pSigned, up))))
        val backFinal = Vec3.cross(right, up)

        // Controlli: ogni movimento deve stare vicino al suo asse.
        val yawFit = -sign * Vec3.dot(yawAxis, up)
        val pitchFit = sign * Vec3.dot(pitchAxis, right)
        val rollFit = -sign * Vec3.dot(rollAxis, backFinal)
        if (yawFit < 0.6f) problems += tr("«gira a destra» non è una rotazione attorno alla verticale", "“turn right” is not a rotation around the vertical")
        if (pitchFit < 0.6f) problems += tr("«guarda in alto» non è una rotazione attorno all'asse orizzontale", "“look up” is not a rotation around the horizontal axis")
        if (rollFit < 0.6f) problems += tr("«inclina a destra» non è un'inclinazione verso la spalla", "“tilt right” is not a tilt towards the shoulder")

        val mount = floatArrayOf(
            right[0], right[1], right[2],
            up[0], up[1], up[2],
            backFinal[0], backFinal[1], backFinal[2],
        )
        return Result(mount, sign, yawDeg, pitchDeg, rollDeg, yawTiltDeg, yawFit, pitchFit, rollFit, problems)
    }

    private fun scale(v: FloatArray, s: Float) = floatArrayOf(v[0] * s, v[1] * s, v[2] * s)
    private fun sub(a: FloatArray, b: FloatArray) = floatArrayOf(a[0] - b[0], a[1] - b[1], a[2] - b[2])

    /** Accumula l'integrale del giroscopio e ne tiene il picco (l'utente gira e poi torna al centro). */
    class PeakIntegrator {
        val sum = FloatArray(3)
        val peak = FloatArray(3)
        var peakDeg = 0f
            private set

        fun reset() {
            sum.fill(0f); peak.fill(0f); peakDeg = 0f
        }

        /** ω in rad/s senza bias, dt in secondi. */
        fun add(wx: Float, wy: Float, wz: Float, dt: Float) {
            sum[0] += wx * dt; sum[1] += wy * dt; sum[2] += wz * dt
            val d = sqrt(sum[0] * sum[0] + sum[1] * sum[1] + sum[2] * sum[2]) * RAD2DEG
            if (d > peakDeg) {
                peakDeg = d
                sum.copyInto(peak)
            }
        }

        val currentDeg get() = sqrt(sum[0] * sum[0] + sum[1] * sum[1] + sum[2] * sum[2]) * RAD2DEG
    }
}
