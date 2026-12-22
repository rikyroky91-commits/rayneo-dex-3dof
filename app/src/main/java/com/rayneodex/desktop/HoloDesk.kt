package com.rayneodex.desktop

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import com.rayneodex.Prefs
import com.rayneodex.hands.CameraSpot
import com.rayneodex.hands.HandAim
import com.rayneodex.hands.HandInput
import com.rayneodex.hands.HoloKeys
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
 * Holo Desk: il menu nello spazio, davanti agli schermi, con comandi e impostazioni rapide. Si apre col pulsante ☰ nella
 * barra di DeX, con quattro dita sul telefono o col palmo aperto; dentro si usa con mouse, touchpad o mani. Finché è aperto
 * il puntatore è suo. Per scrivere diventa una tastiera ([showKeyboard]), nel Cinema sta sopra al video ([enterCinema]). Lo stesso pannello mostra i messaggi ([hint]), per esempio l'allineamento delle mani.
 */
object HoloDesk {
    const val W = 1200
    const val H = 760
    /** Larghezza in gradi e distanza in metri: più vicino degli schermi, così in 3D sta davvero davanti. */
    const val DEG = 34f
    const val DIST = 1.5f
    /** La tastiera sta sotto allo sguardo, così si vede quello che si scrive. */
    private const val KEYS_TILT = -11f
    private const val COLS = 4
    private const val TOP = 132f
    private const val GAP = 18f
    private const val SIDE = 36f
    private const val TILE_H = 150f
    private const val TABS_H = 76f

    class Tile(val icon: String, val label: () -> String, val on: () -> Boolean = { false }, val close: Boolean = false, val run: () -> Unit)
    class Page(val title: String, val tiles: List<Tile>)
    /** Dove e come disegnare un'immagine del pannello: cambiando pannello non si mischiano. */
    class Frame(val image: Bitmap, val tilt: Float)

    /** Le riempie la schermata principale, che sa fare le cose. */
    @Volatile var pages: List<Page> = emptyList()
    /** Le stesse, durante un film. */
    @Volatile var cinemaPages: List<Page> = emptyList()
    private val book get() = if (flat != null) cinemaPages else pages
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
    @Volatile var yaw = 0f
        private set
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
    val height get() = if (keyboard) HoloKeys.H.toInt() else H
    private val tilt get() = if (keyboard) KEYS_TILT else 0f

    fun showKeyboard() {
        if (!visible || message != null) return
        yaw = if (flat != null) 0f else PoseHub.angles()?.get(0) ?: 0f
        layer = HoloKeys.LETTERS
        shift = false
        keys = HoloKeys.layout(layer, shift)
        hover = -1
        over = false
        keyboard = true
        x = W / 2f; y = height / 2f
        open = true
        redraw()
    }

    /** Android ha chiuso la sua tastiera. Se lo fa perché sono arrivati dei tasti, questa resta. */
    fun hideKeyboard() {
        if (keyboard && SystemClock.uptimeMillis() - pressedAt > 1500) close()
    }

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
    private fun scale(f: Flat) = (f.w * tan(Math.toRadians(DEG / 2.0)) / tan(Math.toRadians(Prefs.hfovDeg / 2.0)) / W).toFloat()

    private fun place(f: Flat, b: Bitmap) {
        if (!shown) return
        val k = scale(f)
        val w = (b.width * k).toInt()
        val h = (b.height * k).toInt()
        val big = Bitmap.createScaledBitmap(b, w, h, true)
        val top = if (b.height == H) (f.h - h) / 2 else f.h - h - 24
        val r = try { ShizukuBridge.service?.showPanel(f.display, (f.w - w) / 2, top, big) } catch (t: Throwable) { "$t" }
        if (r != "ok") Log.w("RayNeoDesk", "Holo Desk nel Cinema: $r")
        moveDot()
    }

    private fun moveDot() {
        val f = flat ?: return
        val k = scale(f)
        val on = modal || over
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
        if (!visible || message != null) return
        yaw = if (flat != null) 0f else PoseHub.angles()?.get(0) ?: 0f
        keyboard = false
        x = W / 2f; y = H / 2f
        hover = -1
        open = true
        redraw()
    }

    fun close() {
        open = false
        keyboard = false
        over = false
        frame = null
        clearPanel()
    }

    private fun clearPanel() {
        val f = flat ?: return
        handler.post { if (!shown) try { ShizukuBridge.service?.showPanel(f.display, 0, 0, null) } catch (_: Throwable) {} }
    }

    internal fun showPage(i: Int) { page = i }

    /** Messaggio al centro, con un cerchio da puntare; null = toglilo. */
    fun hint(text: String?) {
        message = text
        if (text != null) {
            open = false
            keyboard = false
            over = false
            yaw = 0f
        } else {
            frame = null
            clearPanel()
        }
        redraw()
    }

    fun move(dx: Float, dy: Float) {
        x = (x + dx * 0.9f).coerceIn(0f, W - 1f)
        y = (y + dy * 0.9f).coerceIn(0f, height - 1f)
        track()
    }

    /** Punto indicato da una mano, in gradi. Falso se è fuori dal pannello. */
    fun point(yawDeg: Float, pitchDeg: Float, head: FloatArray): Boolean {
        val f = flat
        if (f != null) {
            // attaccato alla testa: si conta sul display
            val uv = FloatArray(2)
            if (!HandAim.onView(yawDeg, pitchDeg, head, Prefs.hfovDeg, f.w.toFloat() / f.h, 0.05f, uv)) return false
            val k = scale(f)
            val top = if (keyboard) f.h - height * k - 24 else (f.h - height * k) / 2
            return land((uv[0] * f.w - (f.w - W * k) / 2) / k, (uv[1] * f.h - top) / k)
        }
        val a = Math.toRadians((yawDeg - yaw).toDouble())
        val p = Math.toRadians(pitchDeg.toDouble())
        val t = Math.toRadians(tilt.toDouble())
        // la tastiera è inclinata in basso: si raddrizza prima di intersecare
        val far = cos(a) * cos(p)
        val z = far * cos(t) + sin(p) * sin(t)
        if (z < 0.2) return false
        val half = tan(Math.toRadians(DEG / 2.0))
        val u = sin(a) * cos(p) / z / half
        val v = (sin(p) * cos(t) - far * sin(t)) / z / (half * height / W)
        return land(((u + 1) / 2 * W).toFloat(), ((1 - v) / 2 * height).toFloat())
    }

    private fun land(px: Float, py: Float): Boolean {
        if (px < -30f || px > W + 30f || py < -20f || py > height + 20f) return false
        x = px.coerceIn(0f, W - 1f)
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
        when (val h = at(x, y)) {
            -1 -> if (y < 90f && x > W - 110f) close()
            in 100..199 -> { page = h - 100; hover = -1; redraw() }
            else -> book.getOrNull(page)?.tiles?.getOrNull(h)?.let { t ->
                if (t.close) close()
                post {
                    t.run()
                    redraw()
                }
            }
        }
    }

    /** Rotella: cambia pagina. */
    fun scroll(v: Float) {
        if (keyboard || kotlin.math.abs(v) < 0.6f || book.isEmpty()) return
        page = (page + if (v < 0) 1 else -1).coerceIn(0, book.size - 1)
        redraw()
    }

    /** Riquadro sotto a un punto; 100 + n = linguetta n; -1 = niente. */
    fun at(px: Float, py: Float): Int {
        if (keyboard) return HoloKeys.at(keys, px, py)
        if (py > H - TABS_H - 20f) {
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

    fun redraw() {
        if (!shown) return
        handler.removeCallbacks(paint)
        handler.post(paint)
    }

    private val paint: Runnable = Runnable {
        if (!shown) return@Runnable
        val m = message
        val typing = keyboard && m == null
        val b = Bitmap.createBitmap(W, if (typing) HoloKeys.H.toInt() else H, Bitmap.Config.ARGB_8888)
        if (m != null) drawHint(Canvas(b), m) else if (typing) drawKeys(Canvas(b)) else drawMenu(Canvas(b))
        val f = flat
        if (f != null) place(f, b) else frame = Frame(b, if (typing) KEYS_TILT else 0f)
        schedule()
    }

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

    private fun panel(c: Canvas, l: Float, t: Float, r: Float, b: Float) {
        c.drawRoundRect(l, t, r, b, 44f, 44f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, t, 0f, b, Color.argb(242, 26, 30, 44), Color.argb(242, 14, 16, 26), Shader.TileMode.CLAMP)
        })
        c.drawRoundRect(l + 1.5f, t + 1.5f, r - 1.5f, b - 1.5f, 43f, 43f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 3f; color = Color.argb(150, 110, 160, 255)
        })
    }

    private fun drawHint(c: Canvas, m: String) {
        panel(c, 90f, 150f, W - 90f, H - 60f)
        // il cerchio sta al centro esatto: è il punto da indicare
        c.drawCircle(W / 2f, H / 2f, 46f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 9f; color = ACCENT })
        c.drawCircle(W / 2f, H / 2f, 9f, fill(Color.WHITE))
        fitted(c, m, W / 2f, 250f, W - 260f, text(46f, bold = true, align = Paint.Align.CENTER))
        fitted(
            c, when (Prefs.cameraSpot) {
                CameraSpot.BODY -> tr("Telefono addosso, camera posteriore libera e rivolta in avanti", "Phone on your chest, rear camera clear and facing forward")
                CameraSpot.REAR -> tr("Telefono davanti a te, camera posteriore verso di te", "Phone in front of you, rear camera facing you")
                else -> tr("Telefono davanti a te, schermo verso di te", "Phone in front of you, screen facing you")
            },
            W / 2f, H - 130f, W - 260f, text(32f, MUTED, align = Paint.Align.CENTER),
        )
    }

    fun drawKeys(c: Canvas) {
        panel(c, 0f, 0f, W.toFloat(), HoloKeys.H)
        for ((i, b) in keys.withIndex()) {
            val special = b.key.kind != HoloKeys.Kind.TEXT
            val lit = i == pressedKey && SystemClock.uptimeMillis() - pressedAt < 160 || shift && b.key.kind == HoloKeys.Kind.SHIFT
            c.drawRoundRect(b.l, b.t, b.r, b.b, 18f, 18f, fill(if (lit) ACCENT else if (special) Color.argb(255, 34, 38, 54) else Color.argb(255, 54, 60, 82)))
            if (i == hover) c.drawRoundRect(b.l + 2f, b.t + 2f, b.r - 2f, b.b - 2f, 16f, 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 5f; color = Color.WHITE
            })
            fitted(c, b.key.label, (b.l + b.r) / 2, (b.t + b.b) / 2 + 15f, b.r - b.l - 16f, text(44f, align = Paint.Align.CENTER))
        }
    }

    fun drawMenu(c: Canvas) {
        panel(c, 0f, 0f, W.toFloat(), H.toFloat())
        val now = Date()
        c.drawText(SimpleDateFormat("HH:mm", Locale.getDefault()).format(now), SIDE + 4f, 88f, text(64f, bold = true))
        c.drawText(SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(now), SIDE + 210f, 62f, text(28f))
        c.drawText(info(), SIDE + 210f, 98f, text(26f, MUTED))
        c.drawText("✕", W - 62f, 78f, text(44f, MUTED, align = Paint.Align.CENTER))

        val w = tileW()
        val tiles = book.getOrNull(page)?.tiles ?: emptyList()
        for ((i, t) in tiles.withIndex()) {
            val l = SIDE + (i % COLS) * (w + GAP)
            val top = TOP + (i / COLS) * (TILE_H + GAP)
            val on = t.on()
            c.drawRoundRect(l, top, l + w, top + TILE_H, 28f, 28f, fill(if (on) ACCENT else Color.argb(255, 44, 49, 68)))
            if (i == hover) c.drawRoundRect(l + 2f, top + 2f, l + w - 2f, top + TILE_H - 2f, 26f, 26f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 5f; color = Color.WHITE
            })
            fitted(c, t.icon, l + w / 2, top + 66f, w - 40f, text(48f, align = Paint.Align.CENTER))
            label(c, t.label(), l + w / 2, top + 106f, w - 28f)
        }
        val tw = (W - 2 * SIDE) / book.size.coerceAtLeast(1)
        for ((i, p) in book.withIndex()) {
            val l = SIDE + i * tw
            val top = H - TABS_H - 14f
            if (i == page) c.drawRoundRect(l + 6f, top, l + tw - 6f, top + TABS_H - 10f, 30f, 30f, fill(Color.argb(255, 62, 70, 98)))
            else if (hover == 100 + i) c.drawRoundRect(l + 6f, top, l + tw - 6f, top + TABS_H - 10f, 30f, 30f, fill(Color.argb(255, 40, 45, 62)))
            fitted(c, p.title, l + tw / 2, top + 44f, tw - 30f, text(30f, if (i == page) Color.WHITE else MUTED, i == page, Paint.Align.CENTER))
        }
    }

    private fun fitted(c: Canvas, s: String, x: Float, y: Float, room: Float, p: Paint) {
        val w = p.measureText(s)
        if (w > room) p.textSize *= room / w
        c.drawText(s, x, y, p)
    }

    /** Una o due righe. */
    private fun label(c: Canvas, s: String, x: Float, y: Float, room: Float) {
        val p = text(26f, align = Paint.Align.CENTER)
        if (p.measureText(s) <= room || ' ' !in s) return fitted(c, s, x, y + 8f, room, p)
        val cut = s.indices.filter { s[it] == ' ' }.minByOrNull { maxOf(p.measureText(s, 0, it), p.measureText(s, it + 1, s.length)) }!!
        p.textSize = 24f
        fitted(c, s.substring(0, cut), x, y, room, Paint(p))
        fitted(c, s.substring(cut + 1), x, y + 29f, room, Paint(p))
    }

    private val ACCENT = Color.rgb(47, 107, 255)
    private val MUTED = Color.rgb(170, 178, 200)
}
