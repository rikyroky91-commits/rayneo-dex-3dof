package com.rayneodex

import com.rayneodex.desktop.GlassesAudio
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassesAudioTest {
    private val speaker = 2 // TYPE_BUILTIN_SPEAKER
    private val a2dp = 8 // TYPE_BLUETOOTH_A2DP
    private val hdmi = 9 // TYPE_HDMI

    @Test
    fun spostaDallaCassaERispettaLaSceltaManuale() {
        val p = GlassesAudio.Policy()
        assertFalse(p.shouldMove(true, false, speaker)) // senza occhiali
        assertTrue(p.shouldMove(true, true, speaker))
        assertFalse(p.shouldMove(true, true, hdmi)) // arrivato
        assertFalse(p.shouldMove(true, true, speaker)) // rimesso a mano sul telefono
        assertFalse(p.shouldMove(true, false, speaker)) // scollegati
        assertTrue(p.shouldMove(true, true, speaker)) // ricollegati
    }

    @Test
    fun nonRubaLAudioAlleCuffie() {
        val p = GlassesAudio.Policy()
        repeat(5) { assertFalse(p.shouldMove(true, true, a2dp)) }
        assertTrue(p.shouldMove(true, true, speaker)) // cuffie spente
    }

    @Test
    fun siArrendeDopoTreTentativiEQuandoSpento() {
        val p = GlassesAudio.Policy()
        repeat(3) { assertTrue(p.shouldMove(true, true, speaker)) }
        assertFalse(p.shouldMove(true, true, speaker))
        assertFalse(p.shouldMove(false, true, speaker))
    }
}
