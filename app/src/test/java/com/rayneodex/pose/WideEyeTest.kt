package com.rayneodex.pose

import android.util.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.Config
import android.app.Application

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class WideEyeTest {
    @Test
    fun siChiedeTuttoIlSensoreEPoiUnImmaginePiuPiccola() {
        val all = listOf(Size(4000, 3000), Size(1920, 1080), Size(1440, 1080), Size(1024, 768), Size(960, 720), Size(1280, 720), Size(640, 480), Size(320, 240))
        assertEquals(listOf(Size(1024, 768), Size(640, 480)), WideEye.sizes(all))
        assertEquals(listOf(Size(640, 480)), WideEye.sizes(listOf(Size(640, 480), Size(1920, 1080))))
        assertTrue(WideEye.sizes(listOf(Size(1920, 1080))).isEmpty())
    }
}
