package com.rayneodex.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PcDeviceTest {
    /** Come la stampa `getevent -pil`. */
    private fun block(n: Int, bus: String, name: String, location: String, events: String) = """
add device $n: /dev/input/event$n
  bus:      $bus
  vendor    046d
  product   c31c
  version   0111
  name:     "$name"
  location: "$location"
  id:       ""
  version:  1.0.1
  events:
$events
  input props:
    <none>
"""

    private val keys = "    KEY (0001): KEY_ESC               KEY_1                 KEY_Q                 KEY_M\n                KEY_ENTER             KEY_A"
    private val mouse = "    KEY (0001): BTN_MOUSE             BTN_RIGHT             BTN_MIDDLE\n    REL (0002): REL_X                 REL_Y                 REL_WHEEL"

    @Test fun findsMiceAndKeyboards() {
        val d = PcDevice.parse(block(4, "0003", "Prova Tastiera", "usb-1/input0", keys) + block(5, "0005", "Mouse BT", "aa:bb", mouse))
        assertEquals(listOf("/dev/input/event4", "/dev/input/event5"), d.map { it.path })
        assertEquals(listOf(true, false), d.map { it.keyboard })
        assertEquals(listOf(false, true), d.map { it.mouse })
        assertEquals(0x046d, d[0].id.vendor)
        assertEquals(0xc31c, d[0].id.product)
        assertEquals("Prova Tastiera", d[0].id.name)
        assertEquals(5, d[1].id.bus)
    }

    @Test fun oneReceiverCanBeBoth() {
        val d = PcDevice.parse(block(6, "0003", "USB Receiver", "usb-1/input1", "$keys\n$mouse")).single()
        assertTrue(d.keyboard && d.mouse)
    }

    @Test fun leavesThePhoneAndOurOwnAlone() {
        val volume = "    KEY (0001): KEY_VOLUMEDOWN        KEY_VOLUMEUP          KEY_POWER"
        assertTrue(PcDevice.parse(block(0, "0019", "gpio-keys", "gpio-keys/input0", volume)).isEmpty())
        // cuffie USB: tasti ma non una tastiera
        assertTrue(PcDevice.parse(block(1, "0003", "Cuffie", "usb-1/input2", volume)).isEmpty())
        assertTrue(PcDevice.parse(block(2, "0003", "Real Dex Tastiera", "${PcDevice.PORT}tasti0", keys)).isEmpty())
        assertTrue(PcDevice.parse("").isEmpty())
    }

    /** Un anello-mouse si presenta in più pezzi: vanno presi tutti, ma solo i suoi. */
    @Test fun aRingMouseComesInPieces() {
        val touch = "    KEY (0001): BTN_TOUCH\n    ABS (0003): ABS_MT_POSITION_X     : value 0, min 0, max 1080, fuzz 0, flat 0, resolution 0\n                ABS_MT_POSITION_Y     : value 0, min 0, max 2400, fuzz 0, flat 0, resolution 0\n                ABS_MT_TRACKING_ID    : value 0, min 0, max 9, fuzz 0"
        val media = "    KEY (0001): KEY_VOLUMEDOWN        KEY_VOLUMEUP          KEY_BACK"
        val ring = PcDevice.parse(block(4, "0005", "Anello", "aa:bb", mouse) + block(5, "0005", "Anello Touchscreen", "aa:bb", touch) + block(6, "0005", "Anello Consumer Control", "aa:bb", media))
        assertEquals(listOf(false, true, true), ring.map { it.extra })
        assertEquals(1080, ring[1].wide); assertEquals(2400, ring[1].tall)
        assertEquals(0, ring[2].wide)
        assertFalse(ring[1].only(mice = false, keyboards = true).extra)
        // senza un mouse con lo stesso nome di fabbrica, o se è anche una tastiera, restano ad Android
        assertTrue(PcDevice.parse(block(6, "0005", "Cuffie", "aa:bb", media)).isEmpty())
        assertTrue(PcDevice.parse(block(4, "0005", "K", "aa:bb", mouse) + block(5, "0005", "K", "aa:bb", keys) + block(6, "0005", "K", "aa:bb", media)).none { it.extra })
        val other = block(6, "0005", "Cuffie", "aa:bb", media).replace("c31c", "0001")
        assertTrue(PcDevice.parse(block(4, "0005", "Mouse", "aa:bb", mouse) + other).none { it.extra })
    }

    @Test fun pointerCaptureOnOldAndNewAndroid() {
        assertFalse(PointerCapture.on("  Pointer Capture Requested: false\n  Current Window with Pointer Capture: None\n"))
        assertTrue(PointerCapture.on("  Pointer Capture Requested: true\n  Current Window with Pointer Capture: abc com.gioco/.Main\n"))
        assertFalse(PointerCapture.on("  Pointer Capture: UNCAPTURED, seq=0\n  Pointer Capture Mode Requested: UNCAPTURED\n"))
        assertTrue(PointerCapture.on("  Pointer Capture Mode Requested: ABSOLUTE\n"))
        assertFalse(PointerCapture.on(""))
    }
}
