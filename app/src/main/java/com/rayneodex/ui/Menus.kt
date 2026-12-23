package com.rayneodex.ui

import android.view.KeyEvent
import com.rayneodex.Languages
import com.rayneodex.Prefs
import com.rayneodex.desktop.Cinema
import com.rayneodex.desktop.DesktopSession
import com.rayneodex.desktop.DesktopWindows
import com.rayneodex.desktop.HoloDesk
import com.rayneodex.desktop.HoloDesk.Tile
import com.rayneodex.desktop.Place
import com.rayneodex.hands.HandInput
import com.rayneodex.render.HdrVeil
import com.rayneodex.pose.FaceCamera
import com.rayneodex.pose.PoseHub
import com.rayneodex.lower
import com.rayneodex.R
import com.rayneodex.tr
import com.rayneodex.usb.GlassesImu

/** Quello che i menu chiedono alla schermata principale. */
interface MenuHost {
    /** Le pagine vanno riscritte da capo: i testi si leggono costruendole. */
    fun languageChanged() {}
    fun cameraChanged()
    fun phonePoseChanged()
    fun roomChanged()
    fun audio(on: Boolean)
    fun guidedTest()
    fun pair()
    fun reconnect()
    fun startHands()
    fun startInHand()
    fun spotChanged()
    fun leaveCinema()
    fun cinema3dof(on: Boolean)
    fun chooseCinema()
    /** App video installate: pacchetto e nome. */
    fun videoApps(): List<Pair<String, String>>
    fun watch(pkg: String, name: String)
    fun toggleScreen(p: Place)
    fun hasScreen(p: Place): Boolean
    fun volume(up: Boolean)
    /** Per esempio «11/15»: con gli occhiali era rimasto a 5 e il video sembrava muto (2026-12-22). */
    val volumeNow: String get() = ""
    fun stopDesktop()
    fun statusText(): CharSequence
    fun detailsText(): CharSequence
}

/** Tutte le voci dell'app, in un posto solo: pagina Impostazioni e Holo Desk usano le stesse [Prefs]. */
class Menus(private val host: MenuHost) {
    private val size = listOf(tr("Grandi", "Large"), tr("Normali", "Normal"), tr("Piccole, 4K", "Small, 4K"))
    private val colors = listOf(tr("Normali", "Normal"), tr("Vivaci", "Vivid"), "HDR", tr("HDR forte", "Strong HDR"))
    private val snap = listOf(tr("Spento", "Off"), tr("Leggero", "Light"), tr("Forte", "Strong"))
    private val room = listOf(tr("Spento", "Off"), tr("Luce", "Glow"), tr("Sala", "Theatre"), tr("Stelle", "Stars"), tr("Salotto VR", "VR lounge"))
    private val lights = listOf(tr("Spente", "Off"), tr("Soffuse", "Dim"), tr("Accese", "On"))
    private val depth = listOf(tr("Spento", "Off"), tr("Morbido", "Soft"), tr("Naturale", "Natural"), tr("Forte", "Strong"))
    private val seat = listOf(tr("Spento", "Off"), tr("Naturale", "Natural"), tr("Ampio", "Wide"))
    private val spots = listOf(tr("Davanti a me, frontale", "Facing me, front camera"), tr("Davanti a me, posteriore", "Facing me, rear camera"), tr("Addosso, posteriore", "On my chest, rear camera"))
    private val spotNames = listOf(tr("Camera: frontale", "Camera: front"), tr("Camera: posteriore", "Camera: rear"), tr("Camera: addosso", "Camera: on chest"))
    private val gestures = listOf(
        tr("Muovi la mano: il puntatore si sposta come con un mouse e si aggancia alle icone", "Move your hand: the pointer moves like with a mouse and snaps to icons"),
        tr("Pugno: il puntatore resta fermo mentre riporti la mano al centro", "Fist: the pointer stays put while you bring your hand back"),
        tr("Chiudi e riapri le dita: clic. Chiudi e muovi: trascina e scorre", "Close and open your fingers: click. Close and move: drags and scrolls"),
        tr("Due pizzichi: ingrandisce", "Two pinches: zooms"),
        tr("V con indice e medio: menu contestuale", "V sign: context menu"),
        tr("Tre dita: indietro", "Three fingers: back"),
        tr("Pugno fermo per poco più di un secondo: Holo Desk", "Still fist for just over a second: Holo Desk"),
        tr("Due pugni fermi: riallinea la mira", "Two still fists: realign the aim"),
        tr("Tocchi un campo di testo: compare la tastiera", "Touch a text field: the keyboard appears"),
    ).joinToString("\n") { "• $it" }
    private val neck = listOf(tr("Spento", "Off"), tr("Naturale", "Natural"), tr("Accentuato", "Strong"))
    private val tap = listOf(tr("Spento", "Off"), tr("Leggero", "Light"), tr("Medio", "Medium"), tr("Forte", "Hard"))
    private val restart = tr(" Vale dal prossimo avvio del desktop.", " Applies the next time you start the desktop.")
    private fun deg(v: Float) = "${v.toInt()}°"

    fun settings(): List<Group> = listOf(
        Group(R.drawable.ic_screen, tr("Schermi", "Screens"), tr("Grandezza, forma e comportamento", "Size, shape and behaviour"), listOf(
            Item.Slide(tr("Grandezza degli schermi", "Screen size"), tr("Come avvicinarsi o allontanarsi. Anche con tre dita sul telefono.", "Like stepping closer or back. Also with three fingers on the phone."),
                min = Prefs.PANEL_MIN, max = Prefs.PANEL_MAX, normal = Prefs.PANEL_NORMAL, show = ::deg, curve = true, get = { Prefs.panelDeg }) { Prefs.panelDeg = it },
            Item.Toggle(tr("Schermi curvi", "Curved screens"), tr("I bordi vengono verso di te, come un monitor curvo.", "The edges come towards you, like a curved monitor."), get = { Prefs.curved }) { Prefs.curved = it },
            Item.Pick(tr("Colori del desktop", "Desktop colours"), tr("Vivaci: più contrasto e colore. HDR: tiene gli occhiali in modalità HDR anche fuori dai video, con i colori corretti. HDR forte: senza correzione, molto carichi (in prova).", "Vivid: more contrast and colour. HDR: keeps the glasses in HDR mode outside videos too, with corrected colours. Strong HDR: no correction, very saturated (experimental)."), options = colors, get = { Prefs.colors }) { Prefs.colors = it; HdrVeil.refresh() },
            Item.Toggle(tr("Lo schermo mi segue", "Screen follows me"), tr("Segue piano lo sguardo invece di restare fermo. Comodo camminando o in treno. Con le mani o il 6DoF accesi si mette in pausa.", "Slowly follows your gaze instead of staying put. Handy when walking or on a train. Pauses while hands or 6DoF are on."), get = { Prefs.smoothFollow }) { Prefs.smoothFollow = it; PoseHub.recenter() },
            Item.Pick(if (Phone.dex) tr("Barra e icone di DeX", "DeX taskbar and icons") else tr("Barra e icone", "Taskbar and icons"), tr("Più grandi sono, meno spazio c'è per le finestre.", "The bigger they are, the less room for windows.") + restart, options = size, get = { Prefs.deskSize }) { Prefs.deskSize = it },
            Item.Pick(tr("Testi nelle finestre", "Text in windows"), tr("Ingrandisce il contenuto delle app.", "Makes the content of apps bigger.") + restart, options = listOf("100%", "125%", "150%"), get = { (Prefs.deskDpi - 100) / 25 }) { Prefs.deskDpi = 100 + it * 25 },
            Item.Toggle(tr("Tieni l'orizzonte dritto", "Keep the horizon level"), tr("Lo schermo resta orizzontale anche se inclini la testa.", "The screen stays level even when you tilt your head."), true, { Prefs.lockRoll }) { Prefs.lockRoll = it },
            Item.Slide(tr("Campo visivo degli occhiali", "Glasses field of view"), tr("Se girando la testa lo schermo ti segue un po', abbassa. Se scappa dalla parte opposta, alza.", "If the screen drifts along when you turn your head, lower it. If it runs the other way, raise it."), true,
                34f, 50f, 40.7f, { "%.1f°".format(it) }, get = { Prefs.hfovDeg }) { Prefs.hfovDeg = it },
        )),
        Group(R.drawable.ic_sofa, tr("Salotto VR", "VR lounge"), tr("Una stanza vera attorno agli schermi", "A real room around the screens"), listOf(
            Item.Toggle(tr("Sei in salotto", "Sit in the lounge"), tr("Lo schermo sta davanti al divano e illumina la stanza con i suoi colori. Con le mani prendi e lanci gli oggetti sul tavolino. Per il Cinema: Ambiente attorno al video, Salotto VR.", "The screen hangs in front of the sofa and lights the room with its colours. With your hands you can pick up and throw the things on the table. For Cinema: Room around the video, VR lounge."), get = { Prefs.vrRoom }) { Prefs.room(it) },
            Item.Pick(tr("Luci", "Lights"), tr("Soffuse o spente: i colori dello schermo si vedono di più in tutta la stanza.", "Dim or off: the colours of the screen show more across the room."), options = lights, get = { Prefs.roomLight }) { Prefs.roomLight = it },
        ), R.drawable.room_vr),
        Group(R.drawable.ic_cinema, tr("Video e Cinema", "Video and Cinema"), tr("HDR, stanza buia, luce dai colori del film", "HDR, dark room, light from the film's colours"), listOf(
            Item.Toggle(tr("Cinema automatico", "Automatic Cinema"), tr("Un video o un gioco a schermo intero sul desktop passa da solo nel Cinema; i video in HDR.", "A video or game that goes full screen on the desktop moves to Cinema by itself; videos in HDR."), get = { Prefs.autoCinema }) { Prefs.autoCinema = it },
            Item.Pick(tr("Ambiente attorno al video", "Room around the video"), tr("La luce prende i colori del film. Spegnilo se l'HDR sembra meno brillante.", "The light takes the colours of the film. Turn it off if HDR looks less bright."), options = room, get = { Prefs.ambient }) { Prefs.ambient = it; host.roomChanged() },
            Item.Toggle(tr("Giochi a 1440p nel Cinema", "Games at 1440p in Cinema"), tr("Il gioco vede uno schermo da 2560x1440 e l'immagine viene ridotta agli occhiali: più pulita, ma scalda di più. Vale dal prossimo avvio del gioco.", "The game sees a 2560x1440 screen and the picture is scaled down for the glasses: cleaner, but warmer. Applies the next time the game starts."), get = { Prefs.game1440 }) { Prefs.game1440 = it },
            Item.Slide(tr("Grandezza dello schermo del Cinema", "Cinema screen size"), tr("Più piccolo lascia vedere la stanza attorno. Durante il film: pizzica con due mani, o con due dita sul telefono, e allarga.", "Smaller lets you see the room around it. During the film: pinch with both hands, or two fingers on the phone, and spread."), min = Prefs.PANEL_MIN, max = Prefs.PANEL_MAX, curve = true, normal = Prefs.CINEMA_NORMAL, show = ::deg, get = { Prefs.cinemaDeg }) { Prefs.cinemaDeg = it },
            Item.Act(tr("Apri il Cinema", "Open Cinema"), tr("Scegli l'app: YouTube, Netflix, Prime Video...", "Pick an app: YouTube, Netflix, Prime Video..."), { tr("Scegli cosa guardare", "Choose what to watch") }) { host.chooseCinema() },
        )),
        Group(R.drawable.ic_cube, "3D", tr("Profondità su tutto il desktop", "Depth on the whole desktop"), listOf(
            Item.Live(tr("Come si accende", "How to turn it on")) { tr("Negli occhiali tieni premuti insieme volume sinistro e luminosità destra. L'app se ne accorge da sola. Se restano neri, il telefono non accetta il 3D: ripremi gli stessi tasti.", "On the glasses hold left volume and right brightness together. The app notices by itself.") },
            Item.Pick(tr("3D dal 2D", "2D to 3D"), tr("Dà profondità a video, foto e giochi normali. Più è forte, prima si stancano gli occhi.", "Adds depth to ordinary videos, photos and games. The stronger, the sooner your eyes tire."), options = depth, get = { Prefs.depth3d }) { Prefs.depth3d = it },
            Item.Pick(tr("Dove", "Where"), tr("Ovunque, o solo quando un'app è a schermo intero.", "Everywhere, or only when an app is full screen."), options = listOf(tr("Ovunque", "Everywhere"), tr("Schermo intero", "Full screen")), get = { Prefs.depthWhere }) { Prefs.depthWhere = it },
            Item.Pick(tr("Film già in 3D", "Films already in 3D"), tr("Se il file ha due immagini, scegli come sono messe e aprilo a schermo intero.", "If the file holds two pictures, choose their layout and open it full screen."),
                options = listOf(tr("No", "No"), tr("Affiancate", "Side by side"), tr("Affiancate, 32:9", "Side by side, 32:9"), tr("Sopra e sotto", "Top and bottom")), get = { Prefs.video3d }) { Prefs.video3d = it },
        )),
        Group(R.drawable.ic_head, tr("Movimento della testa", "Head movement"), tr("Sporgersi, avvicinarsi, fluidità", "Leaning, getting closer, smoothness"), listOf(
            Item.Pick(tr("6DoF da seduti", "Seated 6DoF"), tr("Ti sporgi e gli schermi restano dove sono. Usa la camera solo per sapere dov'è il viso: niente viene salvato.", "Lean and the screens stay where they are. Uses the camera only to know where your face is: nothing is saved."), options = seat, get = { Prefs.seatLevel }) { Prefs.seatLevel = it; host.cameraChanged() },
            Item.Toggle(tr("Telefono in mano", "Phone in hand"), tr("Per il 6DoF col telefono usato come trackpad o mouse: distingue i movimenti del telefono da quelli della testa. Spento: telefono appoggiato davanti a te. Con le mani accese non vale.", "For 6DoF while the phone is your trackpad or mouse: tells the phone's movements from your head's. Off: phone resting in front of you. Not used while hands are on."), get = { Prefs.phoneInHand }) { Prefs.phoneInHand = it; host.cameraChanged() },
            Item.Pick(tr("Profondità girando la testa", "Depth when turning your head"), tr("Imita lo spostamento degli occhi attorno al collo. Non usa la camera.", "Mimics how your eyes move around your neck. Does not use the camera."), options = neck, get = { Prefs.neckLevel }) { Prefs.neckLevel = it },
            Item.Toggle(tr("Risposta più pronta", "Quicker response"), tr("Disegna ogni immagine all'ultimo momento utile. Spegnila solo se vedi scatti.", "Draws each picture at the last possible moment. Turn off only if you see stutter."), true, { Prefs.lateDraw }) { Prefs.lateDraw = it },
            Item.Slide(tr("Anticipo del movimento", "Motion prediction"), tr("Se girando la testa lo schermo resta indietro, alza. Se trema o scappa avanti, abbassa.", "If the screen lags when you turn, raise it. If it shakes or runs ahead, lower it."), true, 0f, 60f, 35f, { "${it.toInt()} ms" }, get = { Prefs.predictionMs }) { Prefs.predictionMs = it },
        )),
        Group(R.drawable.ic_touch, tr("Mouse e touchpad", "Mouse and touchpad"), tr("Velocità e modi di cliccare", "Speed and ways to click"), listOf(
            Item.Slide(tr("Velocità del mouse aereo", "Air mouse speed"), "", min = 8f, max = 120f, normal = 30f, show = { "×%.1f".format(it / 30f) }, curve = true, get = { Prefs.airGain }) { Prefs.airGain = it },
            Item.Slide(tr("Velocità del touchpad", "Touchpad speed"), "", min = 0.5f, max = 6f, normal = 1.6f, show = { "×%.1f".format(it / 1.6f) }, curve = true, get = { Prefs.touchSensitivity }) { Prefs.touchSensitivity = it },
            Item.Toggle(tr("Il puntatore segue sempre", "Pointer always follows"), tr("Spento: si muove solo col pollice appoggiato.", "Off: it moves only while your thumb is on the screen."), get = { Prefs.airAlways }) { Prefs.airAlways = it },
            Item.Pick(tr("Colpetto sul retro = clic", "Tap on the back = click"), tr("Quanto forte deve essere il colpetto.", "How hard the tap must be."), options = tap, get = { Prefs.backTapLevel }) { Prefs.backTapLevel = it },
            Item.Toggle(tr("Secondo dito = clic", "Second finger = click"), tr("Solo se il puntatore non segue sempre.", "Only when the pointer does not always follow."), true, { Prefs.secondFingerClick }) { Prefs.secondFingerClick = it },
        )),
        Group(R.drawable.ic_hand, tr("Mani e camera", "Hands and camera"), tr("Tutto con le mani, senza toccare altro", "Everything with your hands, nothing to touch"), listOf(
            Item.Pick(tr("Dove sta il telefono", "Where the phone is"), tr("In verticale o in orizzontale se ne accorge da solo. Vale anche per il 6DoF da seduti, che addosso non funziona: serve vedere il viso.", "Upright or sideways, it works that out by itself. Also applies to seated 6DoF, which cannot work on your chest: it needs to see your face."),
                options = spots, get = { Prefs.cameraSpot.coerceAtLeast(0) }) { Prefs.cameraSpot = it; host.spotChanged() },
            Item.Act(tr("Usa le mani", "Use your hands"), tr("Le immagini della camera restano sul telefono e non vengono salvate.", "Camera images stay on the phone and are never saved."), { tr("Comincia", "Start") }) { host.startHands() },
            Item.Slide(tr("Velocità del puntatore con la mano", "Hand pointer speed"), tr("Più alta: basta muovere meno la mano.", "Higher: smaller hand movements are enough."), min = 0.4f, max = 2.5f, normal = 1f, show = { "×%.1f".format(it) }, curve = true, get = { Prefs.handGain }) { Prefs.handGain = it },
            Item.Pick(tr("Aggancio alle icone", "Snap to icons"), tr("Quanto il puntatore si attacca a icone e pulsanti vicini. Forte trema meno, ma ti sposta di più.", "How much the pointer sticks to nearby icons and buttons. Strong shakes less but pulls you more."), options = snap, get = { Prefs.snapLevel }) { Prefs.snapLevel = it },
            Item.Toggle(tr("Mostra le mani", "Show your hands"), tr("Disegna negli occhiali la sagoma della mano attorno al puntatore: vedi le dita chiudersi. Nel Cinema non compare.", "Draws the outline of your hand around the pointer in the glasses, so you see your fingers close. Not shown in Cinema."), get = { Prefs.showHands }) { Prefs.showHands = it },
            Item.Toggle(tr("Scorri piegando il polso", "Scroll by bending your wrist"), tr("Tieni chiusi pollice e indice e piega la mano in su o in giù: la pagina scorre finché resti piegato. Per trascinare muovi tutta la mano.", "Keep thumb and index closed and bend your hand up or down: the page scrolls while it stays bent. To drag, move your whole hand."), get = { Prefs.wristScroll }) { Prefs.wristScroll = it },
            Item.Slide(tr("Velocità dello scorrimento col polso", "Wrist scroll speed"), tr("Più alta: basta piegare meno.", "Higher: a smaller bend is enough."), min = 0.4f, max = 2.5f, normal = 1f, show = { "×%.1f".format(it) }, curve = true, get = { Prefs.wristSpeed }) { Prefs.wristSpeed = it },
            Item.Toggle(tr("La mano fa da mouse", "Hand works as a mouse"), tr("Spento: il puntatore va dove punta il dito, ma va allineato e trema di più.", "Off: the pointer goes where your finger points, but it needs aligning and shakes more."), true, { Prefs.handMouse }) { Prefs.handMouse = it; host.spotChanged() },
            Item.Live(tr("I gesti", "The gestures")) { gestures },
            Item.Act(tr("Allinea", "Align"), tr("Se la mira è spostata: punta il cerchio e pizzica. Con gli occhiali addosso basta aprire tutte e due le mani.", "If the aim is off: point at the circle and pinch. With the glasses on, just open both hands."), { tr("Allinea di nuovo", "Align again") }) { HandInput.recalibrate() },
        )),
        Group(R.drawable.ic_sound, tr("Audio", "Sound"), tr("Da dove esce il suono", "Where the sound comes from"), listOf(
            Item.Toggle(tr("Suono dagli occhiali", "Sound from the glasses"), tr("Spento: resta sul telefono. Le cuffie hanno sempre la precedenza.", "Off: it stays on the phone. Headphones always come first."), get = { Prefs.glassesAudio }) { host.audio(it) },
        )),
        Group(R.drawable.ic_glasses, tr("Occhiali", "Glasses"), tr("Sensori e orientamento", "Sensors and orientation"), listOf(
            Item.Act(tr("Test guidato", "Guided test"), tr("Un minuto, con istruzioni a voce. Mette a posto da solo gli assi.", "One minute, with spoken instructions. Sets the axes by itself."), { tr("Fai il test", "Run the test") }) { host.guidedTest() },
            Item.Act(tr("Ricalibra il sensore", "Recalibrate the sensor"), tr("Con gli occhiali fermi su un tavolo, se lo schermo scivola.", "With the glasses still on a table, if the screen drifts."), { tr("Ricalibra", "Recalibrate") }) { GlassesImu.pose.recalibrate() },
            Item.Toggle(tr("Inverti su e giù", "Flip up and down"), "", true, { Prefs.flipX }) { Prefs.autoMount = null; Prefs.flipX = it; GlassesImu.pose.rebuildMount() },
            Item.Toggle(tr("Inverti destra e sinistra", "Flip left and right"), "", true, { Prefs.flipUp }) { Prefs.autoMount = null; Prefs.flipUp = it; GlassesImu.pose.rebuildMount() },
            Item.Toggle(tr("Inverti la rotazione", "Flip rotation"), tr("Se lo schermo gira dalla parte sbagliata.", "If the screen turns the wrong way."), true, { Prefs.invertGyro }) { Prefs.autoMount = null; Prefs.invertGyro = it; GlassesImu.pose.recalibrate() },
            Item.Toggle(tr("Anteprima mossa dal telefono", "Phone moves the preview"), tr("Senza occhiali, l'anteprima segue i movimenti del telefono.", "Without glasses, the preview follows the phone's movement."), true, { Prefs.phoneFallback }) { Prefs.phoneFallback = it; host.phonePoseChanged() },
        )),
        Group(R.drawable.ic_power, tr("Avvio", "Startup"), tr("Servizio e associazione", "Service and pairing"), listOf(
            Item.Act(tr("Attiva senza altre app", "Turn on with no other app"), tr("Associa l'app al debug wireless del telefono. Si fa una volta sola.", "Pairs the app with the phone's wireless debugging. Only once."), { tr("Associa", "Pair") }) { host.pair() },
            Item.Act(tr("Ricollega", "Reconnect"), tr("Dopo un riavvio, o se il servizio si è fermato. Serve il Wi-Fi. Funziona anche con Shizuku.", "After a reboot, or if the service stopped. Needs Wi-Fi. Works with Shizuku too."), { tr("Ricollega adesso", "Reconnect now") }) { host.reconnect() },
        )),
        // il titolo anche in inglese: chi non capisce la lingua attuale deve poterlo trovare
        Group(R.drawable.ic_language, if (Languages.current == "en") "Language" else tr("Lingua", "Language") + " · Language", (listOf("en", "it", "es").map { Languages.NAMES[it] }).joinToString(", ") + "…", listOf(
            Item.Pick(tr("Lingua dell'app", "App language"), tr("Automatica: quella del telefono, o inglese se non c'è.", "Automatic: the phone's language, or English if it is not available."),
                options = listOf(tr("Automatica", "Automatic")) + Languages.NAMES.values, get = { Languages.NAMES.keys.indexOf(Prefs.language) + 1 }) {
                Prefs.language = Languages.NAMES.keys.elementAtOrElse(it - 1) { "" }
                host.languageChanged()
            },
        )),
        Group(R.drawable.ic_tools, tr("Diagnostica", "Diagnostics"), tr("Stato e dettagli tecnici", "Status and technical details"), listOf(
            Item.Live(tr("Stato", "Status")) { host.statusText() },
            Item.Live(tr("Dettagli tecnici", "Technical details"), mono = true) { host.detailsText() },
        )),
    )

    /** La pagina del salotto. */
    val lounge get() = settings().indexOfFirst { it.scene != 0 }
    val diagnostics get() = settings().size - 1

    /** Pagine dell'Holo Desk: le stesse cose, a portata di puntatore dentro gli occhiali. */
    fun holo(): List<HoloDesk.Page> {
        fun key(icon: String, name: String, code: Int) = Tile(icon, { name }, close = true) { DesktopSession.key(code) }
        fun ctrl(icon: String, name: String, code: Int) = Tile(icon, { name }, close = true) { DesktopSession.key(code, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON) }
        fun win(icon: String, name: String, act: DesktopWindows.Act) = Tile(icon, { name }, close = true) { DesktopWindows.act(act) }
        fun next(v: Int, list: List<String>) = (v + 1) % list.size
        fun save(f: () -> Unit) { f(); Prefs.save() }
        return listOf(
            HoloDesk.Page(tr("Comandi", "Controls"), listOf(
                key("⌂", "Home", KeyEvent.KEYCODE_HOME),
                key("↩", tr("Indietro", "Back"), KeyEvent.KEYCODE_BACK),
                key("❐", tr("App aperte", "Open apps"), KeyEvent.KEYCODE_APP_SWITCH),
                Tile("⌨", { tr("Tastiera", "Keyboard") }) { HoloDesk.showKeyboard() },
                Tile("◎", { tr("Ricentra", "Recenter") }, close = true) { PoseHub.recenter() },
                Tile("⏯", { tr("Play e pausa", "Play and pause") }) { DesktopSession.key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) },
                Tile("−", { tr("Volume giù", "Volume down") }) { host.volume(false) },
                Tile("＋", { tr("Volume su", "Volume up") + " · " + host.volumeNow }) { host.volume(true) },
                Tile("✋", { if (HandInput.enabled) tr("Allinea le mani", "Align hands") else tr("Usa le mani", "Use hands") }, { HandInput.enabled }, close = true) {
                    if (HandInput.enabled) HandInput.recalibrate() else host.startHands()
                },
                Tile("◉", { spotNames[Prefs.cameraSpot.coerceAtLeast(0)] }) {
                    // «addosso» si sceglie solo dal telefono: preso per sbaglio qui, le mani non si vedrebbero più
                    save { Prefs.cameraSpot = if (Prefs.cameraSpot > 0) 0 else 1 }
                    host.spotChanged()
                },
                Tile("☟", { tr("Mostra le mani", "Show hands") }, { Prefs.showHands }) { save { Prefs.showHands = !Prefs.showHands } },
                Tile("■", { tr("Ferma il desktop", "Stop the desktop") }, close = true) { host.stopDesktop() },
            )),
            HoloDesk.Page(tr("Finestra", "Window"), listOf(
                Tile("▦", { tr("Affianca tutte", "Tile all") }, close = true) { DesktopWindows.tileAll() },
                win("▢", tr("Ingrandisci o ripristina", "Maximise or restore"), DesktopWindows.Act.MAXIMIZE),
                win("⛶", tr("Schermo intero", "Full screen"), DesktopWindows.Act.FULLSCREEN),
                win("—", tr("Riduci a icona", "Minimise"), DesktopWindows.Act.MINIMIZE),
                win("⇥", tr("Schermo accanto", "Next screen"), DesktopWindows.Act.NEXT),
                win("✕", tr("Chiudi finestra", "Close window"), DesktopWindows.Act.CLOSE),
            )),
            HoloDesk.Page(tr("Modifica", "Edit"), listOf(
                ctrl("⧉", tr("Copia", "Copy"), KeyEvent.KEYCODE_C),
                ctrl("⎘", tr("Incolla", "Paste"), KeyEvent.KEYCODE_V),
                ctrl("✂", tr("Taglia", "Cut"), KeyEvent.KEYCODE_X),
                ctrl("▤", tr("Seleziona tutto", "Select all"), KeyEvent.KEYCODE_A),
                ctrl("↶", tr("Annulla", "Undo"), KeyEvent.KEYCODE_Z),
                key("⎋", "Esc", KeyEvent.KEYCODE_ESCAPE),
                key("⌦", tr("Cancella", "Delete"), KeyEvent.KEYCODE_FORWARD_DEL),
                Tile("⌨", { tr("Tastiera", "Keyboard") }) { HoloDesk.showKeyboard() },
            )),
            HoloDesk.Page(tr("Schermi", "Screens"), Place.EXTRA.map { p ->
                Tile(p.arrow, { HomePage.place(p) }, { host.hasScreen(p) }) { host.toggleScreen(p) }
            } + listOf(
                Tile("⊕", { tr("Più vicini", "Closer") }) { save { Prefs.zoomAll(1.15f) } },
                Tile("⊖", { tr("Più lontani", "Farther") }) { save { Prefs.zoomAll(1 / 1.15f) } },
                Tile("◠", { if (Prefs.curved) tr("Curvi", "Curved") else tr("Piatti", "Flat") }, { Prefs.curved }) { save { Prefs.curved = !Prefs.curved } },
                Tile("◐", { tr("Colori: ", "Colours: ") + lower(colors[Prefs.colors]) }, { Prefs.colors > 0 }) { save { Prefs.colors = next(Prefs.colors, colors) }; HdrVeil.refresh() },
                Tile("⌖", { tr("Aggancio: ", "Snap: ") + lower(snap[Prefs.snapLevel]) }, { Prefs.snapLevel > 0 }) { save { Prefs.snapLevel = next(Prefs.snapLevel, snap) } },
                Tile("⇄", { tr("Mi seguono", "Follow me") }, { Prefs.smoothFollow }) { save { Prefs.smoothFollow = !Prefs.smoothFollow }; PoseHub.recenter() },
            )),
            HoloDesk.Page(tr("Salotto VR", "VR lounge"), listOf(
                Tile("⌂", { tr("Salotto", "Lounge") }, { Prefs.vrRoom }, close = true) { save { Prefs.room(!Prefs.vrRoom) } },
                lightTile(),
                Tile("↺", { tr("Riordina il tavolino", "Tidy the table") }, close = true) { HandInput.toys?.tidy() },
                Tile("⊕", { tr("Schermo più grande", "Bigger screen") }) { save { Prefs.zoomAll(1.15f) } },
                Tile("⊖", { tr("Schermo più piccolo", "Smaller screen") }) { save { Prefs.zoomAll(1 / 1.15f) } },
            )),
            // l'elenco sta negli occhiali: sul telefono, nero, non si vedrebbe
            HoloDesk.Page(tr("Cinema", "Cinema"), host.videoApps().take(12).map { (pkg, name) -> Tile("▶", { name }, close = true) { host.watch(pkg, name) } }),
            HoloDesk.Page(tr("Video e 3D", "Video and 3D"), listOf(
                Tile("▣", { tr("Cinema automatico", "Automatic Cinema") }, { Prefs.autoCinema }) { save { Prefs.autoCinema = !Prefs.autoCinema } },
                Tile("☀", { tr("Ambiente: ", "Room: ") + lower(room[Prefs.ambient]) }, { Prefs.ambient > 0 }) { save { Prefs.ambient = next(Prefs.ambient, room) }; host.roomChanged() },
                Tile("3D", { tr("3D dal 2D: ", "2D to 3D: ") + lower(depth[Prefs.depth3d]) }, { Prefs.depth3d > 0 }) { save { Prefs.depth3d = next(Prefs.depth3d, depth) } },
                Tile("⛶", { if (Prefs.depthWhere == 0) tr("3D ovunque", "3D everywhere") else tr("3D a schermo intero", "3D full screen only") }) { save { Prefs.depthWhere = 1 - Prefs.depthWhere } },
                Tile("◫", { if (Prefs.video3d == 0) tr("Film in 3D: no", "3D films: off") else tr("Film in 3D: tipo ", "3D films: type ") + Prefs.video3d }, { Prefs.video3d > 0 }) { save { Prefs.video3d = (Prefs.video3d + 1) % 4 } },
                Tile("⤢", { if (FaceCamera.following && FaceCamera.seen < 0.2f) tr("6DoF: viso non visto", "6DoF: face not seen") else tr("6DoF: ", "6DoF: ") + lower(seat[Prefs.seatLevel]) }, { Prefs.seatLevel > 0 }) { save { Prefs.seatLevel = next(Prefs.seatLevel, seat) }; host.cameraChanged() },
                Tile("☏", { tr("Touchpad con 6DoF", "Touchpad with 6DoF") }, { FaceCamera.running && FaceCamera.inHand }, close = true) { host.startInHand() },
                Tile("♪", { tr("Suono negli occhiali", "Sound in the glasses") }, { Prefs.glassesAudio }) { host.audio(!Prefs.glassesAudio) },
            )),
        )
    }

    private fun lightTile() = Tile("☼", { tr("Luci: ", "Lights: ") + lower(lights[Prefs.roomLight]) }, { Prefs.roomLight > 0 }) { Prefs.roomLight = (Prefs.roomLight + 2) % 3; Prefs.save() }

    /** Durante un film: si comanda e si esce senza telefono. */
    fun holoCinema(): List<HoloDesk.Page> {
        fun key(icon: String, name: String, code: Int, close: Boolean = false) = Tile(icon, { name }, close = close) { Cinema.key(code) }
        return listOf(
            HoloDesk.Page(tr("Film", "Film"), listOf(
                key("⏯", tr("Play e pausa", "Play and pause"), KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE),
                key("«", tr("Indietro di 10 s", "Back 10 s"), KeyEvent.KEYCODE_DPAD_LEFT),
                key("»", tr("Avanti di 10 s", "Forward 10 s"), KeyEvent.KEYCODE_DPAD_RIGHT),
                key("↩", tr("Indietro", "Back"), KeyEvent.KEYCODE_BACK, true),
                Tile("−", { tr("Volume giù", "Volume down") }) { host.volume(false) },
                Tile("＋", { tr("Volume su", "Volume up") + " · " + host.volumeNow }) { host.volume(true) },
                Tile("⊕", { tr("Schermo più grande", "Bigger screen") }) { Prefs.zoomAll(1.15f); Prefs.save() },
                Tile("⊖", { tr("Schermo più piccolo", "Smaller screen") }) { Prefs.zoomAll(1 / 1.15f); Prefs.save() },
                Tile("⌨", { tr("Tastiera", "Keyboard") }) { HoloDesk.showKeyboard() },
                Tile("✕", { tr("Esci dal Cinema", "Leave Cinema") }, close = true) { host.leaveCinema() },
            )),
            HoloDesk.Page(tr("Vista", "View"), listOf(
                Tile("◎", { tr("Ricentra", "Recenter") }, close = true) { PoseHub.recenter() },
                Tile("◇", { if (Prefs.cinema3dof) tr("Fermo nello spazio", "Fixed in space") else tr("Segue la testa", "Follows your head") }, { Prefs.cinema3dof }) { host.cinema3dof(!Prefs.cinema3dof) },
                Tile("☀", { tr("Ambiente: ", "Room: ") + lower(room[Prefs.ambient]) }, { Prefs.ambient > 0 }) { Prefs.ambient = (Prefs.ambient + 1) % room.size; Prefs.save(); host.roomChanged() },
                lightTile(),
                Tile("↺", { tr("Riordina il tavolino", "Tidy the table") }, close = true) { HandInput.toys?.tidy() },
                Tile("✋", { if (HandInput.enabled) tr("Allinea le mani", "Align hands") else tr("Usa le mani", "Use hands") }, { HandInput.enabled }, close = true) {
                    if (HandInput.enabled) HandInput.recalibrate() else host.startHands()
                },
            )),
        )
    }
}
