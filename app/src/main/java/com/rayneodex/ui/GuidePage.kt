package com.rayneodex.ui

import android.app.AlertDialog
import android.view.View
import android.widget.LinearLayout
import com.rayneodex.R
import com.rayneodex.tr

/** Istruzioni brevi, un argomento per scheda: si apre quella che serve. */
class GuidePage(private val k: Kit, private val info: () -> String = { "" }, private val tour: () -> Unit = {}, private val test: () -> Unit) {
    /** In fondo alla pagina: ci si arriva anche da Inizio. */
    var feedback: View? = null
        private set

    private class Topic(val icon: Int, val title: String, val lines: List<Pair<String, String>>)

    private val topics = listOf(
        Topic(R.drawable.ic_start, tr("Per iniziare", "Getting started"), listOf(
            "1" to tr("Attiva il servizio dalla pagina Inizio: si apre «Debug wireless», tocchi «Associa dispositivo con codice» e scrivi le 6 cifre nella notifica dell'app.", "Turn on the service from Home: Wireless debugging opens, tap “Pair device with pairing code” and type the 6 digits into the app's notification."),
            "2" to tr("Collega gli occhiali e tocca «Avvia il desktop».", "Plug in the glasses and tap “Start the desktop”."),
            "3" to tr("Guarda dritto davanti a te e ricentra: due dita ferme sul telefono.", "Look straight ahead and recenter: hold two fingers still on the phone."),
        )),
        Topic(R.drawable.ic_touch, tr("Mouse aereo e touchpad", "Air mouse and touchpad"), listOf(
            tr("1 dito", "1 finger") to tr("tocco = clic · doppio tocco e tieni = trascina", "tap = click · double tap and hold = drag"),
            tr("Trascinare", "Dragging") to tr("Tocca, riappoggia subito il dito e muovi. Oppure tieni premuto Volume − e muovi. Col touchpad basta anche tenere fermo il dito finché vibra. Nei siti seleziona testo e sposta schede e file.", "Tap, put your finger straight back down and move. Or hold Volume − and move. On the touchpad you can also just hold your finger still until it buzzes. On web pages it selects text and moves cards and files."),
            tr("2 dita", "2 fingers") to tr("scorri · pizzica per lo zoom (nel Cinema allarga lo schermo) · tocco = clic destro · ferme = ricentra", "scroll · pinch to zoom · tap = right click · hold still = recenter"),
            tr("3 dita", "3 fingers") to tr("su o giù = schermi più vicini o lontani · tocco = esci", "up or down = screens closer or farther · tap = exit"),
            tr("4 dita", "4 fingers") to tr("tocco = Holo Desk, il menu negli occhiali", "tap = Holo Desk, the menu in the glasses"),
            tr("Volume", "Volume") to tr("− = clic · + = clic destro", "− = click · + = right click"),
        )),
        Topic(R.drawable.ic_hand, tr("Solo con le mani", "Hands only"), listOf(
            tr("Il telefono", "The phone") to tr("Davanti a te con lo schermo verso di te, oppure girato con la camera posteriore, oppure addosso nel taschino. In verticale o in orizzontale: si adatta da solo.", "In front of you with the screen facing you, or turned around with the rear camera, or in your chest pocket. Upright or sideways: it adapts by itself."),
            tr("Inizia", "Start") to tr("Alza una mano fra te e il telefono: il puntatore compare al centro.", "Raise a hand between you and the phone: the pointer appears in the centre."),
            tr("Mano", "Hand") to tr("Muovila di pochi centimetri, come un mouse. Il puntatore si aggancia alle icone.", "Move it a few centimetres, like a mouse. The pointer snaps to icons."),
            tr("Pizzico", "Pinch") to tr("Chiudi e riapri pollice e indice = un clic. Tieni chiuso e muovi = trascina o scorri. Con due mani = ingrandisci; nel Cinema allarga lo schermo.", "Close and open thumb and index = a click. Keep closed and move = drag or scroll. With two hands = zoom."),
            tr("Polso", "Wrist") to tr("Tieni il pizzico e piega solo la mano, in su o in giù: la pagina scorre da sola finché resti piegato. Torna dritto e si ferma.", "Hold the pinch and bend only your hand, up or down: the page keeps scrolling while it stays bent. Straighten it to stop."),
            "V" to tr("Indice e medio aperti per mezzo secondo e poi lasciati = menu contestuale, dove stavi puntando. Tenuti per più di un secondo = ricentra la visuale: guarda dritto davanti a te.", "Index and middle finger open for half a second, then released = context menu, where you were pointing. Held for over a second = recenters the view: look straight ahead."),
            tr("Tre dita", "Three fingers") to tr("Indietro.", "Back."),
            tr("Pugno che si muove", "Moving fist") to tr("Chiudi la mano e muovila in su o in giù, anche solo col polso: la pagina la segue. Tenuta lontana continua a scorrere, riaprendola si ferma.", "Close your hand and move it up or down, even just with your wrist: the page follows. Held away it keeps scrolling; open your hand to stop."),
            tr("Pugno fermo", "Still fist") to tr("Tienilo per poco più di un secondo: apre o chiude l'Holo Desk: tutte le app, finestre aperte, impostazioni rapide, schermi, film. Funziona anche nel Cinema.", "Hold it for just over a second: opens or closes the Holo Desk: all your apps, open windows, quick settings, screens, films. Works in Cinema too."),
            tr("Due pugni", "Two fists") to tr("Puntatore perso? Guarda dritto e tieni chiuse tutte e due le mani: torna al centro. Se invece le allontani o le avvicini, gli schermi crescono o si stringono.", "Lost the pointer? Look straight ahead and hold both fists: it returns to the centre. If you move them apart or together instead, the screens grow or shrink."),
            tr("Scrivere", "Typing") to tr("Tocca un campo di testo: la tastiera compare negli occhiali, sotto allo schermo.", "Touch a text field: the keyboard appears in the glasses, below the screen."),
        )),
        Topic(R.drawable.ic_walk, tr("Muoversi: 6DoF", "Moving around: 6DoF"), listOf(
            tr("Seduti", "Seated") to tr("Telefono davanti a te o in mano: la camera guarda dov'è il viso. Ti sporgi e gli schermi restano fermi.", "Phone in front of you or in your hand: the camera looks for your face. Lean and the screens stay put."),
            tr("Camminando", "Walking") to tr("Telefono al petto, camera posteriore libera e in avanti. Da Inizio tocca «6DoF camminando», indossalo, guarda dritto e resta fermo finché vibra. Poi cammina: gli schermi restano nella stanza, e se ti allontani troppo ti vengono dietro.", "Phone on your chest, rear camera clear and facing forward. Tap “Walk-around 6DoF” on Home, wear it, look straight ahead and stand still until it vibrates. Then walk: the screens stay in the room, and if you go too far they come along."),
            tr("In tasca", "In your pocket") to tr("Senza camera: segue i passi dai sensori, ma può sbagliare anche di mezzo metro e non vede se ti sporgi. Le mani non funzionano. Se qualcosa si è spostato, fermati, guarda dritto e scegli Ricentra nel menu.", "No camera: it follows your steps from the sensors, but can be off by half a metre and does not see you lean. Hands do not work. If things have shifted, stop, look straight ahead and pick Recenter in the menu."),
            tr("Puntare con la testa", "Pointing with your head") to tr("Telefono addosso e mani spente: il puntatore va dove guardi. Volume − clicca e, tenuto, trascina; Volume + è il clic destro e, tenuto, apre il menu. Nei video a schermo intero il primo tocco lo sveglia soltanto. Se muovi un mouse o un anello-mouse comanda lui.", "Phone on you and hands off: the pointer goes where you look. Volume − clicks and, held, drags; Volume + is the right click and, held, opens the menu. In full screen videos the first press only wakes it. If you move a mouse or a ring mouse, that takes over."),
            tr("Serve luce", "It needs light") to tr("La camera deve vedere la stanza: al buio, coperta o davanti a una parete vuota gli schermi restano fermi rispetto a te finché non si ritrova.", "The camera must see the room: in the dark, covered or facing a blank wall, the screens stay fixed to you until it finds its place again."),
            tr("Diario della camminata", "Walk log") to tr("Mentre cammini l'app scrive i numeri dei sensori in un file sul telefono, per migliorare i conti in seguito. Niente immagini né nomi di posti, e non viene inviato niente. Restano solo le ultime due camminate.", "While you walk, the app writes the sensor numbers to a file on your phone, to improve the maths later. No images, no place names, and nothing is sent. Only the last two walks are kept."),
            "ARCore" to arNotice(),
        )),
        Topic(R.drawable.ic_windows, tr("Finestre e schermi", "Windows and screens"), listOf(
            tr("Barra", "Title bar") to tr("Trascinala per spostare; contro un bordo si aggancia a metà o a un quarto.", "Drag it to move; against an edge it snaps to a half or a quarter."),
            tr("Freccia", "Arrow") to tr("Manda la finestra sullo schermo accanto.", "Sends the window to the next screen."),
            tr("Angoli", "Corners") to tr("Schermo intero. Per uscire porta il puntatore in alto.", "Full screen. To leave, move the pointer to the top."),
            "＋ ☰" to if (Phone.dex) tr("Nella barra di DeX: aggiungi uno schermo, apri l'Holo Desk.", "In the DeX taskbar: add a screen, open the Holo Desk.") else tr("Nella barra in basso: aggiungi uno schermo, apri l'Holo Desk.", "In the taskbar at the bottom: add a screen, open the Holo Desk."),
        )),
        Topic(R.drawable.ic_cinema, tr("Video, HDR e 3D", "Video, HDR and 3D"), listOf(
            "HDR" to tr("Metti un video a schermo intero: passa da solo nel Cinema. Nel menu degli occhiali scegli HDR10.", "Put a video in full screen: it moves to Cinema by itself. Choose HDR10 in the glasses' menu."),
            "3D" to tr("Negli occhiali premi insieme volume sinistro e luminosità destra. Tutto il desktop prende profondità.", "On the glasses press left volume and right brightness together. The whole desktop gets depth."),
            "Netflix" to tr("I video protetti si vedono solo nel Cinema. Per averli in 3D usa la conversione degli occhiali.", "Protected videos only show in Cinema. For 3D use the glasses' own conversion."),
        )),
        Topic(R.drawable.ic_help, tr("Se qualcosa non va", "If something is wrong"), listOf(
            tr("Schermo storto o di lato", "Screen tilted or off to the side") to tr("Guarda dritto e ricentra. Se si muove al contrario, fai il test guidato.", "Look straight ahead and recenter. If it moves the wrong way, run the guided test."),
            tr("Le mani puntano male", "Hands point wrong") to tr("Guarda dritto e tieni chiuse tutte e due le mani: il puntatore torna al centro.", "Look straight ahead and hold both fists: the pointer returns to the centre."),
            tr("Dopo un riavvio", "After a reboot") to tr("Apri l'app col Wi-Fi acceso e aspetta qualche secondo.", "Open the app with Wi-Fi on and wait a few seconds."),
            tr("Schermo nero in un'app video", "Black screen in a video app") to tr("È protetta: aprila dal Cinema.", "It is protected: open it from Cinema."),
        ) + if (Phone.dex) emptyList() else listOf(
            tr("App a schermo intero", "Apps open full screen") to tr("La prima volta riavvia il telefono: solo allora Android permette le finestre.", "Restart the phone the first time: only then does Android allow windows."),
            tr("Il puntatore non clicca", "The pointer does not click") to tr("Su Xiaomi, Redmi e POCO accendi «Debug USB (impostazioni di sicurezza)» nelle Opzioni sviluppatore. Su OPPO, OnePlus e realme accendi «Disattiva monitoraggio autorizzazioni».", "On Xiaomi, Redmi and POCO turn on “USB debugging (Security settings)” in Developer options. On OPPO, OnePlus and realme turn on “Disable permission monitoring”."),
            tr("Gli occhiali restano neri", "The glasses stay black") to tr("La porta USB-C del telefono deve avere l'uscita video (DisplayPort). Molti telefoni economici non ce l'hanno.", "The phone's USB-C port must have video output (DisplayPort). Many budget phones do not."),
        )),
    )
    private var openTopic = 0

    /** I testi stanno nell'APK ([copiaLicenze] in build.gradle.kts): si leggono anche senza rete. */
    private fun licences() {
        val files = k.c.assets.list("licenses").orEmpty().sorted()
        AlertDialog.Builder(k.c).setTitle(tr("Licenze", "Licences"))
            .setItems(files.map { it.substringBeforeLast('.') }.toTypedArray()) { _, i ->
                val body = k.c.assets.open("licenses/" + files[i]).bufferedReader().use { it.readText() }
                AlertDialog.Builder(k.c).setTitle(files[i].substringBeforeLast('.')).setMessage(body)
                    .setPositiveButton(tr("Indietro", "Back")) { _, _ -> licences() }.show()
            }
            .setNegativeButton(tr("Chiudi", "Close"), null).show()
    }

    /** Ci si è girati verso la finestra. */
    fun view(refresh: () -> Unit): View = k.column().apply {
        addView(k.scene(R.drawable.room_window, tr("Guida", "Guide"), 250))
        addView(topics(refresh))
    }

    private fun topics(refresh: () -> Unit): View = k.column(16).apply {
        isFocusableInTouchMode = true // altrimenti il campo in fondo si prende il fuoco e apre la tastiera
        addView(k.button(k.label(R.drawable.ic_learn, tr("Tutorial: prova i gesti", "Tutorial: try the gestures")), Kit.ACCENT) { tour() }, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { bottomMargin = k.dp(12) })
        for ((i, t) in topics.withIndex()) {
            val on = i == openTopic
            val box = k.column(16)
            box.addView(k.row().apply {
                addView(k.icon(t.icon, 25, Kit.ACCENT_TEXT).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = k.dp(16) })
                addView(k.text(t.title, 18f, bold = true), LinearLayout.LayoutParams(0, Kit.WRAP, 1f))
                addView(k.text(if (on) "▴" else "▾", 16f, Kit.MUTED))
            })
            if (on) for ((a, b) in t.lines) box.addView(k.column().apply {
                setPadding(0, k.dp(12), 0, 0)
                addView(k.text(a, 15f, Kit.ACCENT_TEXT, true))
                addView(k.text(b, 15f))
            })
            addView(k.clickable(box) { openTopic = if (on) -1 else i; refresh() }, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { bottomMargin = k.dp(10) })
        }
        addView(k.button(tr("Test guidato degli occhiali", "Guided glasses test"), Kit.SOFT) { test() }, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { topMargin = k.dp(6) })
        addView(k.button(tr("Licenze", "Licences"), Kit.SOFT) { licences() }, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { topMargin = k.dp(10) })
        feedback = Feedback.card(k, info).also { addView(it, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { topMargin = k.dp(22) }) }
        addView(k.text(tr("© 2026 rikyroky91-commits. Tutti i diritti riservati.", "© 2026 rikyroky91-commits. All rights reserved."), 13f, Kit.MUTED).apply { setPadding(k.dp(4), k.dp(14), 0, 0) })
    }
}
