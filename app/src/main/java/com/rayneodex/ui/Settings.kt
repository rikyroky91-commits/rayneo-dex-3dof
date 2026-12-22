package com.rayneodex.ui

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.rayneodex.Prefs
import com.rayneodex.R
import com.rayneodex.tr

/** Una voce delle impostazioni: nome semplice, spiegazione di cosa cambia per chi usa l'app. */
sealed class Item(val title: String, val help: String, val advanced: Boolean) {
    class Toggle(title: String, help: String, advanced: Boolean = false, val get: () -> Boolean, val set: (Boolean) -> Unit) : Item(title, help, advanced)
    class Pick(title: String, help: String, advanced: Boolean = false, val options: List<String>, val get: () -> Int, val set: (Int) -> Unit) : Item(title, help, advanced)
    /** [curve] vero = scala in proporzione (il doppio vale quanto la metà). */
    class Slide(
        title: String, help: String, advanced: Boolean = false, val min: Float, val max: Float, val normal: Float,
        val show: (Float) -> String, val curve: Boolean = false, val get: () -> Float, val set: (Float) -> Unit,
    ) : Item(title, help, advanced)
    class Act(title: String, help: String, val button: () -> String, advanced: Boolean = false, val run: () -> Unit) : Item(title, help, advanced)
    /** Testo che cambia da solo (stato, diagnostica). */
    class Live(title: String, val mono: Boolean = false, val text: () -> CharSequence) : Item(title, "", false)
}

/** [scene] = un angolo della stanza in cima alla pagina (0 = niente). */
class Group(val icon: Int, val title: String, val summary: String, val items: List<Item>, val scene: Int = 0)

/** Disegna l'elenco degli argomenti e la pagina di ognuno. */
class SettingsPage(private val k: Kit, private val groups: List<Group>, private val recenter: () -> Unit, private val tour: () -> Unit = {}, private val open: (Int) -> Unit) {
    private val live = ArrayList<Pair<TextView, Item.Live>>()
    var advanced = false
        private set

    /** Ci si è girati verso il camino. */
    fun list(): View = k.column().apply {
        addView(k.scene(R.drawable.room_fire, tr("Impostazioni", "Settings"), 250))
        addView(k.column(16).apply {
            addView(k.button(k.label(R.drawable.ic_target, tr("Ricentra la vista", "Recenter the view")), Kit.ACCENT, 16f) { recenter() }, below())
            addView(k.button(k.label(R.drawable.ic_learn, tr("Rivedi il tutorial", "Replay the tutorial")), Kit.SOFT, 16f) { tour() }, below())
            for ((i, g) in groups.withIndex()) {
                val r = k.row().apply { setPadding(k.dp(4), k.dp(13), k.dp(4), k.dp(13)); minimumHeight = k.dp(66) }
                r.addView(k.icon(g.icon, 26, Kit.ACCENT_TEXT).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = k.dp(18) })
                r.addView(k.column().apply {
                    addView(k.text(g.title, 18f, bold = true))
                    addView(k.text(g.summary, 14f, Kit.MUTED))
                }, LinearLayout.LayoutParams(0, Kit.WRAP, 1f))
                r.addView(k.text("›", 24f, Kit.MUTED).apply { setPadding(k.dp(8), 0, k.dp(4), k.dp(3)) })
                if (i > 0) addView(View(k.c).apply { setBackgroundColor(Kit.LINE) }, LinearLayout.LayoutParams(Kit.MATCH, k.dp(1)))
                addView(k.flat(r) { open(i) }, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP))
            }
        })
    }

    fun page(index: Int, back: () -> Unit, refresh: () -> Unit): View = k.column(16).apply {
        live.clear()
        val g = groups[index]
        addView(k.row().apply {
            addView(k.flat(k.text("‹  " + tr("Impostazioni", "Settings"), 16f, Kit.ACCENT_TEXT, true).apply { setPadding(k.dp(4), k.dp(10), k.dp(12), k.dp(10)) }, back),
                LinearLayout.LayoutParams(Kit.WRAP, Kit.WRAP))
            addView(View(k.c), LinearLayout.LayoutParams(0, 1, 1f))
            addView(k.flat(k.text(k.label(R.drawable.ic_target, tr("Ricentra", "Recenter"), Kit.ACCENT_TEXT, 19), 16f, Kit.ACCENT_TEXT, true).apply { setPadding(k.dp(12), k.dp(10), k.dp(4), k.dp(10)) }) { recenter() },
                LinearLayout.LayoutParams(Kit.WRAP, Kit.WRAP))
        }, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP))
        if (g.scene != 0) addView(k.scene(g.scene, "", 230))
        addView(k.text(g.title, 30f, bold = true).apply { setPadding(k.dp(4), k.dp(4), 0, k.dp(2)) })
        addView(k.text(g.summary, 14f, Kit.MUTED).apply { setPadding(k.dp(4), 0, 0, k.dp(14)) })
        for (i in g.items) if (!i.advanced) addView(item(i, refresh), below())
        val more = g.items.filter { it.advanced }
        if (more.isEmpty()) return@apply
        addView(k.flat(k.text(
            if (advanced) tr("Nascondi le opzioni avanzate  ▴", "Hide advanced options  ▴") else tr("Opzioni avanzate (%d)  ▾", "Advanced options (%d)  ▾").format(more.size),
            15f, Kit.ACCENT_TEXT, true,
        ).apply { setPadding(k.dp(8), k.dp(14), k.dp(8), k.dp(14)) }) { advanced = !advanced; refresh() }, below())
        if (advanced) for (i in more) addView(item(i, refresh), below())
    }

    private fun below() = LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { bottomMargin = k.dp(10) }

    private fun item(i: Item, refresh: () -> Unit): View {
        val box = k.card()
        fun head(end: View? = null) {
            box.addView(k.row().apply {
                addView(k.column().apply {
                    addView(k.text(i.title, 16f, bold = true))
                    if (i.help.isNotEmpty()) addView(k.text(i.help, 13.5f, Kit.MUTED).apply { setPadding(0, k.dp(3), 0, 0) })
                }, LinearLayout.LayoutParams(0, Kit.WRAP, 1f))
                if (end != null) addView(end)
            })
        }
        when (i) {
            is Item.Toggle -> {
                head(k.switch(i.get()))
                box.contentDescription = "${i.title}: ${if (i.get()) tr("acceso", "on") else tr("spento", "off")}"
                return k.clickable(box) { i.set(!i.get()); Prefs.save(); refresh() }
            }
            is Item.Pick -> {
                head()
                box.addView(k.gap(12))
                // fino a tre scelte brevi stanno in riga, altrimenti una sotto l'altra
                val inline = i.options.size <= 3 && i.options.all { it.length <= 12 }
                val chips = i.options.mapIndexed { n, o ->
                    val on = n == i.get()
                    k.button(o, if (on) Kit.ACCENT else Kit.SOFT, 14f) { i.set(n); Prefs.save(); refresh() }.apply {
                        minHeight = k.dp(46)
                        isSelected = on
                    }
                }
                if (inline) box.addView(k.side(*chips.toTypedArray(), space = 8), LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP))
                else for (two in chips.chunked(2)) box.addView(
                    k.side(*(if (two.size == 2) two.toTypedArray() else arrayOf(two[0], View(k.c))), space = 8),
                    LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { bottomMargin = k.dp(8) },
                )
            }
            is Item.Slide -> {
                val value = k.text(i.show(i.get()), 15f, Kit.ACCENT_TEXT, true).apply { setPadding(k.dp(10), 0, 0, 0) }
                head(value)
                fun at(v: Float) = if (i.curve) (Math.log((v / i.min).toDouble()) / Math.log((i.max / i.min).toDouble())).toFloat() else (v - i.min) / (i.max - i.min)
                val bar = k.slider(at(i.get()).coerceIn(0f, 1f)) { p, done ->
                    val v = if (i.curve) i.min * Math.pow((i.max / i.min).toDouble(), p.toDouble()).toFloat() else i.min + p * (i.max - i.min)
                    i.set(v)
                    value.text = i.show(v)
                    if (done) Prefs.save()
                }
                box.addView(bar)
                box.addView(k.flat(k.text(tr("Torna al valore normale", "Back to normal"), 13.5f, Kit.MUTED).apply { setPadding(k.dp(14), k.dp(6), k.dp(14), k.dp(6)) }) {
                    i.set(i.normal); Prefs.save(); refresh()
                }, LinearLayout.LayoutParams(Kit.WRAP, Kit.WRAP))
            }
            is Item.Act -> {
                head()
                box.addView(k.button(i.button(), Kit.SOFT, 15f) { i.run(); refresh() }, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { topMargin = k.dp(12) })
            }
            is Item.Live -> {
                head()
                val t = k.text(i.text(), if (i.mono) 11.5f else 14f, if (i.mono) Kit.MUTED else Kit.TEXT).apply {
                    if (i.mono) typeface = android.graphics.Typeface.MONOSPACE
                    setTextIsSelectable(true)
                    setPadding(0, k.dp(8), 0, 0)
                }
                box.addView(t)
                live += t to i
            }
        }
        return box
    }

    fun tick() {
        for ((v, i) in live) if (!v.hasSelection()) v.text = i.text()
    }
}
