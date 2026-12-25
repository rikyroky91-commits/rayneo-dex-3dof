package com.rayneodex.desktop

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import com.rayneodex.R
import com.rayneodex.tr
import com.rayneodex.ui.Kit
import kotlin.math.ceil

internal class Box(val l: Float, val t: Float, val r: Float, val b: Float) {
    val cx get() = (l + r) / 2
    val cy get() = (t + b) / 2
    val w get() = r - l
    val h get() = b - t
    fun has(x: Float, y: Float) = x >= l && x < r && y >= t && y < b
}

/** Un'app nella griglia. */
class DeskApp(val pkg: String, val component: String, val name: String, val icon: Bitmap?)

/** Una finestra aperta, nella barra in basso. */
class OpenWindow(val name: String, val icon: Bitmap?, val front: Boolean, val run: () -> Unit)

/** Una levetta delle impostazioni rapide; valori da 0 a 1. */
class Slide(val icon: Int, val name: () -> String, val get: () -> Float, val show: () -> String, val set: (Float) -> Unit)

/**
 * Il menu come nei visori (chiesto dall'utente il 2026-12-25): sezioni a sinistra, app al centro, impostazioni rapide a destra, finestre
 * aperte e comandi in basso. I pezzi sono staccati, così tra l'uno e l'altro si vede il desktop. Qui solo misure e tocchi.
 * I bersagli sono larghi 1,8° o più: con le mani uno più piccolo si manca.
 */
internal object DashLayout {
    const val W = 1500
    const val H = 800
    private const val PANEL = 664f
    const val COLS = 6
    const val ROWS = 3
    const val PER_PAGE = COLS * ROWS

    // cosa c'è sotto a un punto: 0.. = comando della sezione
    const val SECTION = 100
    const val TOGGLE = 200
    const val SLIDE = 300
    const val DOCK = 400
    const val PREV = 500
    const val NEXT = 501
    const val APP = 600

    val rail = Box(0f, 0f, 108f, PANEL)
    val main = Box(128f, 0f, 1096f, PANEL)
    val quick = Box(1116f, 0f, W.toFloat(), PANEL)
    val prev = Box(912f, 16f, 986f, 86f)
    val next = Box(994f, 16f, 1068f, 86f)

    fun section(i: Int, n: Int): Box {
        val h = minOf(92f, (PANEL - 24f) / n)
        val t = (PANEL - h * n) / 2 + i * h
        return Box(rail.l, t, rail.r, t + h)
    }

    fun app(i: Int): Box {
        val w = (main.w - 56f) / COLS
        val h = (PANEL - 112f) / ROWS
        val l = main.l + 28f + i % COLS * w
        val t = 98f + i / COLS * h
        return Box(l, t, l + w, t + h)
    }

    /** I comandi di una sezione: quattro per riga. */
    fun card(i: Int): Box {
        val w = (main.w - 56f) / 4
        val h = (PANEL - 112f) / 3
        val l = main.l + 28f + i % 4 * w
        val t = 98f + i / 4 * h
        return Box(l + 7f, t + 7f, l + w - 7f, t + h - 7f)
    }

    fun toggle(i: Int): Box {
        val w = (quick.w - 36f) / 3
        val l = quick.l + 18f + i % 3 * w
        val t = 146f + i / 3 * 116f
        return Box(l, t, l + w, t + 116f)
    }

    fun slide(i: Int) = Box(quick.l + 24f, 504f + i * 76f, quick.r - 24f, 568f + i * 76f)

    /** [n] posti in basso, al centro. */
    fun dock(i: Int, n: Int): Box {
        val w = 92f
        val l = (W - n * w) / 2 + i * w
        return Box(l, PANEL + 24f, l + w, H.toFloat())
    }

    /** Pagine della griglia: nella prima una riga è per le app usate di recente. */
    fun pages(apps: Int, recent: Int): Int {
        val first = if (recent > 0) PER_PAGE - COLS else PER_PAGE
        return 1 + maxOf(0, ceil((apps - first) / PER_PAGE.toFloat()).toInt())
    }

    /** Cosa sta in ogni posto della pagina [page]. */
    fun <T> slots(all: List<T>, recent: List<T>, page: Int): List<T?> {
        val top = if (recent.isEmpty()) emptyList() else List(COLS) { recent.getOrNull(it) }
        if (page == 0) return top + all.take(PER_PAGE - top.size)
        return all.drop(PER_PAGE - top.size + (page - 1) * PER_PAGE).take(PER_PAGE)
    }

    fun at(x: Float, y: Float, sections: Int, tiles: Int, apps: List<Any?>?, pages: Int, toggles: Int, slides: Int, dock: Int): Int {
        if (rail.has(x, y)) return (0 until sections).firstOrNull { section(it, sections).has(x, y) }?.let { SECTION + it } ?: -1
        if (quick.has(x, y)) {
            for (i in 0 until toggles) if (toggle(i).has(x, y)) return TOGGLE + i
            for (i in 0 until slides) if (slide(i).has(x, y)) return SLIDE + i
            return -1
        }
        if (main.has(x, y)) {
            if (apps == null) return (0 until tiles).firstOrNull { card(it).has(x, y) } ?: -1
            if (pages > 1 && prev.has(x, y)) return PREV
            if (pages > 1 && next.has(x, y)) return NEXT
            return apps.indices.firstOrNull { apps[it] != null && app(it).has(x, y) }?.let { APP + it } ?: -1
        }
        return (0 until dock).firstOrNull { dock(it, dock).has(x, y) }?.let { DOCK + it } ?: -1
    }

    /** Valore di una levetta da dove la si tocca. */
    fun value(i: Int, x: Float): Float = slide(i).let { ((x - it.l - 32f) / (it.w - 64f)).coerceIn(0f, 1f) }
}

/** I pennelli dei menu negli occhiali, con i colori e i caratteri dell'app. */
internal class HoloPaint(private val res: Resources) {
    private val regular = try { res.getFont(R.font.familjen) } catch (_: Throwable) { Typeface.DEFAULT }
    private val heavy = try { res.getFont(R.font.familjen_bold) } catch (_: Throwable) { Typeface.DEFAULT_BOLD }
    private val icons = HashMap<Int, Drawable?>()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val smooth = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val at = RectF()

    fun panel(c: Canvas, b: Box, round: Float = 36f) {
        p.color = Color.WHITE // la trasparenza rimasta dal colore di prima varrebbe anche per la sfumatura
        p.shader = LinearGradient(0f, b.t, 0f, b.b, Color.argb(240, 46, 31, 23), Color.argb(240, 24, 14, 9), Shader.TileMode.CLAMP)
        c.drawRoundRect(b.l, b.t, b.r, b.b, round, round, p)
        // un filo di luce che viene dall'alto
        p.shader = LinearGradient(0f, b.t, 0f, b.b, Color.argb(150, 255, 214, 165), Color.argb(38, 226, 170, 108), Shader.TileMode.CLAMP)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2f
        c.drawRoundRect(b.l + 1, b.t + 1, b.r - 1, b.b - 1, round, round, p)
        p.style = Paint.Style.FILL; p.shader = null
    }

    fun round(c: Canvas, l: Float, t: Float, r: Float, b: Float, round: Float, color: Int) {
        p.color = color
        c.drawRoundRect(l, t, r, b, round, round, p)
    }

    fun circle(c: Canvas, x: Float, y: Float, r: Float, color: Int) { p.color = color; c.drawCircle(x, y, r, p) }

    fun icon(c: Canvas, id: Int, x: Float, y: Float, size: Float, color: Int) {
        val d = icons.getOrPut(id) { try { res.getDrawable(id, null)?.mutate() } catch (_: Throwable) { null } } ?: return
        d.setTint(color)
        // disegnata alla misura vera: rimpicciolita da Android verrebbe sfumata
        d.setBounds((x - size / 2).toInt(), (y - size / 2).toInt(), (x + size / 2).toInt(), (y + size / 2).toInt())
        d.draw(c)
    }

    fun image(c: Canvas, b: Bitmap?, x: Float, y: Float, size: Float) {
        if (b == null) return circle(c, x, y, size / 2, Kit.LINE)
        at.set(x - size / 2, y - size / 2, x + size / 2, y + size / 2)
        c.drawBitmap(b, null, at, smooth)
    }

    private fun text(size: Float, color: Int, bold: Boolean, align: Paint.Align) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; textSize = size; textAlign = align; typeface = if (bold) heavy else regular
    }

    /** Una riga: si stringe un po' e, se non basta, si taglia. */
    fun line(c: Canvas, s: String, x: Float, y: Float, room: Float, size: Float, color: Int = Kit.TEXT, bold: Boolean = false, align: Paint.Align = Paint.Align.CENTER) {
        val q = text(size, color, bold, align)
        val w = q.measureText(s)
        if (w > room) q.textSize *= maxOf(room / w, 0.84f)
        var t = s
        if (q.measureText(t) > room) {
            while (t.length > 1 && q.measureText("$t…") > room) t = t.dropLast(1)
            t = t.trimEnd() + "…"
        }
        c.drawText(t, x, y, q)
    }

    /** Una o due righe, tagliate dove vengono più pari. */
    fun lines(c: Canvas, s: String, x: Float, y: Float, room: Float, size: Float, color: Int = Kit.TEXT, bold: Boolean = false, align: Paint.Align = Paint.Align.CENTER) {
        val q = text(size, color, bold, align)
        if (q.measureText(s) <= room || ' ' !in s) return line(c, s, x, y, room, size, color, bold, align)
        val cut = s.indices.filter { s[it] == ' ' }.minByOrNull { maxOf(q.measureText(s, 0, it), q.measureText(s, it + 1, s.length)) }!!
        line(c, s.substring(0, cut), x, y, room, size, color, bold, align)
        line(c, s.substring(cut + 1), x, y + size * 1.12f, room, size, color, bold, align)
    }
}

/** Quello che la dashboard mostra in questo momento. */
internal class DashState(
    val sections: List<HoloDesk.Page>, val section: Int, val hover: Int,
    val slots: List<DeskApp?>, val recent: Boolean, val page: Int, val pages: Int,
    val toggles: List<HoloDesk.Tile>, val slides: List<Slide>, val dock: List<HoloDesk.Dock>,
    val time: String, val date: String, val status: String, val asked: HoloDesk.Tile?,
)

internal fun HoloPaint.dashboard(c: Canvas, s: DashState) {
    val lit = Color.argb(46, 255, 236, 210)
    // sezioni
    panel(c, DashLayout.rail, 54f)
    for ((i, p) in s.sections.withIndex()) {
        val b = DashLayout.section(i, s.sections.size)
        val on = i == s.section
        if (on) circle(c, b.cx, b.cy, 37f, Kit.SWITCH_ON) else if (s.hover == DashLayout.SECTION + i) circle(c, b.cx, b.cy, 37f, lit)
        icon(c, p.icon, b.cx, b.cy, 38f, if (on) Kit.TEXT else Kit.MUTED)
    }

    // centro
    val m = DashLayout.main
    val now = s.sections.getOrNull(s.section)
    panel(c, m)
    val pointed = s.sections.getOrNull(s.hover - DashLayout.SECTION)
    line(c, (pointed ?: now)?.title.orEmpty(), m.l + 40f, 66f, 520f, 40f, if (pointed != null && pointed !== now) Kit.ACCENT_TEXT else Kit.TEXT, true, Paint.Align.LEFT)
    if (now?.apps == true) {
        if (s.recent && s.page == 0) round(c, m.l + 40f, DashLayout.app(DashLayout.COLS).t - 5f, m.r - 40f, DashLayout.app(DashLayout.COLS).t - 3f, 1f, Color.argb(60, 226, 170, 108))
        for ((i, a) in s.slots.withIndex()) {
            if (a == null) continue
            val b = DashLayout.app(i)
            val on = s.hover == DashLayout.APP + i
            if (on) round(c, b.l + 4f, b.t + 2f, b.r - 4f, b.b - 8f, 30f, lit)
            image(c, a.icon, b.cx, b.t + 66f, if (on) 104f else 94f)
            line(c, a.name, b.cx, b.t + 148f, b.w - 18f, 23f, if (on) Kit.TEXT else Kit.MUTED)
        }
        if (s.pages > 1) {
            for ((b, id, code) in listOf(Triple(DashLayout.prev, R.drawable.ic_prev, DashLayout.PREV), Triple(DashLayout.next, R.drawable.ic_more, DashLayout.NEXT))) {
                val can = if (code == DashLayout.PREV) s.page > 0 else s.page < s.pages - 1
                circle(c, b.cx, b.cy, 33f, if (s.hover == code && can) Kit.SWITCH_ON else lit)
                icon(c, id, b.cx, b.cy, 32f, if (can) Kit.TEXT else Kit.LINE)
            }
            line(c, "${s.page + 1} / ${s.pages}", DashLayout.prev.l - 16f, 60f, 140f, 24f, Kit.MUTED, align = Paint.Align.RIGHT)
        }
        if (s.slots.isEmpty()) line(c, tr("Carico le app…", "Loading apps…"), m.cx, m.cy, 600f, 28f, Kit.MUTED)
    } else for ((i, t) in now?.tiles.orEmpty().withIndex()) {
        val b = DashLayout.card(i)
        val on = t.on()
        round(c, b.l, b.t, b.r, b.b, 26f, if (on) Kit.ACCENT else Color.argb(225, 70, 51, 41))
        if (s.hover == i) round(c, b.l, b.t, b.r, b.b, 26f, lit)
        if (t.image() != null) image(c, t.image(), b.cx, b.t + 62f, 84f)
        else {
            circle(c, b.cx, b.t + 54f, 36f, if (on) Kit.SWITCH_ON else Color.argb(255, 96, 71, 57))
            icon(c, t.icon, b.cx, b.t + 54f, 40f, Kit.TEXT)
        }
        lines(c, t.label(), b.cx, b.t + 122f, b.w - 22f, 23f)
    }

    // impostazioni rapide
    val q = DashLayout.quick
    panel(c, q)
    line(c, s.time, q.l + 30f, 70f, 220f, 62f, Kit.TEXT, true, Paint.Align.LEFT)
    line(c, s.date, q.r - 30f, 66f, 170f, 24f, Kit.MUTED, align = Paint.Align.RIGHT)
    line(c, s.status, q.l + 30f, 112f, q.w - 60f, 24f, Kit.MUTED, align = Paint.Align.LEFT)
    for ((i, t) in s.toggles.withIndex()) {
        val b = DashLayout.toggle(i)
        val on = t.on()
        circle(c, b.cx, b.t + 38f, 35f, if (on) Kit.SWITCH_ON else Color.argb(255, 70, 51, 41))
        if (s.hover == DashLayout.TOGGLE + i) circle(c, b.cx, b.t + 38f, 35f, lit)
        icon(c, t.icon, b.cx, b.t + 38f, 38f, Kit.TEXT)
        line(c, t.label(), b.cx, b.t + 98f, b.w - 6f, 21f, if (on) Kit.TEXT else Kit.MUTED)
    }
    for ((i, v) in s.slides.withIndex()) {
        val b = DashLayout.slide(i)
        val full = v.get().coerceIn(0f, 1f)
        round(c, b.l, b.t, b.r, b.b, 32f, Color.argb(255, 62, 45, 36))
        round(c, b.l, b.t, b.l + 64f + (b.w - 64f) * full, b.b, 32f, Kit.SWITCH_ON)
        if (s.hover == DashLayout.SLIDE + i) round(c, b.l, b.t, b.r, b.b, 32f, lit)
        icon(c, v.icon, b.l + 34f, b.cy, 34f, Kit.TEXT)
        line(c, v.name(), b.l + 66f, b.cy + 8f, b.w - 170f, 23f, align = Paint.Align.LEFT)
        line(c, v.show(), b.r - 22f, b.cy + 8f, 90f, 23f, align = Paint.Align.RIGHT)
    }

    // barra
    if (s.dock.isEmpty()) return
    val a = DashLayout.dock(0, s.dock.size)
    panel(c, Box(a.l - 22f, a.t, DashLayout.dock(s.dock.size - 1, s.dock.size).r + 22f, a.b), 40f)
    for ((i, d) in s.dock.withIndex()) {
        val b = DashLayout.dock(i, s.dock.size)
        val on = s.hover == DashLayout.DOCK + i
        if (on) round(c, b.l + 3f, b.t + 6f, b.r - 3f, b.b - 6f, 26f, lit)
        val w = d.window
        val t = d.tile
        if (w != null) {
            image(c, w.icon, b.cx, b.t + 42f, if (on) 60f else 56f)
            if (w.front) round(c, b.cx - 14f, b.b - 10f, b.cx + 14f, b.b - 6f, 2f, Kit.GLOW)
            line(c, w.name, b.cx, b.t + 94f, b.w - 8f, 19f, Kit.MUTED)
        } else if (t != null) {
            val ask = t === s.asked
            icon(c, t.icon, b.cx, b.t + 42f, 42f, if (ask) Kit.HOT else Kit.TEXT)
            line(c, if (ask) tr("Sicuro?", "Sure?") else t.label(), b.cx, b.t + 94f, b.w - 6f, 19f, if (ask) Kit.HOT else Kit.MUTED)
        }
    }
}
