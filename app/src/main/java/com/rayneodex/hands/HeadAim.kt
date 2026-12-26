package com.rayneodex.hands

import kotlin.math.exp
import kotlin.math.hypot

/**
 * Mira con la testa, come su Vision Pro con gli occhi: il puntatore sta dove si guarda, la mano può restare in basso e serve solo a
 * pizzicare. Gli occhiali non leggono gli occhi, ma la testa la misurano 500 volte al secondo e quasi senza tremolio, molto meglio di
 * quanto la camera veda una mano. Trascinando comanda invece la mano ([hold]); lasciata la presa il puntatore riparte da dov'è, e lo
 * scarto dal centro si consuma mentre la testa gira, così non salta mai.
 *
 * Solo conti. Angoli in gradi negli assi degli schermi.
 */
class HeadAim {
    private val smooth = HandLead(slow = 1.6f, quick = 1.2f, lead = 0f, calm = 1f)
    private var offYaw = 0f
    private var offPitch = 0f
    private var lastYaw = 0f
    private var lastPitch = 0f
    private var at = 0L
    var held = true
        private set
    private var from = false
    private var fromYaw = 0f
    private var fromPitch = 0f

    /** Comanda la mano, o le dita si stanno chiudendo: il puntatore non segue la testa. */
    fun hold() { held = true }

    /** Se si sta per ripartire: il puntatore è lì. */
    fun start(yaw: Float, pitch: Float) { from = true; fromYaw = yaw; fromPitch = pitch }

    /** Sguardo in [gazeYaw],[gazePitch]; il puntatore si trova in [out] e lì si riscrive. */
    fun follow(gazeYaw: Float, gazePitch: Float, t: Long, out: FloatArray) {
        val dt = (t - at) / 1e9f
        if (held || dt !in 0f..0.3f) {
            held = false
            smooth.reset()
            smooth.add(gazeYaw, gazePitch, 0f)
            offYaw = (if (from) fromYaw else out[0]) - gazeYaw
            offPitch = (if (from) fromPitch else out[1]) - gazePitch
        } else {
            smooth.add(gazeYaw, gazePitch, dt)
            val k = exp(-hypot(gazeYaw - lastYaw, gazePitch - lastPitch) / FADE)
            offYaw *= k
            offPitch *= k
        }
        from = false
        at = t
        lastYaw = gazeYaw
        lastPitch = gazePitch
        out[0] = smooth.x + offYaw
        out[1] = smooth.y + offPitch
    }

    private companion object {
        /** Girando la testa di tanti gradi lo scarto scende a un terzo. */
        const val FADE = 8f
    }
}
