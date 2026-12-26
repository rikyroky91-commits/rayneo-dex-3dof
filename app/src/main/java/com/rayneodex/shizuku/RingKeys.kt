package com.rayneodex.shizuku

import kotlin.math.abs
import kotlin.math.max

/**
 * I pezzi in più di un anello-mouse. Oltre al mouse molti si presentano anche come schermo tattile e come tasti: Android li manderebbe
 * al telefono, dove una strisciata tocca lo schermo nero e Indietro chiude il touchpad. Qui diventano rotella, clic e azioni del desktop.
 * Solo conti; tasti e assi in codici Linux, [wide] e [tall] = fondo scala della superficie.
 */
internal class RingKeys(private val wide: Int, private val tall: Int, private val out: Out) {
    interface Out {
        /** Scatti di rotella, positivi in su. */
        fun wheel(v: Float, h: Float)
        fun click()
        fun act(a: PcAct)
    }

    private var x = -1
    private var y = -1
    private var fromX = -1
    private var fromY = -1
    private var down = false
    private var moved = 0f

    fun abs(code: Int, value: Int) {
        when (code) {
            0x00, 0x35 -> x = value
            0x01, 0x36 -> y = value
            // il dito si alza: nei pannelli a più dita il numero della traccia diventa -1
            0x39 -> touch(value >= 0)
        }
    }

    /** Vero se il tasto è di quelli che si traducono. */
    fun key(code: Int, press: Boolean): Boolean {
        if (code == 0x14a) { touch(press); return true }
        val a = when (code) {
            1, 158 -> PcAct.BACK
            102, 139, 172 -> PcAct.MENU
            113, 114 -> PcAct.QUIETER
            115 -> PcAct.LOUDER
            164, 207 -> PcAct.PLAY
            else -> return false
        }
        if (press) out.act(a)
        return true
    }

    private fun touch(on: Boolean) {
        if (on == down) return
        down = on
        if (on) { fromX = -1; fromY = -1; moved = 0f }
        else if (moved < TAP) out.click()
    }

    /** Fine di un gruppo di eventi: le coordinate sono complete. */
    fun sync() {
        if (!down || x < 0 || y < 0) return
        if (fromX >= 0) {
            val dx = (x - fromX).toFloat() / max(1, wide)
            val dy = (y - fromY).toFloat() / max(1, tall)
            moved += abs(dx) + abs(dy)
            // il contenuto segue il dito, come su un telefono
            if (moved >= TAP && (dx != 0f || dy != 0f)) out.wheel(dy * NOTCHES, -dx * NOTCHES)
        }
        fromX = x; fromY = y
    }

    private companion object {
        const val TAP = 0.03f
        /** Scatti di rotella attraversando tutta la superficie. */
        const val NOTCHES = 8f
    }
}
