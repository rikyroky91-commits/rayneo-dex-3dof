package com.rayneodex.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneStrayTest {
    private fun row(task: Int, pkg: String, type: Int = 1, visible: Boolean = true) = PhoneStray.Row(task, type, visible, pkg)
    private val own = row(6, "com.rayneodex")

    @Test
    fun appSaltataSulTelefono() {
        assertEquals(29, PhoneStray.pick(listOf(row(29, "com.gioco"), own), 6)?.task)
        // una finestra nascosta in cima all'elenco non conta
        assertEquals(29, PhoneStray.pick(listOf(row(3, "com.altro", visible = false), row(29, "com.gioco"), own), 6)?.task)
    }

    /** Righe vere di dumpsys (2026-12-30), accorciate. */
    @Test
    fun rimastaConLaFormaDelTelefono() {
        val dump = """
  * Task{6c43cce #1393 type=standard A=10402:com.gioco U=0 visible=true mode=freeform sz=1}
    topResumedActivity=ActivityRecord{9616841 u0 com.gioco/.MallActivity t1393}
    * Hist  #0: ActivityRecord{9616841 u0 com.gioco/.MallActivity t1393}
      packageName=com.gioco processName=com.gioco
      app=ProcessRecord{f2f3c0c 2059:com.gioco/u0a402}
      isInDisplayCompatMode=true
      displayChangedWithoutRestart=true

  * Task{822a1c9 #1545 type=standard A=10357:com.web U=0 visible=true mode=freeform sz=1}
    * Hist  #0: ActivityRecord{82181584 u0 com.web/.Main t1545}
      packageName=com.web processName=com.web
      app=ProcessRecord{a1 77:com.web/u0a357}
      displayChangedWithoutRestart=true
"""
        val s = PhoneStray.shape(dump, 1393)!!
        assertEquals("com.gioco 10402 true", "${s.pkg} ${s.uid} ${s.old}")
        assertEquals("com.web 10357 false", PhoneStray.shape(dump, 1545)!!.let { "${it.pkg} ${it.uid} ${it.old}" })
        assertNull(PhoneStray.shape(dump, 139))
        val audio = "  AudioPlaybackConfiguration piid:863 type:AudioTrack u/pid:10402/2059 state:started attr\n  AudioPlaybackConfiguration piid:55 u/pid:10357/1450 state:idle"
        assertTrue(PhoneStray.playing(audio, 10402))
        assertFalse(PhoneStray.playing(audio, 10357))
        assertFalse(PhoneStray.playing(audio, 1040))
    }

    @Test
    fun nienteDaSpostare() {
        assertNull(PhoneStray.pick(emptyList(), 6))
        assertNull(PhoneStray.pick(listOf(own, row(29, "com.gioco", visible = false)), 6))
        // tasto Home premuto sul telefono: sotto può esserci qualunque app
        assertNull(PhoneStray.pick(listOf(row(1, "com.launcher", type = 2), row(29, "com.gioco")), 6))
        for (p in listOf("com.google.android.permissioncontroller", "com.google.android.packageinstaller", "com.android.systemui", ""))
            assertNull(PhoneStray.pick(listOf(row(40, p), own), 6))
    }
}
