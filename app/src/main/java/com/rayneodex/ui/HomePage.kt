package com.rayneodex.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.rayneodex.pose.PoseHub
import com.rayneodex.Languages
import com.rayneodex.Prefs
import com.rayneodex.BuildConfig
import com.rayneodex.R
import com.rayneodex.desktop.Place
import com.rayneodex.tr

/**
 * Prima pagina: in alto un solo passo alla volta finché manca qualcosa, poi il pulsante per partire e i modi per comandare
 * il desktop. Non sa niente di occhiali e servizi: riceve uno [State] e mostra quello.
 */
class HomePage(private val k: Kit, private val act: Actions) {
    interface Actions {
        fun startStop()
        fun pair()
        fun useShizuku()
        fun air()
        fun touch()
        fun hands()
        fun startInHand()
        /** 6DoF camminando, col telefono addosso. */
        fun walk() {}
        fun cinema()
        fun recenter()
        fun menu()
        fun tile()
        fun home()
        fun back()
        fun screen(p: Place)
        fun diagnostics()
        fun language() {}
        fun feedback() {}
        /** Impostazioni del salotto. */
        fun roomSettings() {}
        /** Si è passati dal salotto ai soli schermi, o viceversa. */
        fun roomToggled() {}
    }

    class Dot(val name: String, val value: String, val color: Int)
    data class State(
        val service: Boolean, val serviceText: String, val glasses: Boolean, val running: Boolean, val screens: List<Place>,
        val dots: List<Dot> = emptyList(),
        /** La stanza che si carica negli occhiali, 0-1; 1 = pronta o spenta. */
        val roomReady: Float = 1f,
    )

    private lateinit var guide: LinearLayout
    private lateinit var guideStep: TextView
    private lateinit var guideTitle: TextView
    private lateinit var guideText: TextView
    private lateinit var guideMain: TextView
    private lateinit var guideOther: TextView
    /** La tv: spenta è il pulsante che accende il desktop. */
    private lateinit var tv: LinearLayout
    private lateinit var tvTitle: TextView
    private lateinit var tvText: TextView
    private lateinit var stop: TextView
    private lateinit var follow: TextView
    private lateinit var plain: TextView
    private lateinit var lounge: TextView
    private lateinit var adjust: TextView
    private lateinit var switch: LinearLayout
    private lateinit var question: TextView
    private lateinit var controls: LinearLayout
    private lateinit var status: View
    private lateinit var modes: List<View>
    private lateinit var quick: Array<View>
    /** Durante il tutorial si vede tutto, anche quello che di solito aspetta il servizio. */
    var touring = false
    private var drawn = false
    private var tvOn = false
    private val dotViews = ArrayList<Triple<View, TextView, TextView>>()
    private val around = LinkedHashMap<Place, TextView>()
    lateinit var preview: FrameLayout
        private set
    lateinit var previewNote: TextView
        private set
    private lateinit var room: RoomView

    /** Testo che rimpicciolisce se la lingua lo allunga: sta dentro a un pezzo della stanza. */
    private fun fitted(s: String, max: Int, bold: Boolean, lines: Int = 1) = k.text(s, max.toFloat(), bold = bold).apply {
        gravity = Gravity.CENTER
        maxLines = lines
        setAutoSizeTextTypeUniformWithConfiguration(10, max, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
    }

    private fun press(v: View, back: Drawable?, action: () -> Unit) = v.apply {
        background = RippleDrawable(ColorStateList.valueOf(Color.argb(70, 255, 217, 160)), back, k.shape(Color.WHITE, 4))
        isClickable = true
        isFocusable = true
        setOnClickListener { action() }
    }

    /** Un posto libero è una cornice di luce, uno preso è uno schermo acceso. */
    private fun frame(on: Boolean): Drawable = if (on) GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.rgb(29, 54, 115), Color.rgb(196, 98, 52), Color.rgb(14, 65, 82), Color.rgb(10, 39, 51)),
    ).apply { setStroke(k.dp(2), Color.rgb(255, 217, 160)) }
    else GradientDrawable().apply { setColor(Color.argb(190, 20, 9, 4)); setStroke(k.dp(2), Color.rgb(226, 170, 108)) }

    private fun mode(icon: Int, name: String, help: String, action: () -> Unit) = press(k.column().apply {
        gravity = Gravity.CENTER
        contentDescription = "$name. $help"
        tooltipText = help
        addView(k.icon(icon, 34))
        addView(fitted(name, 15, true, 2).apply { setPadding(k.dp(2), k.dp(5), k.dp(2), 0) }, LinearLayout.LayoutParams(Kit.MATCH, k.dp(40)))
    }, null, action)

    val view: View = k.column().apply {
        room = RoomView(k)
        room.put(k.text("Real Dex for Glasses", 25f, bold = true).apply {
            gravity = Gravity.CENTER_VERTICAL
            letterSpacing = -0.015f
            maxLines = 1
            setAutoSizeTextTypeUniformWithConfiguration(16, 25, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        }, 20f, 6f, 270f, 46f)
        // qui e non solo nelle Impostazioni: chi non capisce la lingua deve vederlo subito
        room.put(press(k.text(k.label(R.drawable.ic_language, Languages.current.uppercase(), Kit.ACCENT_TEXT, 18), 15f, Kit.ACCENT_TEXT, true).apply {
            contentDescription = "Language"
            gravity = Gravity.CENTER
        }, null) { act.language() }, 300f, 6f, 82f, 46f)

        fun spot(p: Place, l: Float, t: Float, w: Float, h: Float) = fitted("", 15, true).also { b ->
            around[p] = b
            press(b, frame(false)) { act.screen(p) }
            room.put(b, l, t, w, h)
        }
        spot(Place.UP, 98f, 172f, 194f, 46f)
        spot(Place.LEFT, 0f, 252f, 40f, 130f)
        spot(Place.RIGHT, 350f, 252f, 40f, 130f)
        spot(Place.DOWN, 98f, 421f, 194f, 46f)

        tvTitle = fitted(tr("Avvia il desktop", "Start the desktop"), 27, true).apply { setPadding(0, k.dp(8), 0, 0) }
        tvText = fitted("", 15, false, 2).apply { setTextColor(Kit.MUTED); setPadding(k.dp(14), k.dp(2), k.dp(14), 0) }
        tv = k.column().apply {
            gravity = Gravity.CENTER
            addView(k.icon(R.drawable.ic_power, 46, Kit.GLOW))
            addView(tvTitle, LinearLayout.LayoutParams(Kit.MATCH, k.dp(44)))
            addView(tvText, LinearLayout.LayoutParams(Kit.MATCH, k.dp(40)))
        }
        press(tv, null) { act.startStop() }
        room.put(tv, 53f, 238f, 284f, 157f)

        previewNote = k.text("", 14f, Kit.MUTED).apply { gravity = Gravity.CENTER; setPadding(k.dp(20), 0, k.dp(20), 0) }
        preview = FrameLayout(k.c).apply { setBackgroundColor(Color.BLACK); visibility = View.GONE }
        preview.addView(previewNote, FrameLayout.LayoutParams(Kit.MATCH, Kit.MATCH))
        room.put(preview, 53f, 236f, 285f, 160f)

        stop = fitted("", 17, true).apply { setPadding(k.dp(8), 0, k.dp(8), 0) }
        press(stop, k.shape(Kit.STOP, 16)) { act.startStop() }
        room.put(stop, 14f, 421f, 216f, 46f)

        // solo schermi sul nero, o seduti nel salotto
        fun side(s: String, icon: Int, on: Boolean) = fitted("", 16, true).apply {
            text = k.label(icon, s, size = 20)
            contentDescription = s
            setPadding(k.dp(6), 0, k.dp(6), 0)
            setOnClickListener { enter(on) }
        }
        plain = side(tr("Solo schermi", "Screens only"), R.drawable.ic_screen, false)
        lounge = side(tr("Salotto VR", "VR lounge"), R.drawable.ic_sofa, true)
        adjust = fitted(tr("Regola", "Adjust"), 15, true).apply { setTextColor(Kit.ACCENT_TEXT); setPadding(k.dp(6), 0, k.dp(6), 0) }
        press(adjust, null) { act.roomSettings() }
        switch = k.row().apply {
            background = k.shape(Color.rgb(24, 13, 8), 16, Kit.LINE)
            addView(plain, LinearLayout.LayoutParams(0, Kit.MATCH, 1.5f))
            addView(lounge, LinearLayout.LayoutParams(0, Kit.MATCH, 1.5f))
            addView(adjust, LinearLayout.LayoutParams(0, Kit.MATCH, 1f))
        }
        room.put(switch, 14f, 497f, 362f, 52f)

        question = fitted(tr("Come vuoi comandarlo?", "How do you want to control it?"), 19, true).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setShadowLayer(k.dp(3).toFloat(), 0f, k.dp(1).toFloat(), Color.rgb(20, 8, 4))
        }
        room.put(question, 20f, 572f, 268f, 40f)
        modes = listOf(
            mode(R.drawable.ic_air, tr("Mouse aereo", "Air mouse"), tr("Muovi il telefono, tocca per cliccare", "Move the phone, tap to click")) { act.air() },
            mode(R.drawable.ic_touch, "Touchpad", tr("Il telefono come quello di un portatile", "The phone as a laptop trackpad")) { act.touch() },
            mode(R.drawable.ic_hand, tr("Mani", "Hands"), tr("Fai tutto indicando e pizzicando, senza toccare altro", "Do everything by pointing and pinching")) { act.hands() },
            mode(R.drawable.ic_cinema, tr("Cinema", "Cinema"), tr("Un film in HDR, in una stanza buia", "A film in HDR, in a dark room")) { act.cinema() },
        )
        for ((i, m) in modes.withIndex()) room.put(m, 5f + i * 95f, 618f, 95f, 94f)
        addView(room, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP))

        val below = k.column(16).apply { setPadding(paddingLeft, k.dp(4), paddingRight, paddingBottom) }
        addView(below, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP))

        // un passo alla volta
        guide = k.card(18)
        guide.background = k.shape(Kit.CARD, 20, Kit.ACCENT_EDGE)
        guideStep = k.text("", 14f, Kit.ACCENT_TEXT, true)
        guideTitle = k.text("", 22f, bold = true).apply { setPadding(0, k.dp(4), 0, k.dp(4)) }
        guideText = k.text("", 15f)
        guideMain = k.button("") {}
        guideOther = k.text("", 14.5f, Kit.ACCENT_TEXT, true).apply { gravity = Gravity.CENTER; minHeight = k.dp(48) }
        guide.addView(guideStep); guide.addView(guideTitle); guide.addView(guideText)
        guide.addView(guideMain, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { topMargin = k.dp(14) })
        guide.addView(guideOther)
        below.addView(guide, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { bottomMargin = k.dp(12) })

        // stato in quattro pallini
        val dots = List(4) {
            val dot = View(k.c).apply { background = k.shape(Kit.OFF, 5) }
            val name = k.text("", 12.5f, Kit.MUTED)
            val value = k.text("", 14.5f, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
            dotViews += Triple(dot, name, value)
            k.row().apply {
                setPadding(k.dp(12), k.dp(10), k.dp(8), k.dp(10))
                addView(dot, LinearLayout.LayoutParams(k.dp(10), k.dp(10)).apply { marginEnd = k.dp(10) })
                addView(k.column().apply { addView(name); addView(value) }, LinearLayout.LayoutParams(0, Kit.WRAP, 1f))
            }
        }
        status = k.clickable(k.column(4).apply {
            addView(k.side(dots[0], dots[1], space = 0))
            addView(k.side(dots[2], dots[3], space = 0))
        }) { act.diagnostics() }
        below.addView(status, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP))

        controls = k.column().apply {
            addView(k.gap(10))
            addView(k.tile(R.drawable.ic_seated, tr("Touchpad con 6DoF", "Touchpad with 6DoF"), tr("Telefono in mano, senza gesti: ti sporgi e gli schermi restano fermi. La camera guarda solo dov'è il viso", "Phone in hand, no gestures: lean and the screens stay put. The camera only looks for where your face is")) { act.startInHand() }, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP))
            addView(k.gap(8))
            addView(k.tile(R.drawable.ic_walk, tr("6DoF camminando", "Walk-around 6DoF"), tr("Telefono al petto o in tasca: fai dei passi e gli schermi restano nella stanza", "Phone on your chest or in your pocket: walk and the screens stay in the room")) { act.walk() }, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP))
            addView(k.title(tr("Comandi rapidi", "Quick actions")))
            val actions = k.side(
                k.button(tr("Ricentra", "Recenter"), Kit.SOFT, 14.5f) { act.recenter() },
                k.button("Holo Desk", Kit.SOFT, 14.5f) { act.menu() },
                k.button(tr("Affianca", "Tile"), Kit.SOFT, 14.5f) { act.tile() }, space = 8,
            )
            addView(actions)
            addView(k.gap(8))
            addView(k.side(
                k.button("Home", Kit.SOFT, 14.5f) { act.home() },
                k.button(tr("Indietro", "Back"), Kit.SOFT, 14.5f) { act.back() }, space = 8,
            ))
            addView(k.gap(8))
            // nelle impostazioni non si trovava (2026-12-22)
            follow = k.button("", Kit.SOFT, 14.5f) {
                Prefs.smoothFollow = !Prefs.smoothFollow
                Prefs.save()
                PoseHub.recenter()
                showRoom()
            }
            quick = arrayOf(actions, follow)
            addView(follow, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP))
        }
        below.addView(controls)
        below.addView(k.flat(k.text(k.label(R.drawable.ic_chat, tr("Idee o problemi? Scrivimi", "Ideas or problems? Write to me"), Kit.ACCENT_TEXT), 15f, Kit.ACCENT_TEXT, true).apply {
            gravity = Gravity.CENTER
            minHeight = k.dp(52)
        }) { act.feedback() }, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { topMargin = k.dp(14) })
        below.addView(k.text(BuildConfig.VERSION_NAME, 12.5f, Kit.OFF).apply { gravity = Gravity.CENTER; setPadding(0, k.dp(4), 0, k.dp(4)) })
    }

    /** Entra nel salotto o torna al nero. */
    private fun enter(on: Boolean) {
        if (on == Prefs.vrRoom) return
        Prefs.room(on)
        Prefs.save()
        room.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        showRoom()
        light(if (on) 1700 else 700)
        act.roomToggled()
    }

    private fun light(ms: Long) = room.light(
        if (Prefs.vrRoom) (if (tvOn) R.drawable.room_lit_on else R.drawable.room_lit) else if (tvOn) R.drawable.room_dark_on else R.drawable.room_dark, ms)

    /** Le tappe del tutorial su questa pagina, dall'alto in basso; [nav] = la barra in fondo. */
    fun spots(nav: View) = listOf(
        Tour.Spot(tr("Si parte da qui", "It starts here"), tr("Tocca la tv per accendere il desktop. Se manca qualcosa, qui compare il passo da fare.", "Tap the TV to turn the desktop on. If something is missing, the step to take appears here."), tv),
        Tour.Spot(tr("Aggiungi schermi", "Add screens"), tr("Fino a cinque: tocca una cornice e lo schermo compare lì, attorno a te.", "Up to five: tap a frame and the screen appears there, around you."), *around.values.toTypedArray()),
        Tour.Spot(tr("Solo schermi o salotto", "Screens only or the lounge"), tr("Solo schermi: tutto nero attorno. Salotto VR: si accendono le luci e ti ritrovi seduto in questa stanza.", "Screens only: black all around. VR lounge: the lights come on and you are sitting in this room."), switch),
        Tour.Spot(tr("Scegli come comandarlo", "Choose how to control it"), tr("Mouse aereo: punti col telefono. Touchpad: come ti sei appena allenato. Mani: solo con i gesti. Cinema: per i film.", "Air mouse: point with the phone. Touchpad: as you just practised. Hands: gestures only. Cinema: for films."), *modes.toTypedArray()),
        Tour.Spot(tr("Tutto a posto?", "All good?"), tr("Verde vuol dire pronto. Tocca qui se qualcosa non va: trovi i dettagli.", "Green means ready. Tap here if something is wrong: you will find the details."), status),
        Tour.Spot(tr("Comandi rapidi", "Quick actions"), tr("Ricentra se lo schermo è finito di lato, Affianca per ordinare le finestre. Più sotto scegli se gli schermi stanno fermi o ti seguono.", "Recenter if the screen has drifted, Tile to arrange the windows. Below, choose whether the screens stay put or follow you."), *quick),
        Tour.Spot(tr("Impostazioni e Guida", "Settings and Guide"), tr("Nelle Impostazioni regoli grandezza, velocità e lingua. La Guida spiega ogni gesto, anche quelli con le mani.", "In Settings you adjust size, speed and language. The Guide explains every gesture, hands included."), nav),
    )

    private fun showRoom() {
        val on = Prefs.vrRoom
        for ((v, sel) in listOf(plain to !on, lounge to on)) {
            v.background = RippleDrawable(ColorStateList.valueOf(Color.argb(70, 255, 217, 160)), if (sel) k.shape(Kit.ACCENT, 16) else null, k.shape(Color.WHITE, 4))
            v.isSelected = sel
            v.alpha = if (sel) 1f else 0.85f
        }
        adjust.visibility = if (on) View.VISIBLE else View.GONE
        follow.text = when {
            !Prefs.smoothFollow -> tr("Schermi fermi nello spazio  ⇄", "Screens fixed in space  ⇄")
            PoseHub.follows -> tr("Schermi che seguono lo sguardo  ⇄", "Screens follow your gaze  ⇄")
            else -> tr("Fermi finché usi mani o 6DoF  ⇄", "Fixed while using hands or 6DoF  ⇄")
        }
    }

    fun update(s: State) {
        // il desktop può spegnersi o la stanza accendersi anche dagli occhiali
        // la tv della foto è accesa solo con gli occhiali: senza, al suo posto c'è l'anteprima
        val lit = s.running && s.glasses
        val changed = tvOn != lit
        tvOn = lit
        showRoom()
        light(if (!drawn) 0 else if (changed) 600 else if (Prefs.vrRoom) 1700 else 700)
        drawn = true
        room.loading = if (s.running && Prefs.vrRoom && s.roomReady < 1f) s.roomReady else -1f
        val step: Array<String>? = when {
            !s.service -> arrayOf(
                tr("Passo 1 di 2", "Step 1 of 2"), tr("Attiva il servizio", "Turn on the service"),
                tr("Serve una volta sola: dà all'app il permesso di creare gli schermi. Niente root e niente altre app.",
                    "Only once: it lets the app create the screens. No root, no other apps."),
            )
            !s.glasses && !s.running -> arrayOf(
                tr("Passo 2 di 2", "Step 2 of 2"), tr("Collega gli occhiali", "Plug in the glasses"),
                tr("Usa il cavo USB-C e consenti l'accesso quando il telefono lo chiede. Puoi anche partire senza, con un'anteprima qui.",
                    "Use the USB-C cable and allow access when the phone asks. You can also start without them and see a preview here."),
            )
            else -> null
        }
        guide.visibility = if (step == null) View.GONE else View.VISIBLE
        if (step != null) {
            guideStep.text = step[0]; guideTitle.text = step[1]; guideText.text = step[2]
            guideMain.visibility = if (s.service) View.GONE else View.VISIBLE
            guideOther.visibility = guideMain.visibility
            guideMain.text = tr("Attiva adesso", "Turn on now")
            guideMain.setOnClickListener { act.pair() }
            guideOther.text = tr("Uso già Shizuku", "I already use Shizuku")
            guideOther.setOnClickListener { act.useShizuku() }
            if (!s.service && s.serviceText.isNotEmpty()) guideText.text = "${step[2]}\n\n${s.serviceText}"
        }
        val all = s.service || s.running || touring
        room.short = !all
        for (v in listOf(switch, question) + modes) v.visibility = if (all) View.VISIBLE else View.GONE
        // con gli occhiali la tv mostra solo che è accesa; senza, il desktop vero
        tv.visibility = if (s.running) View.INVISIBLE else View.VISIBLE
        tv.alpha = if (s.service || touring) 1f else 0.6f
        tv.contentDescription = tvTitle.text
        tvText.text = if (!s.service) tr("Prima attiva il servizio, qui sotto", "First turn on the service, below")
            else if (s.glasses) tr("Occhiali collegati, tutto pronto", "Glasses connected, all set")
            else tr("Occhiali non collegati: lo vedrai qui", "Glasses not connected: you will see it here")
        stop.text = tr("Spegni il desktop", "Turn the desktop off")
        stop.visibility = if (s.running) View.VISIBLE else View.GONE
        val down = around.getValue(Place.DOWN)
        if (s.running) room.move(down, 240f, 421f, 136f, 46f) else room.move(down, 98f, 421f, 194f, 46f)
        for ((i, d) in dotViews.withIndex()) {
            val v = s.dots.getOrNull(i) ?: continue
            d.first.background = k.shape(v.color, 5)
            d.second.text = v.name
            d.third.text = v.value
        }
        preview.visibility = if (s.running && !s.glasses) View.VISIBLE else View.GONE
        controls.visibility = if (all) View.VISIBLE else View.GONE
        for ((p, b) in around) {
            val on = p in s.screens
            if (b.tag2() == on) continue
            b.setTag(R.id.on, on)
            val wide = p == Place.UP || p == Place.DOWN
            b.text = (if (on) "✓" else "+") + if (wide) " " + place(p) else ""
            b.contentDescription = place(p) + ": " + if (on) tr("acceso", "on") else tr("spento", "off")
            press(b, frame(on)) { act.screen(p) }
        }
    }

    private fun View.tag2() = getTag(R.id.on) as? Boolean

    companion object {
        fun place(p: Place) = when (p) {
            Place.CENTER -> tr("Centro", "Center")
            Place.LEFT -> tr("Sinistra", "Left")
            Place.RIGHT -> tr("Destra", "Right")
            Place.UP -> tr("Sopra", "Above")
            Place.DOWN -> tr("Sotto", "Below")
        }
    }
}
