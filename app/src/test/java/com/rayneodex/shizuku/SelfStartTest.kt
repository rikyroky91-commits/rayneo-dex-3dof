package com.rayneodex.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator

class SelfStartTest {
    @Test
    fun certificatoValido() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val c = SelfSigned.make(pair, "RayNeo Desk", 1766350000000L)
        c.verify(pair.public)
        c.checkValidity()
        assertEquals(pair.public, c.publicKey)
        assertEquals("CN=RayNeo Desk", c.subjectX500Principal.name)
        assertEquals(3, c.version)
    }

    @Test
    fun soloChiSaIlSegreto() {
        assertEquals(HelperTalk.OK, HelperTalk.answer(HelperTalk.ask("abc", "67"), "abc", "67"))
        assertEquals(HelperTalk.OLD, HelperTalk.answer("abc 68", "abc", "67"))
        assertEquals(HelperTalk.NO, HelperTalk.answer("abd 67", "abc", "67"))
        assertEquals(HelperTalk.NO, HelperTalk.answer("", "abc", "67"))
    }

    @Test
    fun ilPercorsoStaTraApici() {
        val c = HelperTalk.launch("/data/app/~~a==/com.rayneodex-b==/base.apk", "com.rayneodex", 41000, "ff", "67", 0)
        assertTrue(c.startsWith("CLASSPATH='/data/app/~~a==/com.rayneodex-b==/base.apk' setsid app_process"))
        assertTrue(c.endsWith("&"))
    }
}
