package com.rayneodex.desktop

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.text.format.DateFormat
import android.util.Log
import android.view.KeyEvent
import com.rayneodex.Languages
import com.rayneodex.Prefs
import com.rayneodex.hands.CameraSpot
import com.rayneodex.hands.HandAim
import com.rayneodex.hands.HandInput
import com.rayneodex.hands.HoloKeys
import com.rayneodex.pose.EyePosition
import com.rayneodex.pose.PoseHub
import com.rayneodex.shizuku.ShizukuBridge
import com.rayneodex.tr
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Holo Desk: il menu nello spazio, davanti agli schermi, con app, comandi e impostazioni rapide ([DashLayout]). Si apre col pulsante ☰ nella
 * barra di DeX, con quattro dita sul telefono o tenendo fermo il pugno; dentro si usa con mouse, touchpad o mani. Finché è aperto
 * il puntatore è suo. Per scrivere diventa una tastiera ([showKeyboard]), nel Cinema sta sopra al video ([enterCinema]). Lo stesso pannello mostra i messaggi ([hint]), per esempio l'allineamento delle mani.
 */
object HoloDesk {
    /** Tastiera, messaggi e menu del Cinema. */
    const val W = 1200
    /** Nel Cinema resta basso: sopra al film deve coprire poco. */
    const val H = 440
    private const val HINT_H = 520
    private const val NOTE_H = 120
    /** Gradi sotto allo sguardo. */
    private const val NOTE_DOWN = 8f
    /** Larghezza in gradi: la tastiera è più grande perché i tasti sono piccoli. */
    const val MENU_DEG = 24f
    private const val KEYS_DEG = 34f
    /** Metri: più vicino degli schermi, così in 3D sta davvero davanti. */
    const val DIST = 1.5f
    /** La dashboard sta davanti allo sguardo, appena sotto: alta com'è, più in basso uscirebbe dalla vista. */
    private const val MENU_DOWN = 1.5f
    /** La tastiera sta sotto allo sguardo, così si vede quello che si scrive. */
    private const val KEYS_TILT = -11f
    private const val KEYS_DOWN = 7f
    private const val COLS = 6
    private const val TOP = 72f
    private const val GAP = 10f
    private const val SIDE = 36f
    private const val TILE_H = 138f
    private const val TABS_H = 64f

    /** [icon] = disegno, [image] = icona vera di un'app, [sure] = chiede conferma con un secondo tocco. */
    class Tile(
        val icon: Int, val label: () -> String, val on: () -> Boolean = { false }, val close: Boolean = false,
        val sure: Boolean = false, val image: () -> Bitmap? = { null }, val run: () -> Unit,
    )
    /** [apps] = la griglia delle app al posto dei comandi. */
    class Page(val title: String, val icon: Int, val tiles: List<Tile>, val apps: Boolean = false)
    class Dock(val tile: Tile?, val window: OpenWindow? = null)
    /** Dove e come disegnare un'immagine del pannello: cambiando pannello non si mischiano. */
    class Frame(val image: Bitmap, val tilt: Float, val deg: Float)

    /** Le riempie la schermata principale, che sa fare le cose. */
    @Volatile var pages: List<Page> = emptyList()
    /** Le stesse, durante un film. */
    @Volatile var cinemaPages: List<Page> = emptyList()
    private val book get() = if (flat != null) cinemaPages else pages
    /** Impostazioni rapide della dashboard. */
    @Volatile var toggles: List<Tile> = emptyList()
    @Volatile var slides: List<Slide> = emptyList()
    /** Comandi a sinistra e a destra delle finestre aperte. */
    @Volatile var dockStart: List<Tile> = emptyList()
    @Volatile var dockEnd: List<Tile> = emptyList()
    @Volatile var windows: () -> List<OpenWindow> = { emptyList() }
    @Volatile var openApp: (DeskApp) -> Unit = {}
    /** Si sta aprendo: è il momento di controllare se ci sono app nuove. */
    @Volatile var onShow: () -> Unit = {}
    private var apps: List<DeskApp> = emptyList()
    private var recent: List<DeskApp> = emptyList()
    private var appPage = 0
    private var dock: List<Dock> = emptyList()
    private var asked: Tile? = null
    private var askedAt = 0L
    /** Levetta tenuta, -1 = nessuna. */
    private var held = -1
    private var pagedAt = 0L

    /** Icone e caratteri: li dà la schermata principale. */
    @Volatile var resources: Resources? = null
        set(v) { field = v; brush = v?.let { HoloPaint(it) } }
    private var brush: HoloPaint? = null

    /** La dashboard intera; nel Cinema, con la tastiera e coi messaggi il pannello è quello piccolo. */
    private val dash get() = flat == null && !keyboard && message == null
    val width get() = if (dash) DashLayout.W else W

    fun setApps(all: List<DeskApp>, lately: List<DeskApp>) {
        apps = all
        recent = lately.take(DashLayout.COLS)
        redraw()
    }
    /** Riga in alto: batteria, temperatura... */
    @Volatile var info: () -> String = { "" }
    /** Esegue un comando sul thread dell'interfaccia. */
    @Volatile var post: (() -> Unit) -> Unit = {}
    /** C'è un renderer che lo può mostrare (non nel Cinema). */
    @Volatile var visible = false

    @Volatile var open = false
        private set
    @Volatile var message: String? = null
        private set
    /** Il messaggio è solo un avviso in basso: intanto tutto il resto si usa. */
    @Volatile private var soft = false
    private var noteTilt = 0f
    val blocking get() = message != null && !soft
    @Volatile var yaw = 0f
        private set
    /** Dov'erano gli occhi aprendolo: sta davanti a loro anche se ci si è allontanati dal centro (6DoF). */
    val from = FloatArray(3)
    private val eye = FloatArray(3)
    @Volatile var x = W / 2f
        private set
    @Volatile var y = H / 2f
        private set
    private var page = 0
    private var hover = -1

    // ------------------------------------------------------------------ tastiera

    /** Al posto del menu c'è la tastiera: sta in basso e fuori da lei il desktop resta usabile. */
    @Volatile var keyboard = false
        private set
    /** Una mano la sta indicando. */
    @Volatile var over = false
        private set
    private var layer = HoloKeys.LETTERS
    private var shift = false
    @Volatile private var keys = HoloKeys.layout(layer, shift)
    /**
     * Il puntatore è del pannello, il desktop aspetta. Con le mani la tastiera lascia libero il resto; mouse e touchpad hanno
     * un puntatore solo, quindi finché è aperta scrivono lì: si chiude col suo ✕ o col clic destro.
     */
    val modal get() = open && (!keyboard || !HandInput.enabled)
    /** Il puntatore ora sta qui e non sul desktop. Con le mani solo se ci è sopra. */
    val takes get() = over || (modal && !HandInput.inView())
    val height get() = if (keyboard) HoloKeys.H.toInt() else if (dash) DashLayout.H else H
    private var menuTilt = 0f
    private val tilt get() = if (keyboard) keysTilt else menuTilt
    @Volatile private var keysTilt = KEYS_TILT
    /** Inclinazione della tastiera guardando a [pitch] gradi: subito sotto a quel punto, che resta scoperto; l'ultima fila sporge di poco dalla vista. */
    internal fun keysTilt(pitch: Float) = (pitch - KEYS_DOWN).coerceIn(-30f, 5f)
    private val deg get() = if (keyboard) KEYS_DEG else if (dash) Prefs.menuDeg else MENU_DEG

    /** Da 0 a 1 mentre compare: per il disegno 3D. */
    val fade: Float get() = ((SystemClock.uptimeMillis() - shownAt) / 170f).coerceIn(0f, 1f).let { 1 - (1 - it) * (1 - it) }
    @Volatile private var shownAt = 0L

    fun showKeyboard() {
        if (soft) hint(null)
        if (!visible || message != null) return
        val gaze = if (flat != null) null else PoseHub.angles()
        yaw = gaze?.get(0) ?: 0f
        // sotto a dove si guarda, non a un'altezza fissa: toccando un campo in alto ne spuntava solo il bordo (2026-12-29)
        keysTilt = keysTilt(gaze?.get(1) ?: 0f)
        EyePosition.last(from)
        layer = HoloKeys.LETTERS
        shift = false
        keys = HoloKeys.layout(layer, shift)
        hover = -1
        over = false
        entered = false
        typed = 0
        keyboard = true
        x = W / 2f; y = height / 2f
        open = true
        redraw()
    }

    /**
     * Android ha chiuso la sua tastiera. Se lo fa perché sono arrivati dei tasti, questa resta; dopo Invio invece il campo non c'è più: nella prova del
     * 2026-12-29 è rimasta davanti allo schermo per un minuto dopo la ricerca, e i pizzichi premevano tasti a vuoto.
     */
    fun hideKeyboard() {
        if (!keyboard || (!entered && SystemClock.uptimeMillis() - pressedAt <= 1500)) return
        Log.i("RayNeoDesk", "tastiera: chiusa ${if (entered) "dopo Invio" else "con quella del telefono"}, $typed tasti")
        close()
    }

    /** L'ultimo tasto era Invio. */
    private var entered = false
    /** Quanti tasti, per il registro: mai quali. */
    private var typed = 0

    /** Chiusa col suo ✕: va chiusa anche quella del telefono, altrimenti ritoccando il campo non torna. */
    @Volatile var onHide: () -> Unit = {}

    /** La mano ha lasciato la tastiera. */
    fun leave() {
        if (!over) return
        over = false
        if (hover >= 0) { hover = -1; redraw() }
        moveDot()
    }

    private fun press(i: Int) {
        val k = keys.getOrNull(i)?.key ?: return
        entered = k.kind == HoloKeys.Kind.ENTER
        typed++
        when (k.kind) {
            HoloKeys.Kind.TEXT -> {
                Typing.text(k.label)
                if (shift) shift = false
                if (layer == HoloKeys.ACCENTS) layer = HoloKeys.LETTERS
            }
            HoloKeys.Kind.SHIFT -> shift = !shift
            HoloKeys.Kind.LAYER -> layer = k.to
            HoloKeys.Kind.DELETE -> Typing.key(KeyEvent.KEYCODE_DEL)
            HoloKeys.Kind.ENTER -> Typing.key(KeyEvent.KEYCODE_ENTER)
            HoloKeys.Kind.LEFT -> Typing.key(KeyEvent.KEYCODE_DPAD_LEFT)
            HoloKeys.Kind.RIGHT -> Typing.key(KeyEvent.KEYCODE_DPAD_RIGHT)
            HoloKeys.Kind.TAB -> Typing.key(KeyEvent.KEYCODE_TAB)
            HoloKeys.Kind.HIDE -> { close(); post { onHide() }; return }
        }
        keys = HoloKeys.layout(layer, shift)
        pressedKey = i
        pressedAt = SystemClock.uptimeMillis()
        redraw()
    }

    private var pressedKey = -1
    private var pressedAt = 0L

    /** Pizzico tenuto su Cancella o sulle frecce. */
    fun repeat() {
        if (held >= 0) return slideTo(x)
        if (!keyboard || !over) return
        val i = at(x, y)
        if (i != pressedKey || keys.getOrNull(i)?.key?.repeats != true) return
        if (SystemClock.uptimeMillis() - pressedAt > 450) {
            press(i)
            pressedAt -= 370 // poi una ogni 80 ms
        }
    }

    // ------------------------------------------------------------------ nel Cinema

    private class Flat(val display: Int, val w: Int, val h: Int)

    /** Durante un film non c'è il disegno 3D: il pannello sta fermo davanti agli occhi, sopra al video. */
    @Volatile private var flat: Flat? = null
    val inCinema get() = flat != null

    fun enterCinema(display: Int, w: Int, h: Int) {
        close()
        flat = Flat(display, w, h)
        page = 0
        visible = true
        redraw() // un messaggio aperto passa da uno all'altro
    }

    fun leaveCinema() {
        val f = flat ?: return
        close()
        flat = null
        page = 0
        visible = false
        // anche con un messaggio ancora aperto: da qui in poi lo disegna il 3D
        handler.post { try { ShizukuBridge.service?.showPanel(f.display, 0, 0, null) } catch (_: Throwable) {} }
        redraw()
    }

    /** Pixel del display per ogni pixel del pannello. */
    private fun scale(f: Flat) = (f.w * tan(Math.toRadians(deg / 2.0)) / tan(Math.toRadians(Prefs.hfovDeg / 2.0)) / W).toFloat()

    /** Dove comincia, dall'alto: menu e tastiera in basso, il cerchio da puntare al centro esatto. */
    private fun topOf(f: Flat, h: Float) = if (message != null) (f.h - h) / 2 else f.h - h - if (keyboard) 24 else 70

    private fun place(f: Flat, b: Bitmap) {
        if (!shown) return
        val k = scale(f)
        val w = (b.width * k).toInt()
        val h = (b.height * k).toInt()
        val big = Bitmap.createScaledBitmap(b, w, h, true)
        val top = topOf(f, h.toFloat()).toInt()
        val r = try { ShizukuBridge.service?.showPanel(f.display, (f.w - w) / 2, top, big) } catch (t: Throwable) { "$t" }
        if (r != "ok") Log.w("RayNeoDesk", "Holo Desk nel Cinema: $r")
        moveDot()
    }

    private fun moveDot() {
        val f = flat ?: return
        val k = scale(f)
        val on = takes
        try { ShizukuBridge.service?.movePanelDot(if (on) x * k else -100f, y * k) } catch (_: Throwable) {}
    }

    /** Ultima immagine pronta; il renderer la carica quando cambia. */
    @Volatile var frame: Frame? = null
        private set
    val shown get() = open || message != null

    private val thread by lazy { HandlerThread("holo-desk").apply { start() } }
    private val handler by lazy { Handler(thread.looper) }

    fun toggle() = if (modal) close() else show()

    fun show() {
        if (soft) hint(null)
        if (!visible || message != null) return
        val gaze = if (flat != null) null else PoseHub.angles()
        yaw = gaze?.get(0) ?: 0f
        menuTilt = ((gaze?.get(1) ?: 0f) - MENU_DOWN).coerceIn(-32f, 15f)
        EyePosition.last(from)
        keyboard = false
        page = 0
        appPage = 0
        held = -1
        asked = null
        x = width / 2f; y = height / 2f
        hover = -1
        open = true
        post { onShow() }
        redraw()
    }

    fun close() {
        open = false
        keyboard = false
        over = false
        drop()
        frame = null
        clearPanel()
    }

    private fun clearPanel() {
        val f = flat ?: return
        handler.post { if (!shown) try { ShizukuBridge.service?.showPanel(f.display, 0, 0, null) } catch (_: Throwable) {} }
    }

    internal fun showPage(i: Int) { page = i }

    /** L'avviso [text] si sta vedendo. */
    fun noted(text: String) = soft && message == text

    /** Avviso in basso, dove si sta guardando; null = toglilo. Con un menu aperto o l'allineamento delle mani si aspetta. */
    fun note(text: String?, down: Float = NOTE_DOWN) {
        if (text == null) return if (soft) hint(null) else Unit
        if (!visible || open || blocking) return
        val gaze = if (flat != null) null else PoseHub.angles()
        val to = gaze?.get(0) ?: 0f
        val off = Math.IEEEremainder((to - yaw).toDouble(), 360.0)
        if (soft && message == text && kotlin.math.abs(off) < 16) return
        soft = true
        message = text
        yaw = to
        noteTilt = ((gaze?.get(1) ?: 0f) - down).coerceIn(-40f, 20f)
        EyePosition.last(from)
        redraw()
    }

    /** Messaggio al centro, con un cerchio da puntare; null = toglilo. */
    fun hint(text: String?) {
        soft = false
        message = text
        if (text != null) {
            open = false
            keyboard = false
            over = false
            yaw = 0f
            EyePosition.last(from)
        } else {
            frame = null
            clearPanel()
        }
        redraw()
    }

    fun move(dx: Float, dy: Float) {
        x = (x + dx).coerceIn(0f, width - 1f)
        y = (y + dy).coerceIn(0f, height - 1f)
        if (held >= 0) slideTo(x) else track()
    }

    /** Punto indicato da una mano, in gradi. Falso se è fuori dal pannello. */
    fun point(yawDeg: Float, pitchDeg: Float, head: FloatArray): Boolean {
        val f = flat
        if (f != null) {
            // attaccato alla testa: si conta sul display
            val uv = FloatArray(2)
            if (!HandAim.onView(yawDeg, pitchDeg, head, Prefs.hfovDeg, f.w.toFloat() / f.h, 0.05f, uv)) return false
            val k = scale(f)
            val top = topOf(f, height * k)
            return land((uv[0] * f.w - (f.w - W * k) / 2) / k, (uv[1] * f.h - top) / k)
        }
        val a = Math.toRadians((yawDeg - yaw).toDouble())
        val p = Math.toRadians(pitchDeg.toDouble())
        val t = Math.toRadians(tilt.toDouble())
        // la tastiera è inclinata in basso: si raddrizza prima di intersecare
        val far = cos(a) * cos(p)
        val z = far * cos(t) + sin(p) * sin(t)
        if (z < 0.2) return false
        // gli occhi intanto possono essersi spostati: stessi assi, stesso raddrizzamento
        EyePosition.last(eye)
        val ex = eye[0] - from[0]; val ey = eye[1] - from[1]; val ez = eye[2] - from[2]
        val y0 = Math.toRadians(yaw.toDouble())
        val ahead = ex * sin(y0) - ez * cos(y0)
        val reach = (DIST - (ahead * cos(t) + ey * sin(t))) / z / DIST
        if (reach < 0.1) return false
        val half = tan(Math.toRadians(deg / 2.0))
        val u = (sin(a) * cos(p) * reach + (ex * cos(y0) + ez * sin(y0)) / DIST) / half
        val v = ((sin(p) * cos(t) - far * sin(t)) * reach + (ey * cos(t) - ahead * sin(t)) / DIST) / (half * height / width)
        return land(((u + 1) / 2 * width).toFloat(), ((1 - v) / 2 * height).toFloat())
    }

    private fun land(px: Float, py: Float): Boolean {
        if (px < -30f || px > width + 30f || py < -20f || py > height + 20f) return false
        x = px.coerceIn(0f, width - 1f)
        y = py.coerceIn(0f, height - 1f)
        over = true
        track()
        return true
    }

    private fun track() {
        moveDot()
        val h = at(x, y)
        if (h == hover) return
        hover = h
        redraw()
    }

    fun click() {
        if (keyboard) return press(at(x, y))
        held = -1
        val hit = at(x, y)
        Log.i("RayNeoDesk", "menu: tocco %.0f,%.0f = %d (sezione %d, pagina %d)".format(x, y, hit, page, appPage))
        when (val h = hit) {
            -1 -> if (!dash && y < TOP && x > W - 110f) close()
            in DashLayout.SECTION until DashLayout.TOGGLE -> { page = h - DashLayout.SECTION; appPage = 0; hover = -1; redraw() }
            in DashLayout.TOGGLE until DashLayout.SLIDE -> run(toggles.getOrNull(h - DashLayout.TOGGLE))
            in DashLayout.SLIDE until DashLayout.DOCK -> { held = h - DashLayout.SLIDE; slideTo(x) }
            in DashLayout.DOCK until DashLayout.PREV -> {
                val d = dock.getOrNull(h - DashLayout.DOCK) ?: return
                if (d.window != null) { close(); post { d.window.run() } } else run(d.tile)
            }
            DashLayout.PREV -> turn(-1)
            DashLayout.NEXT -> turn(1)
            in DashLayout.APP..DashLayout.APP + DashLayout.PER_PAGE -> slots()?.getOrNull(h - DashLayout.APP)?.let { a -> close(); post { openApp(a) } }
            else -> run(book.getOrNull(page)?.tiles?.getOrNull(h))
        }
    }

    private fun run(t: Tile?) {
        if (t == null) return
        val now = SystemClock.uptimeMillis()
        if (t.sure && (asked !== t || now - askedAt > 4000)) {
            asked = t
            askedAt = now
            return redraw()
        }
        asked = null
        if (t.close) close()
        post {
            t.run()
            redraw()
        }
    }

    /** Mouse o dito premuti e tenuti: serve alle levette. */
    fun grab() { if (dash && at(x, y) in DashLayout.SLIDE until DashLayout.DOCK) click() }

    val sliding get() = held >= 0

    /** Lasciati. Vero se si stava muovendo una levetta: allora non è un clic. */
    fun drop(): Boolean {
        if (held < 0) return false
        held = -1
        post { Prefs.save() } // una volta sola, non a ogni movimento
        return true
    }

    private fun slideTo(px: Float) {
        val i = held
        val s = slides.getOrNull(i) ?: return
        val v = DashLayout.value(i, px)
        post { s.set(v); redraw() }
    }

    private fun slots(): List<DeskApp?>? = if (dash && book.getOrNull(page)?.apps == true) DashLayout.slots(apps, recent, appPage) else null

    private fun turn(by: Int) {
        appPage = (appPage + by).coerceIn(0, DashLayout.pages(apps.size, recent.size) - 1)
        hover = -1
        redraw()
    }

    /** Rotella: cambia pagina delle app, o sezione. */
    fun scroll(v: Float) {
        if (keyboard || kotlin.math.abs(v) < 0.6f || book.isEmpty()) return
        if (dash) {
            // una girata di rotella sono tanti scatti: una pagina alla volta
            val now = SystemClock.uptimeMillis()
            if (now - pagedAt < 220) return
            pagedAt = now
        }
        val by = if (v < 0) 1 else -1
        if (slots() != null) return turn(by)
        page = (page + by).coerceIn(0, book.size - 1)
        redraw()
    }

    /** Riquadro sotto a un punto; 100 + n = linguetta n; -1 = niente. */
    fun at(px: Float, py: Float): Int {
        if (keyboard) return HoloKeys.at(keys, px, py)
        if (dash) return DashLayout.at(px, py, book.size, book.getOrNull(page)?.tiles?.size ?: 0, slots(), DashLayout.pages(apps.size, recent.size), toggles.size, slides.size, dock.size)
        if (py > H - TABS_H - 8f) {
            if (book.isEmpty()) return -1
            val w = (W - 2 * SIDE) / book.size
            val i = ((px - SIDE) / w).toInt()
            return if (px >= SIDE && i in book.indices) 100 + i else -1
        }
        val w = tileW()
        val c = ((px - SIDE) / (w + GAP)).toInt()
        val r = ((py - TOP) / (TILE_H + GAP)).toInt()
        if (px < SIDE || py < TOP || c !in 0 until COLS) return -1
        if (px - SIDE - c * (w + GAP) > w || py - TOP - r * (TILE_H + GAP) > TILE_H) return -1
        val i = r * COLS + c
        return if (i < (book.getOrNull(page)?.tiles?.size ?: 0)) i else -1
    }

    private fun tileW() = (W - 2 * SIDE - (COLS - 1) * GAP) / COLS

    /** Con le mani il menu si chiude col pugno; col mouse serve un pulsante, e sta in fondo alla barra. */
    private fun refreshDock() {
        val open = try { windows() } catch (_: Throwable) { emptyList() }
        val room = (DOCK_MAX - dockStart.size - dockEnd.size).coerceAtLeast(0)
        dock = dockStart.map { Dock(it) } + open.take(room).map { Dock(null, it) } + dockEnd.map { Dock(it) }
    }

    fun redraw() {
        if (!shown) return
        stale = true
        handler.removeCallbacks(paint)
        handler.post(paint)
    }

    private val paint: Runnable = Runnable {
        if (!shown) return@Runnable
        val m = message
        val typing = keyboard && m == null
        val f = flat
        if (dash) {
            refreshDock()
            // un'immagine grande si rifà solo se è cambiato qualcosa: ogni secondo sarebbe calore per niente
            val s = state()
            val look = look(s)
            if (stale || look != drawn || frame == null) {
                stale = false
                drawn = look
                val b = Bitmap.createBitmap(DashLayout.W, DashLayout.H, Bitmap.Config.ARGB_8888)
                brush?.dashboard(Canvas(b), s)
                show(Frame(b, menuTilt, Prefs.menuDeg))
            }
            return@Runnable schedule()
        }
        val b = Bitmap.createBitmap(W, if (typing) HoloKeys.H.toInt() else if (m != null) (if (soft) NOTE_H else HINT_H) else H, Bitmap.Config.ARGB_8888)
        if (m != null && soft) drawNote(Canvas(b), m) else if (m != null) drawHint(Canvas(b), m) else if (typing) drawKeys(Canvas(b)) else drawMenu(Canvas(b))
        if (f != null) place(f, b) else show(Frame(b, if (typing) keysTilt else if (m != null) (if (soft) noteTilt else 0f) else menuTilt, if (typing) KEYS_DEG else MENU_DEG))
        schedule()
    }

    @Volatile private var stale = true
    private var drawn = ""

    private fun show(f: Frame) {
        // chiuso mentre si disegnava: non deve ricomparire
        if (!shown) return
        if (frame == null) shownAt = SystemClock.uptimeMillis()
        frame = f
    }

    private fun state(): DashState {
        val now = Date()
        if (asked != null && SystemClock.uptimeMillis() - askedAt > 4000) asked = null
        return DashState(
            book, page, hover, slots().orEmpty(), recent.isNotEmpty(), appPage, DashLayout.pages(apps.size, recent.size), toggles, slides, dock,
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(now), SimpleDateFormat(DateFormat.getBestDateTimePattern(Languages.locale, "EEEdMMM"), Languages.locale).format(now), info(), asked,
        )
    }

    private fun look(s: DashState) = buildString {
        append(s.time).append(s.date).append(s.status).append(s.asked != null)
        for (t in s.toggles + s.sections.getOrNull(s.section)?.tiles.orEmpty()) append(t.label()).append(t.on())
        for (v in s.slides) append(v.show()).append((v.get() * 200).toInt())
        for (d in s.dock) append(d.window?.name).append(d.window?.front)
    }

    /** Per i test. */
    internal fun drawDashboard(c: Canvas) { refreshDock(); brush?.dashboard(c, state()) }

    /** L'orologio va avanti. */
    private fun schedule() {
        handler.postDelayed(paint, 1000)
    }

    // ------------------------------------------------------------------ disegno

    private fun fill(c: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c }
    private fun text(size: Float, c: Int = Color.WHITE, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = c; textSize = size; textAlign = align
            typeface = if (bold) Typeface.create("sans-serif-medium", Typeface.BOLD) else Typeface.create("sans-serif", Typeface.NORMAL)
        }

    private fun panel(c: Canvas, l: Float, t: Float, r: Float, b: Float, round: Float = 40f) {
        c.drawRoundRect(l, t, r, b, round, round, fill(Color.argb(232, 26, 15, 10)))
        c.drawRoundRect(l + 1f, t + 1f, r - 1f, b - 1f, round, round, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 2f; color = Color.argb(110, 226, 170, 108)
        })
    }

    /** Solo il cerchio e, sotto, cosa fare e cosa vede la camera: il resto del desktop resta visibile. */
    fun drawNote(c: Canvas, m: String) {
        panel(c, 60f, 6f, W - 60f, NOTE_H - 6f)
        fitted(c, m, W / 2f, NOTE_H / 2f + 13f, W - 200f, text(38f, bold = true, align = Paint.Align.CENTER))
    }

    fun drawHint(c: Canvas, m: String) {
        val cy = HINT_H / 2f // il cerchio sta al centro esatto: è il punto da indicare
        c.drawCircle(W / 2f, cy, 44f, fill(Color.argb(150, 26, 15, 10)))
        c.drawCircle(W / 2f, cy, 44f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 8f; color = ACCENT })
        c.drawCircle(W / 2f, cy, 9f, fill(Color.WHITE))
        panel(c, 150f, cy + 66f, W - 150f, HINT_H - 6f)
        val room = W - 360f
        fitted(c, m, W / 2f, cy + 118f, room, text(36f, bold = true, align = Paint.Align.CENTER))
        fitted(c, HandInput.guide, W / 2f, cy + 168f, room, text(32f, GUIDE, align = Paint.Align.CENTER))
        fitted(
            c, when (Prefs.cameraSpot) {
                CameraSpot.BODY -> tr("Telefono addosso, camera posteriore libera e rivolta in avanti", "Phone on your chest, rear camera clear and facing forward")
                CameraSpot.REAR -> tr("Telefono fermo davanti a te, camera posteriore verso di te", "Phone still in front of you, rear camera facing you")
                else -> tr("Telefono fermo davanti a te, schermo verso il viso", "Phone still in front of you, screen facing you")
            },
            W / 2f, cy + 214f, room, text(26f, MUTED, align = Paint.Align.CENTER),
        )
    }

    fun drawKeys(c: Canvas) {
        panel(c, 0f, 0f, W.toFloat(), HoloKeys.H)
        for ((i, b) in keys.withIndex()) {
            val special = b.key.kind != HoloKeys.Kind.TEXT
            val lit = i == pressedKey && SystemClock.uptimeMillis() - pressedAt < 160 || shift && b.key.kind == HoloKeys.Kind.SHIFT
            c.drawRoundRect(b.l, b.t, b.r, b.b, 18f, 18f, fill(if (lit) ACCENT else if (special) Color.argb(255, 38, 28, 24) else Color.argb(255, 62, 47, 40)))
            if (i == hover) c.drawRoundRect(b.l + 2f, b.t + 2f, b.r - 2f, b.b - 2f, 16f, 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 5f; color = Color.WHITE
            })
            fitted(c, b.key.label, (b.l + b.r) / 2, (b.t + b.b) / 2 + 15f, b.r - b.l - 16f, text(44f, align = Paint.Align.CENTER))
        }
    }

    fun drawMenu(c: Canvas) {
        panel(c, 0f, 0f, W.toFloat(), H.toFloat())
        c.drawText(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()), SIDE + 8f, 50f, text(34f, bold = true))
        fitted(c, info(), W / 2f, 48f, W - 460f, text(24f, MUTED, align = Paint.Align.CENTER))
        c.drawText("✕", W - 58f, 50f, text(34f, MUTED, align = Paint.Align.CENTER))

        val w = tileW()
        val tiles = book.getOrNull(page)?.tiles ?: emptyList()
        for ((i, t) in tiles.withIndex()) {
            val l = SIDE + (i % COLS) * (w + GAP)
            val top = TOP + (i / COLS) * (TILE_H + GAP)
            val mid = l + w / 2
            if (i == hover) c.drawRoundRect(l, top, l + w, top + TILE_H, 24f, 24f, fill(Color.argb(56, 255, 255, 255)))
            c.drawCircle(mid, top + 42f, 34f, fill(if (t.on()) ACCENT else Color.argb(255, 66, 50, 42)))
            brush?.icon(c, t.icon, mid, top + 42f, 38f, Color.WHITE)
            label(c, t.label(), mid, top + 102f, w - 14f)
        }
        val tw = (W - 2 * SIDE) / book.size.coerceAtLeast(1)
        for ((i, p) in book.withIndex()) {
            val l = SIDE + i * tw
            val top = H - TABS_H - 4f
            if (i == page || hover == 100 + i)
                c.drawRoundRect(l + 6f, top, l + tw - 6f, top + TABS_H - 10f, 27f, 27f, fill(Color.argb(if (i == page) 60 else 30, 255, 255, 255)))
            fitted(c, p.title, l + tw / 2, top + 36f, tw - 34f, text(25f, if (i == page) Color.WHITE else MUTED, i == page, Paint.Align.CENTER))
        }
    }

    private fun fitted(c: Canvas, s: String, x: Float, y: Float, room: Float, p: Paint) {
        val w = p.measureText(s)
        if (w > room) p.textSize *= room / w
        c.drawText(s, x, y, p)
    }

    /** Una o due righe. */
    private fun label(c: Canvas, s: String, x: Float, y: Float, room: Float) {
        val p = text(23f, align = Paint.Align.CENTER)
        if (p.measureText(s) <= room || ' ' !in s) return fitted(c, s, x, y, room, p)
        val cut = s.indices.filter { s[it] == ' ' }.minByOrNull { maxOf(p.measureText(s, 0, it), p.measureText(s, it + 1, s.length)) }!!
        fitted(c, s.substring(0, cut), x, y, room, Paint(p))
        fitted(c, s.substring(cut + 1), x, y + 25f, room, Paint(p))
    }

    /** Posti nella barra: di più non entrano nella larghezza del menu. */
    private const val DOCK_MAX = 15
    private val ACCENT = Color.rgb(168, 88, 32)
    private val GUIDE = Color.rgb(255, 200, 130)
    private val MUTED = Color.rgb(214, 194, 174)
}
