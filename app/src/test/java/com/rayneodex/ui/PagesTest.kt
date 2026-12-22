package com.rayneodex.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.View.MeasureSpec
import androidx.test.core.app.ApplicationProvider
import com.rayneodex.desktop.HoloDesk
import com.rayneodex.desktop.Place
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Disegna ogni pagina come sul telefono (build/pagine/): si vedono testi tagliati e sovrapposti senza installare niente. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class PagesTest {
    private val host = object : MenuHost {
        override fun cameraChanged() {}
        override fun phonePoseChanged() {}
        override fun roomChanged() {}
        override fun audio(on: Boolean) {}
        override fun guidedTest() {}
        override fun pair() {}
        override fun reconnect() {}
        override fun startHands() {}
        override fun startInHand() {}
        override fun spotChanged() {}
        override fun leaveCinema() {}
        override fun cinema3dof(on: Boolean) {}
        override fun chooseCinema() {}
        override fun videoApps() = listOf("a" to "YouTube", "b" to "Netflix", "c" to "Prime Video", "d" to "Plex")
        override fun watch(pkg: String, name: String) {}
        override fun toggleScreen(p: Place) {}
        override fun hasScreen(p: Place) = p == Place.RIGHT
        override fun volume(up: Boolean) {}
        override fun stopDesktop() {}
        override fun statusText() = "● Service  on\n● Glasses  1920×1080, 60 Hz, HDR10 HLG"
        override fun detailsText() = "IMU 495.0 Hz\nDepth 14 ms"
    }
    private val actions = object : HomePage.Actions {
        override fun startStop() {}
        override fun pair() {}
        override fun useShizuku() {}
        override fun air() {}
        override fun touch() {}
        override fun hands() {}
        override fun startInHand() {}
        override fun cinema() {}
        override fun recenter() {}
        override fun menu() {}
        override fun tile() {}
        override fun home() {}
        override fun back() {}
        override fun screen(p: Place) {}
        override fun diagnostics() {}
    }

    private fun save(name: String, b: Bitmap) {
        val f = File("build/pagine/$name.png")
        f.parentFile!!.mkdirs()
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(f.length() > 3000)
    }

    private fun shoot(name: String, v: View) {
        val w = 822
        v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, w, v.measuredHeight)
        val b = Bitmap.createBitmap(w, v.measuredHeight, Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(Kit.BACK); v.draw(this) }
        save(name, b)
    }

    private fun all(lang: String) {
        val c = ApplicationProvider.getApplicationContext<Context>()
        val k = Kit(c)
        val dots = listOf(
            HomePage.Dot("Service", "On", Kit.GOOD), HomePage.Dot("Glasses", "Connected", Kit.GOOD),
            HomePage.Dot("Head tracking", "Ready", Kit.GOOD), HomePage.Dot("Temperature", "Normal", Kit.GOOD),
        )
        HomePage(k, actions).let { h ->
            h.update(HomePage.State(false, "", false, false, emptyList(), dots.map { HomePage.Dot(it.name, "–", Kit.OFF) }))
            shoot("$lang-home-first", h.view)
            h.update(HomePage.State(true, "", true, true, listOf(Place.LEFT, Place.RIGHT), dots))
            shoot("$lang-home", h.view)
        }
        val menus = Menus(host)
        val groups = menus.settings()
        val page = SettingsPage(k, groups, {}) {}
        shoot("$lang-settings", page.list())
        // con le opzioni avanzate aperte: è il caso più lungo
        SettingsPage(k, groups, {}) {}.let { p ->
            var redraw = 0
            for (i in groups.indices) {
                var v = p.page(i, {}) { redraw++ }
                if (!p.advanced && groups[i].items.any { it.advanced }) {
                    ((v as android.widget.LinearLayout).getChildAt(v.childCount - 1)).performClick()
                    assertTrue(p.advanced)
                    v = p.page(i, {}) { redraw++ }
                }
                shoot("$lang-settings-$i", v)
            }
        }
        shoot("$lang-guide", GuidePage(k) {}.view {})
        HoloDesk.pages = menus.holo()
        HoloDesk.info = { "38 °C" }
        for (i in HoloDesk.pages.indices) {
            HoloDesk.showPage(i)
            save("$lang-holo-$i", Bitmap.createBitmap(HoloDesk.W, HoloDesk.H, Bitmap.Config.ARGB_8888).also { HoloDesk.drawMenu(Canvas(it)) })
        }
        save("$lang-holo-hint", Bitmap.createBitmap(HoloDesk.W, 520, Bitmap.Config.ARGB_8888).also { HoloDesk.drawHint(Canvas(it), "Punta il cerchio con l'indice e pizzica") })
        HoloDesk.showPage(0)
        HoloDesk.visible = true
        HoloDesk.showKeyboard()
        save("$lang-keyboard", Bitmap.createBitmap(HoloDesk.W, HoloDesk.height, Bitmap.Config.ARGB_8888).also { HoloDesk.drawKeys(Canvas(it)) })
        // con mouse e touchpad (mani spente) la tastiera si usa e si chiude
        assertTrue(HoloDesk.modal)
        HoloDesk.move(5000f, 5000f)
        assertTrue(HoloDesk.y < HoloDesk.height)
        HoloDesk.move(-80f, -40f)
        HoloDesk.click()
        assertTrue(!HoloDesk.open)
        HoloDesk.cinemaPages = menus.holoCinema()
        HoloDesk.enterCinema(9, 1920, 1080)
        for (i in HoloDesk.cinemaPages.indices) {
            HoloDesk.showPage(i)
            save("$lang-holo-film-$i", Bitmap.createBitmap(HoloDesk.W, HoloDesk.H, Bitmap.Config.ARGB_8888).also { HoloDesk.drawMenu(Canvas(it)) })
        }
        HoloDesk.leaveCinema()
    }

    @Test
    @Config(qualifiers = "it-rIT-w411dp-h891dp-xhdpi")
    fun italiano() = all("it")

    @Test
    @Config(qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
    fun inglese() = all("en")

    @Test
    @Config(qualifiers = "es-rES-w411dp-h891dp-xhdpi")
    fun spagnolo() = all("es")

    @Test
    @Config(qualifiers = "fr-rFR-w411dp-h891dp-xhdpi")
    fun francese() = all("fr")

    @Test
    @Config(qualifiers = "de-rDE-w411dp-h891dp-xhdpi")
    fun tedesco() = all("de")

    @Test
    @Config(qualifiers = "pt-rBR-w411dp-h891dp-xhdpi")
    fun portoghese() = all("pt")

    /** Ogni riquadro dell'Holo Desk risponde al centro, e i bordi non si confondono. */
    @Test
    fun riquadriHolo() {
        HoloDesk.pages = Menus(host).holo()
        for (p in HoloDesk.pages + Menus(host).holoCinema()) assertTrue(p.title, p.tiles.size <= 12)
        assertTrue(HoloDesk.at(126f, 140f) == 0)
        assertTrue(HoloDesk.at(1074f, 140f) == 5)
        assertTrue(HoloDesk.at(126f, 290f) == 6)
        assertTrue(HoloDesk.at(300f, 405f) == 101)
        assertTrue(HoloDesk.at(5f, 140f) == -1)
    }
}
