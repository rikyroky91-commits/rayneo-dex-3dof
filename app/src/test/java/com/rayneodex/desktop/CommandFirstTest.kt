package com.rayneodex.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class CommandFirstTest {
    @Test
    fun iComandiPassanoDavantiAlleLetture() {
        val q = CommandFirst("prova")
        val out = Collections.synchronizedList(ArrayList<String>())
        val gate = CountDownLatch(1)
        val end = CountDownLatch(6)
        q.read { gate.await() }
        for (i in 1..3) q.read { out += "lettura $i"; end.countDown() }
        for (i in 1..3) q.command { out += "comando $i"; end.countDown() }
        gate.countDown()
        assertTrue(end.await(5, TimeUnit.SECONDS))
        assertEquals(listOf("comando 1", "comando 2", "comando 3", "lettura 1", "lettura 2", "lettura 3"), out)
    }
}
