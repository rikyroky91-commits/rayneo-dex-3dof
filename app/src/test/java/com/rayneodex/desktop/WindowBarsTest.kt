package com.rayneodex.desktop

import android.app.Application
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import com.rayneodex.Prefs
import org.junit.After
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

    @After
    fun comePrima() { Prefs.deskSize = Prefs.SIZE_NORMAL; DesktopSession.prepare() }

    @Test
    fun laBarraSiDisegnaSenzaFinestra() {
        for (size in Prefs.SIZE_LARGE..Prefs.SIZE_4K) {
            Prefs.deskSize = size
            DesktopSession.prepare()
            val bar = TitleBarView(app, windows, 7)
            bar.update("com.example.app", true, false)
            val image = bar.shot(800, DesktopWindows.BAR_H)
            assertEquals(DesktopSession.span(800), image.width)
            assertEquals(DesktopSession.span(DesktopWindows.BAR_H), image.height)
            fun at(x: Int, y: Int) = image.getPixel(DesktopSession.px(x), DesktopSession.px(y))
            val back = at(400, 20)
            assertEquals(255, back ushr 24)
            // ogni pulsante ha qualcosa disegnato dentro, ed è dentro alla barra
            assertEquals(4, bar.targets().size)
            for (r in bar.targets()) {
                assertTrue(r.left >= 0 && r.right <= 800)
                assertTrue("$r vuoto", (r.left until r.right).any { x -> (4 until 36).any { y -> at(x, y) != back } })
            }
        }
    }

    @Test
    fun inDueKAndataERitornoDannoLoStessoNumero() {
        Prefs.deskSize = Prefs.SIZE_2K
        DesktopSession.prepare()
        assertEquals(2560, DesktopSession.px(DesktopSession.WIDTH))
        assertEquals(1440, DesktopSession.px(DesktopSession.HEIGHT))
        assertEquals(320, DesktopSession.px(DesktopSession.dpi))
        for (v in -500..2500) assertEquals(v, DesktopSession.logical(DesktopSession.px(v)))
        // tra la barra del titolo e la sua finestra non resta mai una riga vuota
        for (top in 40..900) assertTrue(DesktopSession.px(top - 40) + DesktopSession.span(40) >= DesktopSession.px(top))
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
