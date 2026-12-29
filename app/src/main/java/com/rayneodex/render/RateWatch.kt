package com.rayneodex.render

import kotlin.math.abs

/**
 * Ogni quanto lo schermo mostra davvero un fotogramma. Va riletto: gli occhiali stanno a 60 Hz in HDR e a 120 in SDR (detto dall'utente), e il telefono può
 * stare a 120 Hz mostrandone 60. Col ritmo sbagliato [LateDraw] salta un'immagine ogni sette (2026-12-29). Solo conti, niente Android.
 */
internal class RateWatch(private val read: () -> Float) {
    var hz = valid(read()) ?: 60f
        private set
    val periodNs get() = (1e9 / hz).toLong()
    private var checked = 0L
    private var candidate = 0f

    /** Vero quando il ritmo è cambiato: due letture uguali di fila, così un valore di passaggio non conta. */
    fun changed(now: Long): Boolean {
        if (now - checked < EVERY) return false
        checked = now
        val r = valid(read()) ?: return false
        if (same(r, hz)) { candidate = 0f; return false }
        if (!same(r, candidate)) { candidate = r; return false }
        hz = r
        candidate = 0f
        return true
    }

    private fun same(a: Float, b: Float) = abs(a - b) < 0.05f * a
    private fun valid(r: Float) = r.takeIf { it.isFinite() && it in 20f..250f }

    companion object { const val EVERY = 250_000_000L }
}
