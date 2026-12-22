package com.rayneodex.desktop

import android.view.KeyCharacterMap
import android.view.KeyEvent
import java.text.Normalizer

/** Scrive nel campo attivo come una tastiera vera. Le lettere accentate sono tasto morto + lettera. */
object Typing {
    private val map by lazy { KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD) }
    private val dead = mapOf(
        '\u0300' to KeyEvent.KEYCODE_GRAVE, '\u0301' to KeyEvent.KEYCODE_E, '\u0302' to KeyEvent.KEYCODE_I,
        '\u0303' to KeyEvent.KEYCODE_N, '\u0308' to KeyEvent.KEYCODE_U, '\u0327' to KeyEvent.KEYCODE_C,
    )

    fun key(code: Int, meta: Int = 0) = if (Cinema.active) Cinema.key(code, meta) else DesktopSession.key(code, meta)

    fun text(s: String) {
        for (c in s) {
            if (direct(c)) continue
            val parts = Normalizer.normalize(c.toString(), Normalizer.Form.NFD)
            if (parts.length != 2) continue
            dead[parts[1]]?.let { key(it, KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON) }
            direct(parts[0])
        }
    }

    private fun direct(c: Char): Boolean {
        val events = map.getEvents(charArrayOf(c)) ?: return false
        for (e in events) if (e.action == KeyEvent.ACTION_DOWN && !KeyEvent.isModifierKey(e.keyCode)) key(e.keyCode, e.metaState)
        return true
    }
}
