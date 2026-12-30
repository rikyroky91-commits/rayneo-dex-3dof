package com.rayneodex.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoWatchTest {
    private val dump = """
  Window #0 Window{1a u0 StatusBar}:
    mDisplayId=0 rootTaskId=1
  Window #1 Window{2b u0 com.google.android.youtube/com.google.android.apps.youtube.app.watchwhile.MainActivity}:
    mDisplayId=12 rootTaskId=88
    Requested non-default-visibility types: statusBars navigationBars
    isOnScreen=true
  Window #2 Window{3c u0 com.android.chrome/org.chromium.chrome.browser.ChromeTabbedActivity}:
    mDisplayId=12 rootTaskId=90
    isOnScreen=true
  Window #3 Window{4d u0 org.videolan.vlc/org.videolan.vlc.gui.video.VideoPlayerActivity}:
    mDisplayId=0 rootTaskId=91
    Requested non-default-visibility types: statusBars
    isOnScreen=true
  Window #4 Window{5e u0 com.dazn/com.dazn.Main}:
    mDisplayId=12 rootTaskId=93
    Requested non-default-visibility types: statusBars
    isOnScreen=false
""".trimIndent()

    @Test
    fun soloChiNascondeLeBarreSuQuelloSchermo() {
        assertEquals(setOf("com.google.android.youtube"), VideoWatch.parse(dump, 12))
        assertEquals(setOf("org.videolan.vlc"), VideoWatch.parse(dump, 0))
        assertEquals(emptySet<String>(), VideoWatch.parse("", 12))
        // un gioco deve nascondere tutte e due le barre
        assertEquals(setOf("com.google.android.youtube"), VideoWatch.parse(dump, 12, true))
        assertEquals(emptySet<String>(), VideoWatch.parse(dump, 0, true))
    }

    @Test
    fun densitaDaRimettere() {
        assertEquals(160, GlassesSize.override("Physical density: 100\nOverride density: 160\n"))
        assertEquals(null, GlassesSize.override("Physical density: 100\n"))
        assertTrue(VideoWatch.isGame("org.esempio.gioco"))
        assertFalse(VideoWatch.isGame("com.android.chrome"))
        assertFalse(VideoWatch.isGame("com.rayneodex")) // un sito XR a tutto schermo: il joypad resta nostro
    }

    @Test
    fun siEsceSoloDopoEssereStatiASchermoIntero() {
        val l = VideoWatch.Leave()
        repeat(10) { assertFalse(l.tick(false)) }
        repeat(3) { assertFalse(l.tick(true)) }
        assertFalse(l.tick(false))
        assertTrue(l.tick(false))
    }
}
