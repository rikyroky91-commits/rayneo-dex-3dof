package com.rayneodex.hands

import kotlin.math.hypot

/**
 * Da puntatore + pizzico a un dito sullo schermo. Chiudendo le dita la punta si sposta: il tocco parte da dove si mirava
 * un attimo prima, e finché ci si muove poco resta fermo, così un tocco è un tocco e non un piccolo trascinamento.
 * Misure in pixel dello schermo. Solo conti.
 */
class PinchTouch(slop: Float = 14f, private val backNs: Long = 110_000_000L) {
    /** Di quanto ci si deve spostare perché diventi un trascinamento. */
    var slop = slop
    /** Per tanto così, appena chiuse le dita, la mano si assesta: conta solo uno spostamento netto ([WIDE]). Dopo, la soglia può essere piccola. */
    var settleNs = 0L
    /** Appena chiuse le dita, quanto deve spostarsi per essere subito un trascinamento. */
    var wide = WIDE
    private var downAt = 0L
    private var nearX = 0f
    private var nearY = 0f
    private var near = false
    private val ht = LongArray(160)
    private val hx = FloatArray(160)
    private val hy = FloatArray(160)
    private var n = 0
    private var startX = 0f
    private var startY = 0f
    private var fromX = 0f
    private var fromY = 0f
    /** Si sta trascinando. */
    var moved = false
        private set
    var down = false
        private set
    var x = 0f
        private set
    var y = 0f
        private set

    /** Mano che punta, dita aperte. */
    fun hover(px: Float, py: Float, t: Long) {
        x = px; y = py
        // mirando con la testa arriva anche a ogni fotogramma: la memoria deve bastare per mezzo secondo
        if (n > 0 && t - ht[(n - 1) % ht.size] in 0 until 6_000_000L) return
        val i = n++ % ht.size
        ht[i] = t; hx[i] = px; hy[i] = py
    }

    /** Dove si mirava un attimo prima di [t]: cominciando un gesto la punta si sposta. */
    fun aimed(t: Long, out: FloatArray) {
        val i = before(t)
        out[0] = if (i < 0) x else hx[i]
        out[1] = if (i < 0) y else hy[i]
    }

    /** Dove il puntatore era fermo prima di [t]: aprendo le dita a V la mano si sposta anche di 15 gradi, e il clic destro andava altrove (2026-12-30). */
    fun calm(t: Long, out: FloatArray) {
        aimed(t, out)
        val k = minOf(n, ht.size)
        for (back in 0 until k) {
            val i = (n - 1 - back) % ht.size
            if (t - ht[i] < backNs) continue
            if (t - ht[i] > 900_000_000L) return
            var x0 = hx[i]; var x1 = x0; var y0 = hy[i]; var y1 = y0
            var span = 0L
            for (b in back until k) {
                val j = (n - 1 - b) % ht.size
                if (ht[i] - ht[j] > 150_000_000L) break
                span = ht[i] - ht[j]
                x0 = minOf(x0, hx[j]); x1 = maxOf(x1, hx[j]); y0 = minOf(y0, hy[j]); y1 = maxOf(y1, hy[j])
            }
            if (span >= 90_000_000L && hypot(x1 - x0, y1 - y0) < 30f) { out[0] = hx[i]; out[1] = hy[i]; return }
        }
    }

    private fun before(t: Long): Int {
        var best = -1
        for (i in 0 until minOf(n, ht.size)) if (t - ht[i] >= backNs && t - ht[i] < 500_000_000L && (best < 0 || ht[i] > ht[best])) best = i
        return best
    }

    /** Dita chiuse adesso; [px],[py] = punto tra le dita. */
    fun press(px: Float, py: Float, t: Long) {
        val best = before(t)
        startX = if (best < 0) x else hx[best]
        startY = if (best < 0) y else hy[best]
        if (n == 0) { startX = px; startY = py }
        fromX = px; fromY = py
        x = startX; y = startY
        moved = false
        down = true
    }

    /** Si tocca dove si mirava un attimo prima di [t] (dita che cominciano a chiudersi), qualunque cosa faccia la mano; [px],[py] = puntatore vero, [now] = adesso. */
    fun pressAt(px: Float, py: Float, t: Long, now: Long = t) {
        downAt = now
        near = false
        val i = before(t)
        startX = if (n == 0) px else if (i < 0) x else hx[i]
        startY = if (n == 0) py else if (i < 0) y else hy[i]
        fromX = px; fromY = py
        x = startX; y = startY
        moved = false
        down = true
    }

    /** Il tocco appena cominciato vale lì: si voleva quel pulsante ([AimMemory]). */
    fun retarget(px: Float, py: Float) {
        if (!down || moved) return
        startX = px; startY = py
        x = px; y = py
    }

    /** Trascinamento in su o in giù. */
    val vertical get() = moved && kotlin.math.abs(y - startY) > 1.5f * kotlin.math.abs(x - startX)
    /** Quanta strada ha fatto il dito. */
    val travel get() = if (moved) hypot(x - startX, y - startY) else 0f

    /** Vero se il dito si è spostato davvero. */
    fun drag(px: Float, py: Float, t: Long = Long.MAX_VALUE): Boolean {
        if (!moved && settleNs > 0L) {
            if (t - downAt < settleNs) {
                if (hypot(px - fromX, py - fromY) < wide) { nearX = px; nearY = py; near = true; return false }
            } else if (near) { fromX = nearX; fromY = nearY; near = false }
        }
        val dx = px - fromX
        val dy = py - fromY
        if (!moved) {
            if (hypot(dx, dy) < slop) return false
            moved = true
            // si riparte da qui: niente scatto pari alla soglia
            fromX = px; fromY = py
            return false
        }
        x = startX + dx
        y = startY + dy
        return true
    }

    fun release() {
        down = false
        n = 0
    }

    companion object {
        const val WIDE = 130f
    }
}
