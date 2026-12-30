package com.rayneodex.desktop

import com.rayneodex.ui.XrActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageJumpTest {
    @Test
    fun dallaBarraAllIndirizzo() {
        assertEquals("https://esempio.org/gioco/?a=1", PageJump.clean("esempio.org/gioco/?a=1"))
        assertEquals("https://esempio.org", PageJump.clean(" https://esempio.org "))
        assertEquals("https://esempio.org:8443/x", PageJump.clean("esempio.org:8443/x"))
        for (s in listOf(null, "", "giochi vr", "giochi", "chrome://flags", "about:blank", "file:///a.html")) assertNull(s, PageJump.clean(s))
    }

    /** Con «Mobile» i siti offrono la pagina per il telefono. */
    @Test
    fun ilBrowserSiPresentaComeUnVisore() = assertEquals(
        "Mozilla/5.0 (Linux; Android 17; X Build/Y) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/159.0.0.0 VR Safari/537.36",
        XrActivity.headset("Mozilla/5.0 (Linux; Android 17; X Build/Y; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/159.0.0.0 Mobile Safari/537.36"),
    )
}
