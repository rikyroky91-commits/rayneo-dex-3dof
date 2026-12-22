package com.rayneodex.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.net.URLDecoder

class FeedbackTest {
    private fun query(url: String) = URI(url).rawQuery.split("&").associate { it.substringBefore("=") to URLDecoder.decode(it.substringAfter("="), "UTF-8") }

    @Test
    fun ilTestoArrivaIntero() {
        val text = "Però & basta? 100% #1\nseconda riga + 😀"
        val q = query(Feedback.issue(text, true, "App 1\nTel X"))
        assertEquals("[Problem] Però & basta? 100% #1", q["title"])
        assertEquals("$text\n\n---\nApp 1\nTel X", q["body"])
        val r = query(Feedback.reddit(text, false, null))
        assertEquals("Real Dex for Glasses: [Idea] Però & basta? 100% #1", r["subject"])
        assertEquals(text, r["message"]) // dettagli spenti: non parte altro
        assertTrue(r["to"]!!.isNotEmpty())
    }

    @Test
    fun indirizzoMaiTroppoLungo() {
        for (s in listOf("a", "日", "😀")) {
            val text = s.repeat(Feedback.MAX / s.length)
            val url = Feedback.issue(text, false, "info")
            assertTrue("$s ${url.length}", url.length <= Feedback.URL_MAX)
            val body = query(url)["body"]!!
            assertTrue(body.endsWith("info"))
            assertFalse(body.contains('?')) // un'emoji tagliata a metà diventerebbe un punto interrogativo
        }
        assertEquals("[Idea] " + "a".repeat(59) + "…", Feedback.title("a".repeat(500), false))
    }
}
