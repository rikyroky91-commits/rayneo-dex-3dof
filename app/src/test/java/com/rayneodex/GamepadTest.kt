package com.rayneodex

import com.rayneodex.desktop.Gamepad
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GamepadTest {
    @Test
    fun riconosceSoloIJoypad() {
        assertTrue(Gamepad.isPad(0x501)) // tastiera + gamepad: i tasti di un joypad
        assertTrue(Gamepad.isPad(0x1000010)) // levette
        assertFalse(Gamepad.isPad(0x101)) // tastiera, tasti volume
        assertFalse(Gamepad.isPad(0x2002)) // mouse
        assertFalse(Gamepad.isPad(0x1002)) // tocco
        assertFalse(Gamepad.isPad(0x301)) // telecomando
    }
}
