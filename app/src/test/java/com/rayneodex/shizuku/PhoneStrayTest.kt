package com.rayneodex.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
