package com.rayneodex.ui

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.test.core.app.ApplicationProvider
import com.rayneodex.Prefs
import com.rayneodex.desktop.DashLayout
import com.rayneodex.desktop.DeskApp
import com.rayneodex.desktop.HoloDesk
import com.rayneodex.desktop.OpenWindow
import com.rayneodex.desktop.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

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
        override fun xrSites() {}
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
        tour(lang)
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
            // desktop spento e pronto; poi acceso nel salotto, mentre la stanza si carica e a stanza pronta
            h.update(HomePage.State(true, "", true, false, emptyList(), dots))
            shoot("$lang-home-ready", h.view)
            Prefs.room(true)
            h.update(HomePage.State(true, "", true, true, listOf(Place.LEFT), dots, 0.6f))
            shoot("$lang-home-vr", h.view)
            h.update(HomePage.State(true, "", false, true, emptyList(), dots))
            shoot("$lang-home-preview", h.view)
            Prefs.room(false)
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
        shoot("$lang-guide", GuidePage(k, { "Real Dex for Glasses 0.1.120, en\nsamsung SM-S947B, Android 17\nGlasses: RayNeo Air 4 Pro, 1920x1080@60" }) {}.view {})
        HoloDesk.pages = menus.holo()
        HoloDesk.info = { "38 °C" }
        dashboard(menus, k.c)
        for (i in HoloDesk.pages.indices) {
            HoloDesk.showPage(i)
            save("$lang-dash-$i", Bitmap.createBitmap(HoloDesk.width, HoloDesk.height, Bitmap.Config.ARGB_8888).also { HoloDesk.drawDashboard(Canvas(it)) })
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

    /** Tutte le tappe del tutorial, sopra alla vera prima pagina e dentro a una finestra vera. */
    private fun tour(lang: String) {
        val a = Robolectric.buildActivity(Activity::class.java).also { it.get().setTheme(android.R.style.Theme_DeviceDefault_NoActionBar) }.setup().get()
        val k = Kit(a)
        val home = HomePage(k, actions)
        val scroll = ScrollView(a).apply { addView(home.view) }
        val nav = k.text("Inizio      Impostazioni      Guida", 14f)
        val root = FrameLayout(a).apply {
            addView(k.column().apply {
                addView(scroll, LinearLayout.LayoutParams(Kit.MATCH, 0, 1f))
                addView(nav, LinearLayout.LayoutParams(Kit.MATCH, k.dp(64)))
            })
        }
        a.setContentView(root)
        var service = false
        val t = Tour(k, object : Tour.Host {
            override fun chooseLanguage() {}
            override fun service() = service
            override fun glasses() = false
            override fun running() = false
            override fun spots(): List<Tour.Spot> {
                home.touring = true
                home.update(HomePage.State(service, "", false, false, emptyList()))
                return home.spots(nav)
            }
            override fun reveal(v: View, then: () -> Unit) {
                scroll.post {
                    if (v !== nav) {
                        val r = Rect(0, 0, v.width, v.height)
                        scroll.offsetDescendantRectToMyCoords(v, r)
                        scroll.scrollTo(0, Tour.scrollFor(r.top, r.bottom, scroll.height, k.dp(20)))
                    }
                    scroll.post(then)
                }
            }
            override fun tourPair() {}
            override fun tourStart() {}
            override fun tourEnd() {}
        })
        root.addView(t, FrameLayout.LayoutParams(Kit.MATCH, Kit.MATCH))
        assertEquals(1 + Lesson.entries.size + 7 + 1, t.steps)
        for (i in 0 until t.steps) {
            t.show(i)
            // le animazioni si ripetono per sempre: si avanza di poco invece di aspettare che finiscano
            repeat(22) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(60)) }
            save("$lang-tour-%02d".format(i), Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) })
        }
        service = true
        t.refresh()
        assertTrue(t.back())
        t.show(0)
        assertFalse(t.back())
    }

    /** La scrivania dei telefoni senza DeX, come si vede negli occhiali (1600x900). */
    @Test
    @Config(qualifiers = "it-rIT-w1600dp-h900dp-land-mdpi")
    fun scrivania() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val pm = shadowOf(app.packageManager)
        for (n in listOf("Chrome", "YouTube", "Files", "Gallery", "Gmail", "Calculator", "Clock", "Maps", "Notes", "Photos", "Spotify", "Settings")) {
            val i = android.content.pm.ActivityInfo().apply { packageName = "app." + n.lowercase(); name = "Main"; nonLocalizedLabel = n; applicationInfo = android.content.pm.ApplicationInfo().also { it.packageName = packageName } }
            pm.addOrUpdateActivity(i)
            pm.addIntentFilterForActivity(android.content.ComponentName(i.packageName, "Main"), android.content.IntentFilter(android.content.Intent.ACTION_MAIN).apply { addCategory(android.content.Intent.CATEGORY_LAUNCHER) })
        }
        Prefs.deskRecent = "app.chrome,app.youtube,app.files,app.settings"
        DeskActivity.drawing = true
        try {
            val a = Robolectric.buildActivity(DeskActivity::class.java).setup().get()
            for (n in 0 until 20) { Thread.sleep(100); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }
            assertFalse(a.isFinishing)
            val v = a.window.decorView
            val b = Bitmap.createBitmap(1600, 900, Bitmap.Config.ARGB_8888)
            v.measure(MeasureSpec.makeMeasureSpec(1600, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(900, MeasureSpec.EXACTLY))
            v.layout(0, 0, 1600, 900)
            v.draw(Canvas(b))
            save("scrivania", b)
            val m = a.menuForTest()
            m.measure(MeasureSpec.makeMeasureSpec(800, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(680, MeasureSpec.EXACTLY))
            m.layout(0, 0, 800, 680)
            save("scrivania-app", Bitmap.createBitmap(800, 680, Bitmap.Config.ARGB_8888).also { m.draw(Canvas(it)) })
        } finally {
            DeskActivity.drawing = false
            Prefs.deskRecent = ""
        }
    }

    /** App e finestre finte: le icone vere ci sono solo sul telefono. */
    private fun dashboard(menus: Menus, c: Context) {
        HoloDesk.resources = c.resources
        HoloDesk.toggles = menus.quick()
        HoloDesk.slides = menus.slides()
        HoloDesk.dockStart = menus.dockStart()
        HoloDesk.dockEnd = menus.dockEnd()
        val names = listOf("Chrome", "YouTube", "Archivio", "Galleria", "Gmail", "Impostazioni", "Google Maps", "Calcolatrice", "Calendario", "Fotocamera", "Google Calendar", "Netflix", "Note", "Orologio", "Prime Video", "Spotify", "Telegram", "Google Keep", "WhatsApp", "Xbox").map { com.rayneodex.tr(it, mapOf("Archivio" to "Files", "Galleria" to "Gallery", "Impostazioni" to "Settings", "Calcolatrice" to "Calculator", "Calendario" to "Calendar", "Fotocamera" to "Camera", "Note" to "Notes", "Orologio" to "Clock")[it] ?: it) }
        val apps = names.mapIndexed { i, n ->
            val icon = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888)
            Canvas(icon).drawRoundRect(0f, 0f, 144f, 144f, 44f, 44f, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.HSVToColor(floatArrayOf(i * 47f % 360, 0.6f, 0.85f)) })
            DeskApp("p$i", "p$i/.A", n, icon)
        }
        HoloDesk.setApps(apps, apps.take(6))
        HoloDesk.windows = { apps.take(3).mapIndexed { i, a -> OpenWindow(a.name, a.icon, i == 0) {} } }
    }

    /** Ogni riquadro del menu del Cinema risponde al centro, e i bordi non si confondono. */
    @Test
    fun riquadriHolo() {
        HoloDesk.pages = Menus(host).holo()
        HoloDesk.cinemaPages = Menus(host).holoCinema()
        for (p in HoloDesk.pages + HoloDesk.cinemaPages) assertTrue(p.title, p.tiles.size <= 12)
        assertTrue(Menus(host).quick().size <= 9)
        HoloDesk.enterCinema(9, 1920, 1080)
        HoloDesk.showPage(0)
        assertTrue(HoloDesk.at(126f, 140f) == 0)
        assertTrue(HoloDesk.at(1074f, 140f) == 5)
        assertTrue(HoloDesk.at(126f, 290f) == 6)
        assertTrue(HoloDesk.at(300f, 405f) == 100)
        assertTrue(HoloDesk.at(5f, 140f) == -1)
        HoloDesk.leaveCinema()
    }

    /** La dashboard col puntatore: apre un'app, chiede conferma prima di fermare, muove il volume. */
    @Test
    @Config(qualifiers = "it-rIT-w411dp-h891dp-xhdpi")
    fun dashboardColPuntatore() {
        var volume = 0.2f
        val h = object : MenuHost by host {
            override val volumeLevel get() = volume
            override fun setVolume(v: Float) { volume = v }
            override fun stopDesktop() { stopped++ }
        }
        val menus = Menus(h)
        HoloDesk.post = { it() }
        HoloDesk.pages = menus.holo()
        dashboard(menus, ApplicationProvider.getApplicationContext<Context>())
        var opened = ""
        HoloDesk.openApp = { opened = it.name }
        HoloDesk.visible = true
        HoloDesk.drawDashboard(Canvas(Bitmap.createBitmap(1500, 800, Bitmap.Config.ARGB_8888)))
        fun press(b: com.rayneodex.desktop.Box) { HoloDesk.move(b.cx - HoloDesk.x, b.cy - HoloDesk.y); HoloDesk.click() }

        HoloDesk.show()
        press(DashLayout.app(1))
        assertEquals("YouTube", opened)
        assertTrue("si chiude aprendo un'app", !HoloDesk.open)

        HoloDesk.show()
        press(DashLayout.next)
        press(DashLayout.app(0))
        assertEquals("prima pagina: 6 recenti e 12 app", "Note", opened)

        HoloDesk.show()
        val v = DashLayout.slide(0)
        HoloDesk.move(v.cx - HoloDesk.x, v.cy - HoloDesk.y)
        HoloDesk.grab()
        assertEquals(0.5f, volume, 0.01f)
        HoloDesk.move(9000f, -300f)
        assertEquals("tenuta, segue anche fuori", 1f, volume, 0f)
        assertTrue(HoloDesk.drop())
        HoloDesk.move(-9000f, 0f)
        assertEquals("lasciata, non si muove più", 1f, volume, 0f)

        // cinque comandi, tre finestre, ferma, chiudi
        val deg = Prefs.panelDeg
        press(DashLayout.dock(3, 10))
        assertEquals("schermi più grandi", deg * 1.15f, Prefs.panelDeg, 0.01f)
        assertTrue("si può premere più volte", HoloDesk.open)
        press(DashLayout.dock(4, 10))
        assertEquals("e più piccoli", deg, Prefs.panelDeg, 0.01f)
        val stop = DashLayout.dock(8, 10)
        press(stop)
        assertEquals("un tocco solo non ferma il desktop", 0, stopped)
        assertTrue(HoloDesk.open)
        press(stop)
        assertEquals(1, stopped)
        HoloDesk.show()
        press(DashLayout.section(3, HoloDesk.pages.size))
        assertTrue("una sezione non chiude il menu", HoloDesk.open)
        press(DashLayout.dock(9, 10))
        assertTrue(!HoloDesk.open)
        HoloDesk.visible = false
    }

    /** Con la mano: ogni app si apre puntandola, la levetta si muove col pizzico tenuto e si lascia riaprendo le dita. */
    @Test
    @Config(qualifiers = "it-rIT-w411dp-h891dp-xhdpi")
    fun dashboardConLaMano() {
        var volume = 0f
        val menus = Menus(object : MenuHost by host {
            override val volumeLevel get() = volume
            override fun setVolume(v: Float) { volume = v }
        })
        HoloDesk.post = { it() }
        HoloDesk.pages = menus.holo()
        dashboard(menus, ApplicationProvider.getApplicationContext<Context>())
        var opened = ""
        HoloDesk.openApp = { opened = it.name }
        HoloDesk.visible = true
        val head = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        // il pannello è girato verso chi guarda, un grado e mezzo sotto
        val tilt = Math.toRadians(-1.5)
        val half = Math.tan(Math.toRadians(Prefs.menuDeg / 2.0))
        fun aim(x: Float, y: Float): Boolean {
            val u = (x / 750.0 - 1) * half
            val v = (1 - y / 400.0) * half * 800 / 1500
            val up = v * Math.cos(tilt) + Math.sin(tilt)
            val far = Math.cos(tilt) - v * Math.sin(tilt)
            return HoloDesk.point(Math.toDegrees(Math.atan2(u, far)).toFloat(), Math.toDegrees(Math.atan2(up, Math.hypot(u, far))).toFloat(), head)
        }
        val names = mutableListOf<String>()
        for (i in 0 until 18) {
            HoloDesk.show()
            val b = DashLayout.app(i)
            assertTrue(aim(b.cx, b.cy))
            assertEquals(b.cx, HoloDesk.x, 1f)
            assertEquals(b.cy, HoloDesk.y, 1f)
            HoloDesk.click()
            names += opened
        }
        assertEquals("le sei recenti e poi le prime dodici", 12, names.toSet().size)
        assertEquals(names.take(6), names.subList(6, 12))
        HoloDesk.show()
        assertFalse("fuori dal menu si lavora sul desktop", aim(1600f, 400f))
        val s = DashLayout.slide(0)
        aim(s.cx, s.cy)
        HoloDesk.click()
        assertTrue(HoloDesk.sliding)
        aim(s.r - 40f, s.cy)
        HoloDesk.repeat()
        assertTrue("segue la mano: $volume", volume > 0.95f)
        HoloDesk.drop()
        aim(s.cx, s.cy)
        HoloDesk.repeat()
        assertTrue("riaperte le dita, resta lì", volume > 0.95f)
        HoloDesk.close()
        HoloDesk.visible = false
    }

    /** Col 6DoF ci si sposta: il menu resta dov'è, e la mano lo trova lo stesso. */
    @Test
    fun menuGiustoAncheSpostandosi() {
        val menus = Menus(host)
        HoloDesk.post = { it() }
        HoloDesk.pages = menus.holo()
        dashboard(menus, ApplicationProvider.getApplicationContext<Context>())
        HoloDesk.visible = true
        val level = Prefs.neckLevel
        Prefs.neckLevel = 2
        fun eyes(yaw: Double, pitch: Double): FloatArray {
            // girando la testa gli occhi si spostano di una ventina di centimetri
            val a = Math.toRadians(yaw); val b = Math.toRadians(pitch)
            val r = doubleArrayOf(Math.cos(a), -Math.sin(a) * Math.sin(b), Math.sin(a) * Math.cos(b), 0.0, Math.cos(b), Math.sin(b), -Math.sin(a), -Math.cos(a) * Math.sin(b), Math.cos(a) * Math.cos(b))
            return FloatArray(3).also { com.rayneodex.pose.EyePosition.compute(FloatArray(9) { i -> r[i].toFloat() }, System.nanoTime(), it) }
        }
        val opened = eyes(50.0, 0.0)
        HoloDesk.show()
        val now = eyes(-60.0, 25.0)
        assertTrue("gli occhi si sono spostati davvero", Math.hypot((now[0] - opened[0]).toDouble(), (now[2] - opened[2]).toDouble()) > 0.2)
        val tilt = Math.toRadians(-1.5)
        val half = Math.tan(Math.toRadians(Prefs.menuDeg / 2.0))
        val head = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        for (i in 0 until 18) {
            val b = DashLayout.app(i)
            val u = (b.cx / 750.0 - 1) * half
            val v = (1 - b.cy / 400.0) * half * 800 / 1500
            val x = opened[0] - now[0] + HoloDesk.DIST * u
            val y = opened[1] - now[1] + HoloDesk.DIST * (v * Math.cos(tilt) + Math.sin(tilt))
            val far = -(opened[2] - now[2]) + HoloDesk.DIST * (Math.cos(tilt) - v * Math.sin(tilt))
            assertTrue(HoloDesk.point(Math.toDegrees(Math.atan2(x, far)).toFloat(), Math.toDegrees(Math.atan2(y, Math.hypot(x, far))).toFloat(), head))
            assertEquals(b.cx, HoloDesk.x, 1f)
            assertEquals(b.cy, HoloDesk.y, 1f)
        }
        HoloDesk.close()
        HoloDesk.visible = false
        Prefs.neckLevel = 0
        com.rayneodex.pose.EyePosition.compute(head, System.nanoTime(), FloatArray(3))
        Prefs.neckLevel = level
    }

    private var stopped = 0
}
