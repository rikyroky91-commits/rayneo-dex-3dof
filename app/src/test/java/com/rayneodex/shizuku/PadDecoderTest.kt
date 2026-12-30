package com.rayneodex.shizuku

import com.rayneodex.desktop.PadTurns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PadDecoderTest {
    private val getevent = """add device 1: /dev/input/event5
  bus:      0018
  vendor    0000
  product   0000
  version   0000
  name:     "sec_touchpad"
  location: "sec_touchpad"
  id:       ""
  version:  1.0.1
  events:
    KEY (0001): 008e  008f  0118
    ABS (0003): 0000  : value 0, min 0, max 4095, fuzz 0, flat 0, resolution 0
  input props:
    <none>
add device 2: /dev/input/event10
  bus:      0005
  vendor    2dc8
  product   6101
  version   0100
  name:     "Joypad Pro"
  location: "aa"
  id:       ""
  version:  1.0.1
  events:
    KEY (0001): 0130  0131  0132  0133  0134  0135  0136  0137
                0138  0139  013a  013b  013c  013d  013e
    ABS (0003): 0000  : value 127, min 0, max 255, fuzz 0, flat 15, resolution 0
                0001  : value 127, min 0, max 255, fuzz 0, flat 15, resolution 0
                0002  : value 127, min 0, max 255, fuzz 0, flat 15, resolution 0
                0005  : value 127, min 0, max 255, fuzz 0, flat 15, resolution 0
                0010  : value 0, min -1, max 1, fuzz 0, flat 0, resolution 0
                0011  : value 0, min -1, max 1, fuzz 0, flat 0, resolution 0
  input props:
    <none>
add device 3: /dev/input/event11
  bus:      0003
  vendor    045e
  product   028e
  version   0100
  name:     "Real Dex Gamepad"
  location: "realdex-joypad"
  events:
    KEY (0001): 0130  0131
"""
    private val nintendo = "# commento\nkey 304      BUTTON_B\nkey 305      BUTTON_A\nkey 312 BUTTON_L2\nkey 317 BUTTON_THUMBL\naxis 0x00    X\naxis 0x01    Y\naxis 0x02    Z\naxis 0x05    RZ\naxis 0x10    HAT_X\naxis 0x11    HAT_Y\n"
    private val log = ArrayList<String>()
    private val out = { k: PadKey, d: Boolean -> log += "$k${if (d) "+" else "-"}"; Unit }

    @Test
    fun soloIlJoypadVero() {
        val d = PadDevice.parse(getevent).single()
        assertEquals("/dev/input/event10 Joypad Pro", "${d.path} ${d.name}")
        assertEquals(0..255, d.axes[5])
        assertEquals(-1..1, d.axes[0x10])
        val dump = "    9: gpio\n      Path: /dev/input/event1\n      KeyLayoutFile: /system/usr/keylayout/Generic.kl\n    11: Joypad Pro\n      Path: /dev/input/event10\n      Enabled: true\n      KeyLayoutFile: /system/usr/keylayout/Vendor_2dc8_Product_6101.kl\n"
        assertEquals("/system/usr/keylayout/Vendor_2dc8_Product_6101.kl", PadDevice.layout(dump, d.path))
        assertNull(PadDevice.layout(dump, "/dev/input/event3"))
    }

    @Test
    fun iNomiSonoQuelliDiAndroid() {
        val p = PadDecoder(nintendo, PadDevice.parse(getevent).single().axes)
        p.key(305, true, out); assertFalse(p.idle); p.key(305, false, out)
        p.key(999, true, out)
        assertEquals(listOf("A+", "A-"), log)
        assertTrue(p.idle)
    }

    @Test
    fun levetteECroce() {
        val p = PadDecoder(nintendo, PadDevice.parse(getevent).single().axes)
        // a riposo la levetta segna 120-135: è ferma
        for (v in 115..140) p.axis(0, v, out)
        assertEquals(0f, p.sticks[0], 0f)
        assertTrue(p.axis(5, 255, out))
        assertEquals(1f, p.sticks[3], 0.01f)
        p.axis(2, 0, out)
        assertEquals(-1f, p.sticks[2], 0.01f)
        p.axis(0x10, -1, out); p.axis(0x10, 1, out); p.axis(0x10, 0, out)
        assertEquals(listOf("LEFT+", "LEFT-", "RIGHT+", "RIGHT-"), log)
    }

    @Test
    fun grillettoTastoEAsseInsieme() {
        val p = PadDecoder("key 312 BUTTON_L2\naxis 0x02 LTRIGGER\n", mapOf(2 to 0..1023))
        p.axis(2, 300, out)
        p.axis(2, 700, out); p.key(312, true, out); p.axis(2, 500, out); p.axis(2, 100, out); p.key(312, false, out)
        assertEquals(listOf("L2+", "L2-"), log)
    }

    /** Senza un file suo (Generic.kl): RX e RY sono la levetta destra, Z e RZ i grilletti. */
    @Test
    fun joypadGenerico() {
        val p = PadDecoder("axis 0x02 Z\naxis 0x03 RX\naxis 0x04 RY\naxis 0x05 RZ\n", mapOf(2 to 0..255, 3 to -32768..32767, 4 to -32768..32767, 5 to 0..255))
        p.axis(3, 32767, out)
        assertEquals(1f, p.sticks[2], 0.01f)
        p.axis(5, 255, out)
        assertEquals(listOf("R2+"), log)
    }

    @Test
    fun ilGiocoSeLoPrendeELeLevetteScambiano() {
        val t = PadTurns()
        assertFalse(t.playing)
        t.front(true); assertTrue(t.playing)
        assertFalse(t.key(PadKey.L3, true)); assertTrue(t.key(PadKey.R3, true))
        assertFalse(t.playing)
        // finché davanti c'è lo stesso gioco resta la scelta fatta
        t.key(PadKey.L3, false); t.key(PadKey.R3, false); t.front(true); assertFalse(t.playing)
        t.front(false); assertFalse(t.playing)
        t.front(true); assertTrue(t.playing)
        // una levetta alla volta è un comando del gioco
        assertFalse(t.key(PadKey.L3, true)); assertFalse(t.key(PadKey.L3, false)); assertFalse(t.key(PadKey.R3, true))
        assertTrue(t.playing)
    }
}
