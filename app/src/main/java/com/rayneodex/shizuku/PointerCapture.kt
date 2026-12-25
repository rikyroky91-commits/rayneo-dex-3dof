package com.rayneodex.shizuku

/** Legge da `dumpsys input` se una finestra ha catturato il puntatore. */
object PointerCapture {
    private val WINDOW = Regex("""Current Window with Pointer Capture:\s*(.*)""")
    private val ASKED = Regex("""Pointer Capture (?:Mode )?Requested:\s*(\w+)""")

    fun on(dump: String): Boolean {
        val w = WINDOW.find(dump)?.groupValues?.get(1)?.trim()
        if (w != null) return w.isNotEmpty() && !w.equals("None", true) && !w.equals("<none>", true)
        // Android 12-15: vero o falso; dal 16: UNCAPTURED, ABSOLUTE o RELATIVE
        val r = ASKED.find(dump)?.groupValues?.get(1) ?: return false
        return r.equals("true", true) || r == "ABSOLUTE" || r == "RELATIVE"
    }
}
