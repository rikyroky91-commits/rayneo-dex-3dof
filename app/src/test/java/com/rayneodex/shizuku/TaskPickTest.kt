package com.rayneodex.shizuku

import org.junit.Assert.assertEquals
import org.junit.Test

class TaskPickTest {
    @Test
    fun trovaSoloLaFinestraDellApp() {
        val names = arrayOf("com.video/.Main", "com.gioco/.Game", "com.video.altro/.Main")
        val ids = intArrayOf(437, 402, 500)
        assertEquals(437, TaskPick.find(names, ids, "com.video"))
        assertEquals(402, TaskPick.find(names, ids, "com.gioco"))
        assertEquals(-1, TaskPick.find(names, ids, "com.assente"))
        assertEquals(-1, TaskPick.find(null, ids, "com.video"))
        assertEquals(-1, TaskPick.find(names, intArrayOf(), "com.video"))
    }
}
