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
import com.rayneodex.pose.PoseHub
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
 * il puntatore è suo. Lo stesso pannello mostra i messaggi ([hint]), per esempio l'allineamento delle mani.
 */
object HoloDesk {
    const val W = 1200
    const val H = 760
    /** Larghezza in gradi e distanza in metri: più vicino degli schermi, così in 3D sta davvero davanti. */
    const val DEG = 34f
    const val DIST = 1.5f
    private const val COLS = 4
    private const val TOP = 132f
    private const val GAP = 18f
    private const val SIDE = 36f
    private const val TILE_H = 150f
    private const val TABS_H = 76f

    class Tile(val icon: String, val label: () -> String, val on: () -> Boolean = { false }, val close: Boolean = false, val run: () -> Unit)
    class Page(val title: String, val tiles: List<Tile>)

    /** Le riempie la schermata principale, che sa fare le cose. */
    @Volatile var pages: List<Page> = emptyList()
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

    /** Ultima immagine pronta; il renderer la carica quando cambia. */
    @Volatile var image: Bitmap? = null
        private set
    val shown get() = open || message != null

    private val thread by lazy { HandlerThread("holo-desk").apply { start() } }
    private val handler by lazy { Handler(thread.looper) }

    fun toggle() = if (open) close() else show()

    fun show() {
        if (!visible || message != null) return
        yaw = PoseHub.angles()?.get(0) ?: 0f
        x = W / 2f; y = H / 2f
        hover = -1
        open = true
        redraw()
    }

    fun close() {
        open = false
    }

    internal fun showPage(i: Int) { page = i }

    /** Messaggio al centro, con un cerchio da puntare; null = toglilo. */
    fun hint(text: String?) {
        message = text
        if (text != null) {
            open = false
            yaw = 0f
        }
        redraw()
    }

    fun move(dx: Float, dy: Float) {
        x = (x + dx * 0.9f).coerceIn(0f, W - 1f)
        y = (y + dy * 0.9f).coerceIn(0f, H - 1f)
        track()
    }

    /** Punto indicato da una mano, in gradi. Falso se è fuori dal pannello. */
    fun point(yawDeg: Float, pitchDeg: Float): Boolean {
        val a = Math.toRadians((yawDeg - yaw).toDouble())
        val p = Math.toRadians(pitchDeg.toDouble())
        val z = cos(a) * cos(p)
        if (z < 0.2) return false
        val half = tan(Math.toRadians(DEG / 2.0))
        val u = sin(a) * cos(p) / z / half
        val v = sin(p) / z / (half * H / W)
        if (u !in -1.05..1.05 || v !in -1.05..1.05) return false
        x = ((u + 1) / 2 * W).toFloat().coerceIn(0f, W - 1f)
        y = ((1 - v) / 2 * H).toFloat().coerceIn(0f, H - 1f)
        track()
        return true
    }

    private fun track() {
        val h = at(x, y)
        if (h == hover) return
        hover = h
        redraw()
    }

    fun click() {
        when (val h = at(x, y)) {
            -1 -> if (y < 90f && x > W - 110f) close()
            in 100..199 -> { page = h - 100; hover = -1; redraw() }
            else -> pages.getOrNull(page)?.tiles?.getOrNull(h)?.let { t ->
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
        if (kotlin.math.abs(v) < 0.6f || pages.isEmpty()) return
        page = (page + if (v < 0) 1 else -1).coerceIn(0, pages.size - 1)
        redraw()
    }

    /** Riquadro sotto a un punto; 100 + n = linguetta n; -1 = niente. */
    fun at(px: Float, py: Float): Int {
        if (py > H - TABS_H - 20f) {
            if (pages.isEmpty()) return -1
            val w = (W - 2 * SIDE) / pages.size
            val i = ((px - SIDE) / w).toInt()
            return if (px >= SIDE && i in pages.indices) 100 + i else -1
        }
        val w = tileW()
        val c = ((px - SIDE) / (w + GAP)).toInt()
        val r = ((py - TOP) / (TILE_H + GAP)).toInt()
        if (px < SIDE || py < TOP || c !in 0 until COLS) return -1
        if (px - SIDE - c * (w + GAP) > w || py - TOP - r * (TILE_H + GAP) > TILE_H) return -1
        val i = r * COLS + c
        return if (i < (pages.getOrNull(page)?.tiles?.size ?: 0)) i else -1
    }

    private fun tileW() = (W - 2 * SIDE - (COLS - 1) * GAP) / COLS

    fun redraw() {
        if (!shown) return
        handler.removeCallbacks(paint)
        handler.post(paint)
    }

    private val paint: Runnable = Runnable {
        if (!shown) return@Runnable
        val b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val m = message
        if (m != null) drawHint(Canvas(b), m) else drawMenu(Canvas(b))
        image = b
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
            c, tr("Telefono in piedi davanti a te, a mezzo metro, camera libera", "Phone standing in front of you, half a metre away, camera clear"),
            W / 2f, H - 130f, W - 260f, text(32f, MUTED, align = Paint.Align.CENTER),
        )
    }

    fun drawMenu(c: Canvas) {
        panel(c, 0f, 0f, W.toFloat(), H.toFloat())
        val now = Date()
        c.drawText(SimpleDateFormat("HH:mm", Locale.getDefault()).format(now), SIDE + 4f, 88f, text(64f, bold = true))
        c.drawText(SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(now), SIDE + 210f, 62f, text(28f))
        c.drawText(info(), SIDE + 210f, 98f, text(26f, MUTED))
        c.drawText("✕", W - 62f, 78f, text(44f, MUTED, align = Paint.Align.CENTER))

        val w = tileW()
        val tiles = pages.getOrNull(page)?.tiles ?: emptyList()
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
        val tw = (W - 2 * SIDE) / pages.size.coerceAtLeast(1)
        for ((i, p) in pages.withIndex()) {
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
