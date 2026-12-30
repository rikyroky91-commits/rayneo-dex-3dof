package com.rayneodex.hands

import kotlin.math.hypot

/**
 * Il puntatore fra un'immagine e l'altra. La camera vede la mano 28 volte al secondo e con 60 ms di ritardo; qui si stima dov'è in qualunque momento, e la si
 * può chiedere 60, 90 o 120 volte al secondo («non puoi fare come Apple e prevedere da 30 a 90 posizioni?», 2026-12-29). Posizione e velocità si correggono a
 * ogni lettura; il disegno le insegue con una molla che si porta dietro la velocità, così a ogni lettura non riparte di scatto.
 *
 * Si anticipa poco ([LEAD]): a metà, come nella v0.1.142, la previsione ingrandiva ogni errore di lettura («troppi scatti»). Una previsione vale quanto le
 * letture da cui parte. [calm] = velocità sotto cui è tremito, in unità al secondo. [lead] e [pull] diversi solo in [FlowLab].
 *
 * L'aggancio alle icone passa a parte (ox, oy): entra ed esce piano, e non viene scambiato per velocità della mano.
 */
class HandFlow(private val calm: Float, private val lead: Float = LEAD, private val pull: Float = PULL) {
    private var sx = 0f
    private var sy = 0f
    private var vx = 0f
    private var vy = 0f
    private var x = 0f
    private var y = 0f
    private var ux = 0f
    private var uy = 0f
    private var offX = 0f
    private var offY = 0f
    private var ox = 0f
    private var oy = 0f
    private var last = 0L
    private var shown = 0L

    @Synchronized
    fun reset() { last = 0L; shown = 0L; vx = 0f; vy = 0f; ux = 0f; uy = 0f }

    /** Lettura scattata a [t]. [free] falso = il puntatore è tenuto fermo sul bersaglio: niente velocità da indovinare. [ax],[ay] = spostamento chiesto dall'aggancio. */
    @Synchronized
    fun push(t: Long, nx: Float, ny: Float, free: Boolean = true, ax: Float = 0f, ay: Float = 0f) {
        if (last != 0L && t <= last) return
        offX = ax; offY = ay
        val dt = (t - last) / 1e9f
        if (last == 0L || dt > 0.2f || !free) {
            sx = nx; sy = ny; vx = 0f; vy = 0f
        } else {
            val ex = nx - (sx + vx * dt)
            val ey = ny - (sy + vy * dt)
            sx = nx - ex * 0.1f
            sy = ny - ey * 0.1f
            vx += ex * 0.5f / dt
            vy += ey * 0.5f / dt
        }
        last = t
    }

    /** Dov'è a [now]. Falso = niente di recente. */
    @Synchronized
    fun at(now: Long, out: FloatArray): Boolean {
        if (last == 0L || now - last > 400_000_000L) { shown = 0L; return false }
        val late = ((now - last) / 1e9f).coerceAtLeast(0f)
        // se la prossima lettura non arriva ci si ferma piano
        val trust = ((hypot(vx, vy) - calm) / (4 * calm)).coerceIn(0f, 1f) * (1f - (late - 0.14f) / 0.08f).coerceIn(0f, 1f) * lead
        val tx = sx + vx * trust * late.coerceAtMost(0.15f)
        val ty = sy + vy * trust * late.coerceAtMost(0.15f)
        val dt = (now - shown) / 1e9f
        if (shown == 0L || dt > 0.2f) { x = tx; y = ty; ux = 0f; uy = 0f; ox = offX; oy = offY } else if (dt > 0f) {
            val n = (dt / 0.004f).toInt() + 1
            val h = dt / n
            val k = 1f - kotlin.math.exp(-dt / 0.07f)
            ox += (offX - ox) * k
            oy += (offY - oy) * k
            repeat(n) {
                ux += (pull * pull * (tx - x) + 2 * pull * (vx * trust - ux)) * h
                uy += (pull * pull * (ty - y) + 2 * pull * (vy * trust - uy)) * h
                x += ux * h
                y += uy * h
            }
        }
        if (dt > 0f || shown == 0L) shown = now
        out[0] = x + ox; out[1] = y + oy
        return true
    }

    private companion object {
        const val LEAD = 0.15f
        const val PULL = 34f
    }
}
