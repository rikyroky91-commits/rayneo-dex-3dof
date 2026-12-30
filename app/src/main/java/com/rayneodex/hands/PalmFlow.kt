package com.rayneodex.hands

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

/**
 * Dove sta il palmo, immagine per immagine: di quanto si è spostato lo dicono i pixel ([PointEye]), dov'è davvero lo dice MediaPipe, che arriva dopo e
 * tira piano ([TAU]). MediaPipe da sola balla di 1,5-3,4 mm a lettura, e le due reti a turno non sono d'accordo fra loro: qui quegli errori si mediano senza
 * aspettare. Si seguono solo palmo e nocche: le dita, pizzicando, vanno per conto loro.
 *
 * Coordinate: punti dell'immagine come esce dalla camera, non girata. Solo conti, niente Android.
 */
class PalmFlow(private val eye: PointEye) {
    /** Il palmo è agganciato: [x] e [y] valgono. */
    var live = false
        private set
    var x = 0f
        private set
    var y = 0f
        private set
    /** Punti seguiti nell'ultima immagine. */
    var points = 0
        private set
    /** Immagini in cui il flusso si è perso, e volte in cui era finito lontano da MediaPipe. */
    var lost = 0
        private set
    var jumps = 0
        private set

    private val pts = FloatArray(2 * MAX)
    private val was = FloatArray(2 * MAX)
    private val ok = ByteArray(MAX)
    private var n = 0
    private var stepX = 0f
    private var stepY = 0f
    private var stepNs = 0L
    private var last = 0L
    private var read = 0L
    private var blind = false
    private var away = 0

    // strada fatta fino a ogni immagine: la risposta di MediaPipe riguarda un'immagine di 2-4 scatti fa
    private val pastT = LongArray(PAST)
    private val pastX = FloatArray(PAST)
    private val pastY = FloatArray(PAST)
    private var past = 0
    private var wayX = 0f
    private var wayY = 0f

    fun reset() {
        live = false
        n = 0; points = 0
        past = 0
        wayX = 0f; wayY = 0f; stepX = 0f; stepY = 0f; stepNs = 0L
        last = 0L; read = 0L
        blind = false
        away = 0
    }

    /** Immagine nuova, scattata a [t]. Vero = si sa di quanto si è spostato il palmo. */
    fun image(t: Long, luma: ByteArray, stride: Int): Boolean {
        val dt = if (last == 0L) 0L else t - last
        if (last != 0L && dt <= 0L) return false
        if (dt > 250_000_000L || (live && t - read > 400_000_000L)) reset()
        eye.feed(luma, stride)
        last = t
        var moved = false
        if (live && n >= FEW) {
            // si parte da dove la mano sarebbe continuando così
            val k = if (stepNs > 0L) (dt.toFloat() / stepNs).coerceAtMost(3f) else 0f
            pts.copyInto(was, 0, 0, 2 * n)
            eye.track(pts, n, stepX * k, stepY * k, ok)
            moved = motion()
            if (moved) {
                stepNs = dt
                x += stepX; y += stepY
                wayX += stepX; wayY += stepY
            }
        }
        if (live && !moved) {
            lost++
            blind = true
            n = 0; stepX = 0f; stepY = 0f; stepNs = 0L
        }
        points = n
        if (past == PAST) {
            pastT.copyInto(pastT, 0, 1); pastX.copyInto(pastX, 0, 1); pastY.copyInto(pastY, 0, 1)
            past--
        }
        pastT[past] = t; pastX[past] = wayX; pastY[past] = wayY
        past++
        return moved
    }

    /**
     * Spostamento del palmo dai punti ritrovati: traslazione, giro e grandezza insieme (a rotare il polso le nocche fanno strade diverse), rifatti due volte
     * lasciando fuori chi non è d'accordo. Restano in [pts] solo i punti buoni.
     */
    private fun motion(): Boolean {
        var m = 0
        for (i in 0 until n) if (ok[i].toInt() == 1) {
            for (a in 0..1) { pts[2 * m + a] = pts[2 * i + a]; was[2 * m + a] = was[2 * i + a] }
            m++
        }
        if (m < FEW) return false
        val dx = FloatArray(m) { pts[2 * it] - was[2 * it] }
        val dy = FloatArray(m) { pts[2 * it + 1] - was[2 * it + 1] }
        var tx = median(dx); var ty = median(dy)
        var a = 0f; var b = 0f
        var limit = (0.12f * hypot(tx, ty)).coerceAtLeast(1.5f) * 2
        val inside = BooleanArray(m)
        repeat(3) { round ->
            var c = 0
            for (i in 0 until m) {
                val rx = was[2 * i] - x; val ry = was[2 * i + 1] - y
                inside[i] = hypot(dx[i] - (tx + a * rx - b * ry), dy[i] - (ty + b * rx + a * ry)) < limit
                if (inside[i]) c++
            }
            if (c < FEW || c * 5 < m * 2) return false
            // minimi quadrati: d = t + (a, b) * r, con r misurato dal centro dei punti
            var mx = 0f; var my = 0f; var ux = 0f; var uy = 0f
            for (i in 0 until m) if (inside[i]) { mx += was[2 * i] - x; my += was[2 * i + 1] - y; ux += dx[i]; uy += dy[i] }
            mx /= c; my /= c; ux /= c; uy /= c
            var s = 0f; var p = 0f; var q = 0f
            for (i in 0 until m) if (inside[i]) {
                val rx = was[2 * i] - x - mx; val ry = was[2 * i + 1] - y - my
                s += rx * rx + ry * ry
                p += rx * (dx[i] - ux) + ry * (dy[i] - uy)
                q += rx * (dy[i] - uy) - ry * (dx[i] - ux)
            }
            // pochi punti raccolti in un angolo: giro e grandezza sarebbero inventati
            val sure = s / (s + 2_000f)
            a = if (s > 0f) (p / s * sure).coerceIn(-0.2f, 0.2f) else 0f
            b = if (s > 0f) (q / s * sure).coerceIn(-0.3f, 0.3f) else 0f
            tx = ux - (a * mx - b * my)
            ty = uy - (b * mx + a * my)
            if (round == 0) limit /= 2
        }
        stepX = tx; stepY = ty
        n = 0
        for (i in 0 until m) if (inside[i]) { pts[2 * n] = pts[2 * i]; pts[2 * n + 1] = pts[2 * i + 1]; n++ }
        return true
    }

    /** Lettura di MediaPipe per l'immagine scattata a [t]: [hand] = 21 punti (x, y). */
    fun landmarks(t: Long, hand: FloatArray) {
        if (t <= read || past == 0) return
        var i = past - 1
        while (i > 0 && abs(pastT[i - 1] - t) <= abs(pastT[i] - t)) i--
        if (abs(pastT[i] - t) > 40_000_000L) return
        val goneX = wayX - pastX[i]; val goneY = wayY - pastY[i]
        val kx = (hand[10] + hand[18] + hand[26] + hand[34]) / 4 + goneX
        val ky = (hand[11] + hand[19] + hand[27] + hand[35]) / 4 + goneY
        val palm = hypot(hand[18] - hand[0], hand[19] - hand[1])
        if (!live) {
            live = true
            x = kx; y = ky
        } else {
            val ex = kx - x; val ey = ky - y
            // un errore grande può essere una lettura sbagliata sola: ci si sposta alla terza di fila
            away = if (hypot(ex, ey) > 0.25f * palm) away + 1 else 0
            val dt = ((t - read) / 1e9f).coerceIn(0f, 0.2f)
            val k = when {
                away >= 3 -> { jumps++; away = 0; n = 0; 1f }
                blind -> 0.6f
                away > 0 -> 0f
                else -> 1f - exp(-dt / TAU)
            }
            x += k * ex; y += k * ey
        }
        blind = false
        read = t
        // palmo e nocche, appena più stretti: sul contorno i punti si attaccano allo sfondo
        val poly = FloatArray(2 * RIM.size)
        var cx = 0f; var cy = 0f
        for (j in RIM) { cx += hand[2 * j] / RIM.size; cy += hand[2 * j + 1] / RIM.size }
        for ((j, k) in RIM.withIndex()) {
            poly[2 * j] = cx + (hand[2 * k] - cx) * 0.95f + goneX
            poly[2 * j + 1] = cy + (hand[2 * k + 1] - cy) * 0.95f + goneY
        }
        var m = 0
        for (j in 0 until n) if (within(poly, pts[2 * j], pts[2 * j + 1])) { pts[2 * m] = pts[2 * j]; pts[2 * m + 1] = pts[2 * j + 1]; m++ }
        n = m
        if (n < MAX * 3 / 4) {
            val fresh = FloatArray(2 * (MAX - n))
            val got = eye.pick(poly, RIM.size, pts, n, (palm / 9).coerceIn(5f, 20f), fresh, MAX - n)
            fresh.copyInto(pts, 2 * n, 0, 2 * got)
            n += got
        }
        points = n
    }

    private fun within(p: FloatArray, x: Float, y: Float): Boolean {
        var into = false
        var j = p.size / 2 - 1
        for (i in 0 until p.size / 2) {
            if ((p[2 * i + 1] > y) != (p[2 * j + 1] > y) && x < (p[2 * j] - p[2 * i]) * (y - p[2 * i + 1]) / (p[2 * j + 1] - p[2 * i + 1]) + p[2 * i]) into = !into
            j = i
        }
        return into
    }

    private fun median(v: FloatArray) = v.sortedArray().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }

    private companion object {
        const val MAX = 32
        const val FEW = 5
        const val PAST = 32
        /** In quanti secondi MediaPipe corregge due terzi di uno scostamento. */
        const val TAU = 0.35f
        /** Polso, base del pollice, nocche. */
        val RIM = intArrayOf(0, 1, 5, 9, 13, 17)
    }
}
