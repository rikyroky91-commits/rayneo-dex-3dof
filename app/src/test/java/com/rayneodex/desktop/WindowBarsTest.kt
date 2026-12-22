package com.rayneodex.desktop

import android.app.Application
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** Le barre quando le mostra il servizio: si disegnano e si usano senza che la loro finestra sia mai comparsa. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class WindowBarsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val windows = ScreenWindows(app)

    @Test
    fun laBarraSiDisegnaSenzaFinestra() {
        val bar = TitleBarView(app, windows, 7)
        bar.update("com.example.app", true, false)
        val k = DesktopSession.scale
        val image = bar.shot(800, DesktopWindows.BAR_H)
        assertEquals(800 * k, image.width)
        assertEquals(DesktopWindows.BAR_H * k, image.height)
        assertEquals(255, image.getPixel(400 * k, 20 * k) ushr 24)
        // ogni pulsante ha qualcosa disegnato dentro, ed è dentro alla barra
        val back = image.getPixel(400 * k, 20 * k)
        assertEquals(4, bar.targets().size)
        for (r in bar.targets()) {
            assertTrue(r.left >= 0 && r.right <= 800)
            assertTrue("$r vuoto", (r.left until r.right).any { x -> (4 until 36).any { y -> image.getPixel(x * k, y * k) != back } })
        }
    }

    @Test
    fun ilPassaggioCambiaIlDisegno() {
        val bar = TitleBarView(app, windows, 7)
        bar.fit(800, DesktopWindows.BAR_H)
        val k = DesktopSession.scale
        val before = bar.look
        fun hover(action: Int, x: Float) = MotionEvent.obtain(0, 0, action, x * k, 100f * k, 0).let { it.offsetLocation(0f, -90f * k); bar.onHoverEvent(it) }
        hover(MotionEvent.ACTION_HOVER_ENTER, 790f)
        assertNotEquals(before, bar.look)
        hover(MotionEvent.ACTION_HOVER_EXIT, 790f)
        assertEquals(before, bar.look)
    }

    @Test
    fun deiBordiSiVedeSoloLaManiglia() {
        fun edge(mask: Int) = ResizeEdgeView(app, windows, 7, mask)
        assertTrue(edge(DesktopWindows.EDGE_R or DesktopWindows.EDGE_B).seen)
        assertFalse(edge(DesktopWindows.EDGE_L).seen)
        assertFalse(edge(DesktopWindows.EDGE_T).seen)
    }

    @Test
    fun senzaBarreDelServizioIClicVannoAlDesktop() {
        assertFalse(windows.take(MotionEvent.ACTION_DOWN, 10f, 10f, 0))
        assertFalse(windows.take(MotionEvent.ACTION_HOVER_MOVE, 10f, 10f, 0))
    }
}
