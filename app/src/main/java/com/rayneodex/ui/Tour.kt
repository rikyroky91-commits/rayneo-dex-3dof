package com.rayneodex.ui

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.rayneodex.Languages
import com.rayneodex.R
import com.rayneodex.tr

/**
 * Tutorial della prima volta, richiamabile da Impostazioni e Guida: prima ci si allena coi gesti su una scrivania finta (senza
 * occhiali né servizio), poi si guarda la pagina vera pezzo per pezzo, infine si vede cosa manca per partire.
 * Sta sopra alla pagina e non tocca il desktop, nemmeno se è acceso.
 */
@SuppressLint("ViewConstructor")
class Tour(private val k: Kit, private val host: Host) : FrameLayout(k.c) {
    interface Host {
        fun chooseLanguage()
        fun service(): Boolean
        fun glasses(): Boolean
        fun running(): Boolean
        /** Le parti della prima pagina da mostrare; le rende visibili. */
        fun spots(): List<Spot>
        /** Porta [v] in vista, poi chiama [then]. */
        fun reveal(v: View, then: () -> Unit)
        fun tourPair()
        fun tourStart()
        fun tourEnd()
    }

    /** Uno o più elementi vicini, illuminati insieme. */
    class Spot(val title: String, val text: String, vararg val views: View)

    private val lessons = Lesson.entries
    private var spots: List<Spot> = emptyList()
    private var step = 0
    private var safeTop = 0
    private var safeBottom = 0
    private var ready: (() -> Unit)? = null

    private val firstSpot get() = 1 + lessons.size
    private val last get() = firstSpot + spots.size

    init {
        isClickable = true // i tocchi non passano alla pagina sotto
        isFocusable = true
        setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            if (bars.top != safeTop || bars.bottom != safeBottom) {
                safeTop = bars.top; safeBottom = bars.bottom
                rebuild()
            }
            insets
        }
        spots = host.spots()
        show(0)
    }

    /** Lingua o margini cambiati: stessa tappa, testi nuovi. */
    fun rebuild() {
        spots = host.spots()
        show(step.coerceAtMost(last))
    }

    /** Falso = era la prima tappa: si chiude. */
    fun back(): Boolean {
        if (step == 0) return false
        show(step - 1)
        return true
    }

    /** Servizio e occhiali possono arrivare mentre si guarda l'ultima tappa. */
    fun refresh() {
        ready?.invoke()
    }

    internal fun show(i: Int) {
        step = i
        ready = null
        removeAllViews()
        when {
            i == 0 -> welcome()
            i < firstSpot -> lesson(lessons[i - 1])
            i < last -> spot(spots[i - firstSpot])
            else -> finish()
        }
    }

    private fun page(): LinearLayout = k.column().apply {
        setBackgroundColor(Kit.BACK)
        setPadding(k.dp(20), safeTop + k.dp(14), k.dp(20), safeBottom + k.dp(16))
    }

    private fun full() = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
    private fun wide(top: Int = 0) = LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { topMargin = k.dp(top) }

    private fun link(s: CharSequence, action: () -> Unit) = k.flat(k.text(s, 14.5f, Kit.ACCENT_TEXT, true).apply {
        gravity = Gravity.CENTER
        minHeight = k.dp(48)
        setPadding(k.dp(12), k.dp(4), k.dp(12), k.dp(4))
    }, action)

    /** In alto: a che punto si è, e come uscire. */
    private fun header(): View = k.row().apply {
        val total = last
        addView(FrameLayout(k.c).apply {
            background = k.shape(Kit.LINE, 3)
            addView(View(k.c).apply { background = k.shape(Kit.GLOW, 3); pivotX = 0f; scaleX = step.toFloat() / total }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }, LinearLayout.LayoutParams(0, k.dp(6), 1f))
        addView(link(tr("Esci dal tutorial", "Leave the tutorial")) { host.tourEnd() })
    }

    // ------------------------------------------------------------------ tappe

    private fun welcome() {
        // il salotto riempie la parte alta, fin sotto alla barra di stato
        val p = k.column().apply { setBackgroundColor(Kit.BACK); setPadding(k.dp(20), 0, k.dp(20), safeBottom + k.dp(16)) }
        val inside = k.column().apply {
            addView(k.scene(R.drawable.room_dark_on, "", 300), LinearLayout.LayoutParams(Kit.MATCH, k.dp(300)).apply { marginStart = -k.dp(20); marginEnd = -k.dp(20) })
            addView(k.text(tr("Benvenuto in Real Dex for Glasses", "Welcome to Real Dex for Glasses"), 30f, bold = true).apply { letterSpacing = -0.015f; setPadding(0, k.dp(4), 0, k.dp(8)) })
            addView(k.text(Phone.pitch(), 16f))
            addView(k.column().apply {
                for ((icon, s) in listOf(
                    R.drawable.ic_touch to tr("Provi i gesti su una scrivania finta. Gli occhiali non servono.", "Practise the gestures on a pretend desktop. No glasses needed."),
                    R.drawable.ic_search to tr("Vedi dove sta ogni cosa nell'app.", "See where everything is in the app."),
                    R.drawable.ic_power to tr("Prepari quello che manca e parti.", "Set up what is missing and start."),
                )) addView(k.row().apply {
                    setPadding(0, k.dp(8), 0, k.dp(8))
                    addView(k.icon(icon, 26, Kit.ACCENT_TEXT).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = k.dp(16) })
                    addView(k.text(s, 15.5f), LinearLayout.LayoutParams(0, Kit.WRAP, 1f))
                })
            }, wide(16))
            addView(link(k.label(R.drawable.ic_language, Languages.NAMES[Languages.current] ?: "", Kit.ACCENT_TEXT, 20)) { host.chooseLanguage() }, wide(8))
        }
        p.addView(ScrollView(k.c).apply {
            clipChildren = false
            addView(inside.apply { clipChildren = false })
        }, LinearLayout.LayoutParams(Kit.MATCH, 0, 1f))
        p.clipChildren = false
        p.addView(k.button(tr("Inizia: bastano due minuti", "Start: it takes two minutes"), Kit.ACCENT, 18f) { show(1) }, LinearLayout.LayoutParams(Kit.MATCH, k.dp(60)))
        p.addView(link(tr("So già come si usa", "I already know how to use it")) { host.tourEnd() }, wide(6))
        addView(p, full())
    }

    private fun lesson(l: Lesson) {
        val game = TourGame(l)
        val (title, text) = words(l)
        val back = TourRoom(k.c)
        addView(back, full())
        val p = page().apply { background = null }
        p.addView(header())
        p.addView(k.text(title, 30f, bold = true).apply { setPadding(0, k.dp(8), 0, k.dp(4)) })
        p.addView(k.text(text, 15.5f, Kit.TEXT).apply { setPadding(0, 0, 0, k.dp(12)) })
        val tv = TourScreen(k.c, game)
        tv.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> back.place(p.left + v.left, p.top + v.top, v.width) }
        p.addView(tv, wide())
        val note = k.text("", 15f, Kit.MUTED, true).apply {
            setShadowLayer(k.dp(3).toFloat(), 0f, k.dp(1).toFloat(), Kit.BACK)
            gravity = Gravity.CENTER
            minHeight = k.dp(46)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        p.addView(note, wide())
        val bottom = k.row()
        lateinit var next: TextView
        fun update() {
            val s = if (game.done) "✓  " + tr("Perfetto!", "Perfect!") else if (game.misses > 0) miss(l) else tr("Provalo qui sotto, come su un touchpad", "Try it below, like on a touchpad")
            if (note.text.toString() != s) note.text = s
            note.setTextColor(if (game.done) Kit.GOOD else if (game.misses > 0) Kit.WARN else Kit.TEXT)
            val label = if (game.done) tr("Avanti", "Next") else tr("Salta questo", "Skip this one")
            if (next.text.toString() != label) {
                next.text = label
                next.background = k.shape(if (game.done) Kit.ACCENT else Kit.SOFT, 16)
            }
        }
        p.addView(TourPad(k.c, game) { update() }, LinearLayout.LayoutParams(Kit.MATCH, 0, 1f).apply { bottomMargin = k.dp(12) })
        next = k.button("", Kit.SOFT, 16f) { show(step + 1) }
        bottom.addView(k.button(tr("Indietro", "Back"), Kit.SOFT, 16f) { back() }, LinearLayout.LayoutParams(0, Kit.WRAP, 1f).apply { marginEnd = k.dp(10) })
        bottom.addView(next, LinearLayout.LayoutParams(0, Kit.WRAP, 2f))
        p.addView(bottom, wide())
        update()
        addView(p, full())
    }

    private fun words(l: Lesson): Pair<String, String> = when (l) {
        Lesson.MOVE -> tr("Muovi il puntatore", "Move the pointer") to tr("Fai scorrere un dito e porta la freccia sul cerchio. Col mouse aereo si muove il telefono, il resto è uguale.", "Slide one finger and bring the arrow onto the circle. With the air mouse you move the phone instead; the rest is the same.")
        Lesson.CLICK -> tr("Clicca", "Click") to tr("Porta la freccia sul pulsante, poi dai un tocco veloce. Anche il tasto Volume − fa clic.", "Bring the arrow onto the button, then tap quickly. The Volume − key clicks too.")
        Lesson.DRAG -> tr("Trascina", "Drag") to tr("Con la freccia sulla scheda: tocca, riappoggia subito il dito e portala nel riquadro. Così sposti finestre e selezioni testo.", "With the arrow on the card: tap, put your finger straight back down and take it to the box. This is how you move windows and select text.")
        Lesson.SCROLL -> tr("Scorri", "Scroll") to tr("Due dita verso l'alto, fino in fondo alla pagina. Se le allarghi, invece, ingrandisci.", "Two fingers upwards, down to the end of the page. Spread them instead to zoom in.")
        Lesson.RIGHT -> tr("Clic destro", "Right click") to tr("Un tocco veloce con due dita apre il menu di quello che stai puntando. Anche Volume + fa lo stesso.", "A quick tap with two fingers opens the menu of what you are pointing at. Volume + does the same.")
        Lesson.RECENTER -> tr("Rimetti lo schermo davanti a te", "Bring the screen back in front of you") to tr("È il gesto più utile: guarda dritto e tieni ferme due dita finché vibra.", "The most useful gesture: look straight ahead and hold two fingers still until it buzzes.")
        Lesson.SCREENS -> tr("Avvicina gli schermi", "Bring the screens closer") to tr("Tre dita verso l'alto avvicinano tutti gli schermi, verso il basso li allontanano.", "Three fingers up bring all the screens closer, down push them away.")
        Lesson.MENU -> tr("Apri l'Holo Desk", "Open the Holo Desk") to tr("Un tocco con quattro dita apre il menu dentro agli occhiali: finestre, volume, tastiera, schermi. Con tre dita invece esci dal touchpad.", "A tap with four fingers opens the menu inside the glasses: windows, volume, keyboard, screens. A tap with three leaves the touchpad.")
    }

    private fun miss(l: Lesson) = when (l) {
        Lesson.DRAG -> tr("Quasi: tocca, torna giù subito e non alzare il dito fino al riquadro", "Almost: tap, go straight back down and keep your finger down until the box")
        else -> tr("Quasi: prima porta la freccia sul pulsante", "Almost: bring the arrow onto the button first")
    }

    private fun spot(s: Spot) {
        val light = TourLight(k.c)
        addView(light, full())
        val card = k.card(18).apply {
            background = k.shape(Kit.CARD, 22, Kit.ACCENT_EDGE)
            addView(header())
            addView(k.text(s.title, 20f, Kit.TEXT, true).apply { setPadding(0, k.dp(6), 0, k.dp(4)) })
            addView(k.text(s.text, 15f))
            addView(k.row().apply {
                addView(k.button(tr("Indietro", "Back"), Kit.SOFT, 15f) { back() }, LinearLayout.LayoutParams(0, Kit.WRAP, 1f).apply { marginEnd = k.dp(10) })
                addView(k.button(tr("Avanti", "Next"), Kit.ACCENT, 15f) { show(step + 1) }, LinearLayout.LayoutParams(0, Kit.WRAP, 2f))
            }, wide(14))
            visibility = View.INVISIBLE // finché non si sa da che parte metterla
        }
        addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val at = step
        host.reveal(s.views.first()) {
            if (step != at || light.parent !== this) return@reveal
            val me = IntArray(2).also { getLocationInWindow(it) }
            val r = RectF()
            for (v in s.views) {
                val o = IntArray(2).also { v.getLocationInWindow(it) }
                if (v.width > 0) r.union(RectF(o[0] - me[0].toFloat(), o[1] - me[1].toFloat(), o[0] - me[0] + v.width.toFloat(), o[1] - me[1] + v.height.toFloat()))
            }
            val pad = k.dp(6).toFloat()
            r.inset(-pad, -pad)
            light.hole.set(r)
            light.invalidate()
            // la scheda va dove c'è più posto
            val below = height - safeBottom - r.bottom > r.top - safeTop
            card.layoutParams = (card.layoutParams as LayoutParams).apply {
                gravity = if (below) Gravity.BOTTOM else Gravity.TOP
                setMargins(k.dp(14), safeTop + k.dp(12), k.dp(14), safeBottom + k.dp(14))
            }
            card.visibility = View.VISIBLE
        }
    }

    private fun finish() {
        val p = page()
        p.addView(header())
        val body = k.column()
        body.addView(k.scene(R.drawable.room_lit_on, "", 230))
        body.addView(k.text(tr("Ora sai tutto quello che serve", "Now you know all you need"), 28f, bold = true).apply { setPadding(0, k.dp(8), 0, k.dp(16)) })
        val list = k.card(18)
        val service = k.text("", 16f, bold = true)
        val serviceHelp = k.text(tr("Si fa una volta sola: si apre «Debug wireless», tocchi «Associa dispositivo con codice» e scrivi le 6 cifre nella notifica dell'app.", "Only once: Wireless debugging opens, you tap “Pair device with pairing code” and type the 6 digits into the app's notification."), 14f, Kit.MUTED)
        val glasses = k.text("", 16f, bold = true)
        list.addView(service); list.addView(serviceHelp)
        list.addView(k.line())
        list.addView(glasses)
        list.addView(k.text(tr("Col cavo USB-C. Senza, puoi partire lo stesso con un'anteprima sul telefono.", "With the USB-C cable. Without them you can still start, with a preview on the phone."), 14f, Kit.MUTED))
        body.addView(list, wide())
        body.addView(k.text(tr("Vuoi rivedere il tutorial? È in Impostazioni e nella Guida. In fondo alla Guida puoi scrivermi idee e problemi.", "Want to see the tutorial again? It is in Settings and in the Guide. At the bottom of the Guide you can write to me with ideas and problems."), 14f, Kit.MUTED).apply { gravity = Gravity.CENTER }, wide(18))
        p.addView(ScrollView(k.c).apply { addView(body) }, LinearLayout.LayoutParams(Kit.MATCH, 0, 1f))
        val main = k.button("", Kit.ACCENT, 18f) { if (!host.service()) host.tourPair() else if (host.running()) host.tourEnd() else host.tourStart() }
        p.addView(main, LinearLayout.LayoutParams(Kit.MATCH, k.dp(60)))
        p.addView(link(tr("Più tardi", "Later")) { host.tourEnd() }, wide(6))
        val fill = {
            val on = host.service()
            service.text = (if (on) "✓  " else "1.  ") + if (on) tr("Servizio attivo", "Service is on") else tr("Attiva il servizio", "Turn on the service")
            service.setTextColor(if (on) Kit.GOOD else Kit.TEXT)
            serviceHelp.visibility = if (on) View.GONE else View.VISIBLE
            val g = host.glasses()
            glasses.text = (if (g) "✓  " else "2.  ") + if (g) tr("Occhiali collegati", "Glasses connected") else tr("Collega gli occhiali", "Plug in the glasses")
            glasses.setTextColor(if (g) Kit.GOOD else Kit.TEXT)
            main.text = if (!on) tr("Attiva adesso", "Turn on now") else if (host.running()) tr("Fine", "Finish") else tr("Avvia il desktop", "Start the desktop")
        }
        fill()
        ready = fill
        addView(p, full())
    }

    internal val steps get() = last + 1

    companion object {
        /** Se la parte si vede già dalla cima resta anche quello che ha sopra; altrimenti si porta in alto, con la scheda sotto. */
        fun scrollFor(top: Int, bottom: Int, room: Int, margin: Int) = if (bottom < room * 0.62f) 0 else top - margin
    }
}
