package com.rayneodex.shizuku

import org.junit.Assert.assertEquals
import org.junit.Test

class ShortcutsTest {
    private val out = ArrayList<String>()
    private val s = Shortcuts({ c, d -> out += (if (d) "+" else "-") + c }, { out += it.name })
    private fun down(vararg k: Int) = k.forEach { s.on(it, true) }
    private fun up(vararg k: Int) = k.forEach { s.on(it, false) }
    private fun check(vararg v: String) { assertEquals(v.toList(), out); out.clear() }

    @Test fun plainKeysPass() {
        down(30); up(30)
        check("+30", "-30")
    }

    @Test fun repeatedDownsAreSentOnce() {
        down(30, 30, 30); up(30, 30)
        check("+30", "-30")
    }

    @Test fun winAloneOpensStartWhenReleased() {
        down(WIN)
        check()
        up(WIN)
        check("+$WIN", "-$WIN")
    }

    @Test fun winArrowsNeverReachTheApp() {
        down(WIN, LEFT); up(LEFT); down(LEFT); up(LEFT, WIN)
        check("SNAP_LEFT", "SNAP_LEFT")
    }

    @Test fun shiftMovesAndCtrlGoes() {
        down(WIN, SHIFT, RIGHT); up(RIGHT, SHIFT, WIN)
        check("+$SHIFT", "MOVE_RIGHT", "-$SHIFT")
        down(WIN, CTRL, UP); up(UP, CTRL, WIN)
        check("+$CTRL", "GO_UP", "-$CTRL")
    }

    @Test fun unknownWinCombosReachTheAppWhole() {
        down(WIN, V); up(V, WIN)
        check("+$WIN", "+$V", "-$V", "-$WIN")
    }

    @Test fun altTabStaysOpenUntilAltIsReleased() {
        down(ALT, TAB); up(TAB); down(TAB); up(TAB); down(SHIFT, TAB); up(TAB, SHIFT, ALT)
        check("+$ALT", "SWITCH_NEXT", "SWITCH_NEXT", "+$SHIFT", "SWITCH_PREV", "-$SHIFT", "SWITCH_DONE", "-$ALT")
    }

    @Test fun escCancelsTheSwitch() {
        down(ALT, TAB); up(TAB); down(ESC); up(ESC, ALT)
        check("+$ALT", "SWITCH_NEXT", "SWITCH_CANCEL", "-$ALT")
    }

    @Test fun gamesKeepAltButNotWin() {
        s.game = true
        down(ALT, TAB); up(TAB, ALT)
        check("+$ALT", "+$TAB", "-$TAB", "-$ALT")
        down(ALT, F4); up(F4, ALT)
        check("+$ALT", "+$F4", "-$F4", "-$ALT")
        down(WIN, D); up(D, WIN)
        check("DESKTOP")
    }

    /** La finestra diventa di un gioco mentre il riquadro di Alt+Tab è aperto: deve chiudersi lo stesso. */
    @Test fun switchEndsEvenIfAGameComesInFront() {
        down(ALT, TAB); up(TAB)
        s.game = true
        up(ALT)
        check("+$ALT", "SWITCH_NEXT", "SWITCH_DONE", "-$ALT")
    }

    @Test fun modifiersForTheMouse() {
        down(CTRL)
        assertEquals(0x3000, s.meta)
        down(SHIFT)
        assertEquals(0x3041, s.meta)
        up(CTRL, SHIFT)
        assertEquals(0, s.meta)
    }

    @Test fun switchPicksAroundTheEnds() {
        assertEquals(1, com.rayneodex.desktop.switchPick(0, 1, 3))
        assertEquals(2, com.rayneodex.desktop.switchPick(0, -1, 3))
        assertEquals(0, com.rayneodex.desktop.switchPick(2, 1, 3))
        assertEquals(0, com.rayneodex.desktop.switchPick(-1, 1, 3))
        assertEquals(2, com.rayneodex.desktop.switchPick(-1, -1, 3))
        assertEquals(-1, com.rayneodex.desktop.switchPick(0, 1, 0))
    }

    private companion object {
        const val ESC = 1; const val TAB = 15; const val CTRL = 29; const val D = 32; const val SHIFT = 42; const val V = 47
        const val ALT = 56; const val F4 = 62; const val UP = 103; const val LEFT = 105; const val RIGHT = 106; const val WIN = 125
    }
}
