package com.rayneodex

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

/** Ogni testo del codice c'è in ogni lingua: chi aggiunge una scritta e dimentica i file lo scopre qui. */
class LanguagesTest {
    private val others = Languages.NAMES.keys - setOf("it", "en")
    private val before = Locale.getDefault()

    @After
    fun rimetti() {
        Prefs.language = ""
        Locale.setDefault(before)
    }

    /** Testi inglesi scritti nel codice con tr("...", "..."). */
    private fun texts(): Set<String> {
        val s = "\"((?:[^\"\\\\]|\\\\.)*)\""
        val call = Regex("\\btr\\(\\s*$s\\s*,\\s*$s\\s*\\)")
        val any = Regex("\\btr\\(")
        val out = LinkedHashSet<String>()
        for (f in File("src/main/java").walk().filter { it.extension == "kt" && it.name != "Tr.kt" }) {
            val code = f.readText()
            val found = call.findAll(code).toList()
            assertEquals("tr() con testi non fissi in ${f.name}: usare %s e format", any.findAll(code).count(), found.size)
            found.forEach { out += it.groupValues[2].replace("\\n", "\n").replace("\\\"", "\"") }
        }
        assertTrue(out.size > 300)
        return out + Languages.STATES.values
    }

    @Test
    fun nessunTestoMancante() {
        val all = texts()
        for (l in others) {
            val t = Languages.table(l)
            assertEquals("mancano in $l.txt", emptyList<String>(), all.filter { it !in t })
            assertEquals("non servono più in $l.txt", emptyList<String>(), t.keys.filter { it !in all })
        }
    }

    /** Segnaposto, a capo e spazi ai bordi devono restare: un %s in meno farebbe chiudere l'app. */
    @Test
    fun segnaposto() {
        val marks = Regex("%[sd]|\n")
        for (l in others) for ((en, x) in Languages.table(l)) {
            assertEquals("$l: $en", marks.findAll(en).map { it.value }.toList(), marks.findAll(x).map { it.value }.toList())
            assertEquals("$l: $en", en.startsWith(" "), x.startsWith(" "))
            assertEquals("$l: $en", en.endsWith(" "), x.endsWith(" "))
            assertTrue("$l: $en", x.isNotBlank())
        }
    }

    @Test
    fun scelta() {
        Locale.setDefault(Locale.GERMANY)
        assertEquals("Abbrechen", tr("Annulla", "Cancel"))
        Locale.setDefault(Locale.JAPAN)
        assertEquals("Cancel", tr("Annulla", "Cancel")) // lingua che non c'è: inglese
        Prefs.language = "it" // quella scelta vince su quella del telefono
        assertEquals("Annulla", tr("Annulla", "Cancel"))
        Prefs.language = "pt"
        assertEquals("pt-BR", Languages.locale.toLanguageTag())
    }

    @Test
    fun statiInterni() {
        Prefs.language = "it"
        for (s in Languages.STATES.keys) assertEquals(s, shown(s))
        Prefs.language = "en"
        assertEquals("pairing failed: connection refused", shown("associazione non riuscita: collegamento rifiutato"))
        assertEquals("error: xyz", shown("errore: xyz"))
        assertEquals("qualcosa", shown("qualcosa"))
        assertEquals("natural", lower("Natural"))
        assertEquals("HDR", lower("HDR"))
        Prefs.language = "de"
        assertEquals("Kinosaal", lower("Kinosaal"))
    }
}
