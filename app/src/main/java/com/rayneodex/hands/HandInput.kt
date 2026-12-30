package com.rayneodex.hands

import android.util.Log
import com.rayneodex.Prefs
import com.rayneodex.desktop.Cinema
import com.rayneodex.desktop.Cursor
import com.rayneodex.desktop.DesktopSession
import com.rayneodex.desktop.HoloDesk
import com.rayneodex.desktop.InputSender
import com.rayneodex.desktop.Place
import com.rayneodex.desktop.ScreenButtons
import com.rayneodex.desktop.SnapTargets
import com.rayneodex.desktop.Typing
import com.rayneodex.math.OneEuro
import com.rayneodex.pose.EyePosition
import com.rayneodex.pose.FaceCamera
import com.rayneodex.pose.PoseHub
import com.rayneodex.render.CinemaSpatial
import com.rayneodex.tr
import com.rayneodex.usb.GlassesImu
import com.rayneodex.vr.Toys
import com.rayneodex.vr.WebXr
import kotlin.math.abs

/**
 * Le mani comandano il desktop: l'indice sposta il puntatore dov'è il dito (visto attraverso gli occhiali), il pizzico è un
 * dito appoggiato sullo schermo. Con due mani sono due dita: ingrandire, ruotare, scorrere li fa l'app stessa (nel Cinema
 * invece allargano lo schermo, [Stretch]). V = menu
 * contestuale, tre dita = Indietro, pugno fermo = Holo Desk, due pugni = riallinea: non serve toccare altro. Tutto sul thread di MediaPipe; gli eventi partono dal thread di [InputSender].
 */
object HandInput {
    private class One(val key: String) {
        val pose = HandPose()
        val touch = PinchTouch(slop = 60f, backNs = 90_000_000L)
        val mouse = HandMouse()
        val wrist = WristScroll()
        val roll = FistScroll()
        /** Nocche all'immagine prima, in assi del telefono; [knownAt] 0 = non si sa. */
        val known = FloatArray(3)
        var knownAt = 0L
        val head = HeadAim()
        val spot = FloatArray(2)
        /** Mira la mano: strada letta ma non ancora disegnata, fino a [dueAt]; si consuma a ogni fotogramma, così fra due immagini non ci sono scatti. */
        var dueYaw = 0f
        var duePitch = 0f
        var dueAt = 0L
        var paidAt = 0L
        /** Spostamento sotto la soglia del tremito. */
        var restYaw = 0f
        var restPitch = 0f
        /** Puntatore prima di chiudere le dita: dopo un clic torna lì. */
        var pinching = false
        var dragged = false
        var homeYaw = 0f
        var homePitch = 0f
        /** Riaprendo le dita la mano torna indietro: fino ad allora non conta. */
        var openingUntil = 0L
        /** Ultima lettura in cui la mano puntava: a pugno, sugli oggetti o scorrendo il flusso non sposta niente. */
        var aimedAt = 0L
        val steps = Footsteps()
        /** Gradi al secondo di ciò che sta portando il puntatore: la testa o la mano. */
        var going = 0f
        /** Scatti di rotella al secondo chiesti dal polso. */
        var flow = 0f
        /** Dito appoggiato, stimato fra un'immagine e l'altra ([pump]), e l'ultima posizione mandata. */
        val finger = HandFlow(CALM_PX)
        var outX = 0f
        var outY = 0f
        /** Le dita toccano il bordo dell'immagine: sta per uscire. Il solo polso no, al petto ci sta quasi sempre. */
        var edge = false
        /** Trascina una finestra per la barra: il polso non c'entra. */
        var onBar = false
        /** Ha preso una levetta del menu: la lascia riaprendo le dita. */
        var sliding = false
        var shape = FloatArray(42)
        private var shapeWas: FloatArray? = null
        /** Istante a cui valgono posizione e sagoma: a metà fra le ultime due immagini, di cui si fa la media. */
        var at = 0L
        /** Di quanto l'aggancio sposta il puntatore. */
        var pullX = 0f
        var pullY = 0f

        fun seen(points: FloatArray, t: Long, before: Long) {
            val was = shapeWas?.takeIf { t - before in 1..250_000_000L }
            at = if (was == null) t else (t + before) / 2
            shape = if (was == null) points else FloatArray(42) { (points[it] + was[it]) / 2 }
            shapeWas = points
        }
        var snap: SnapTargets.Box? = null
        val memory = AimMemory()
        /** Puntava qualcosa che gira con la testa, e dove si guardava allora. */
        var locked = false
        var gazeYaw = 0f
        var gazePitch = 0f
        /** Quando le dita hanno cominciato a chiudersi, e quando hanno chiuso. */
        var closingAt = 0L
        var pinchedAt = 0L
        /** Spostamento degli occhi quando ha toccato: trascinando non cambia. */
        val eyes = FloatArray(3)
        val fx = OneEuro(minCutoff = 1.3f, beta = 0.25f)
        val fy = OneEuro(minCutoff = 1.3f, beta = 0.25f)
        val seen = FloatArray(2)
        val target = FloatArray(2)
        var t = 0L
        var screen: DesktopSession.Screen? = null
        /** Dito appoggiato: identificativo del contatto, -1 = nessuno. */
        var contact = -1
        var used = 0L
        /** Da quando è in vista. */
        var since = 0L
        /** Centro della mano nell'immagine, in frazioni della distanza. */
        var x = 0f
        var y = 0f
        /** Mano chiusa attorno a qualcosa, all'immagine prima; e da quante si è riaperta. */
        var fist = true
        var loose = 0
        /** Mentre tiene un oggetto: da quando, dita più chiuse di così non sono state, e dove sarebbe la mano senza il bordo della vista. */
        var grabbedAt = 0L
        var tightGap = 9f
        var tightCurl = 9f
        var farYaw = 0f
        var farPitch = 0f
    }

    /** Seconda mano, da disegnare accanto al puntatore. */
    class Mark(val screen: DesktopSession.Screen, val x: Float, val y: Float, val pinched: Boolean)

    /** Una mano da disegnare ([Prefs.showHands]): 21 punti in metri, x a destra e y in su, con le punte di pollice e indice attorno a zero. */
    class Shape(val key: String, val points: FloatArray, val pinched: Boolean, val scrolling: Boolean, val hold: Float,
                /** Dove, se non è quella del puntatore. */ val at: Mark?,
                /** Ora dello scatto e ora di arrivo. */ val t: Long, val born: Long)

    /** Dove passa il puntatore, da disegnare fluido fra una lettura e l'altra. */
    val trail = HandFlow(CALM_PX)
    private var trailOn: Any? = null

    /** La prima è quella del puntatore. */
    @Volatile var shapes: List<Shape> = emptyList()
        private set

    @Volatile var enabled = false
        private set
    /** Il puntatore principale sta «toccando». */
    @Volatile var grabbing = false
        private set
    /** Quanto sono chiuse le dita del puntatore, 0..1. */
    @Volatile var strength = 0f
        private set
    @Volatile var second: Mark? = null
        private set
    @Volatile var status = "spente"
        private set
    @Volatile var seenAt = 0L
        private set
    @Volatile private var calibrating = false

    /** Cosa manca perché la mano funzioni, detto a chi la usa (sotto al cerchio dell'allineamento). */
    @Volatile var guide = ""
        private set

    // contatori per il registro: si capisce dove si ferma senza guardare le immagini
    private var logAt = 0L
    @Volatile private var drawn = 0
    @Volatile private var slow = 0
    private var drawnAt = 0L

    /** Un fotogramma disegnato: se gli scatti vengono da qui e non dalla mano, il registro lo dice. */
    fun drew() {
        val now = System.nanoTime()
        if (now - drawnAt > 25_000_000L) slow++
        drawnAt = now
        drawn++
    }
    private var frames = 0
    private var withHand = 0
    private var badDepth = 0
    private var folded = 0
    private var aimed = 0
    private var pinches = 0
    private var missed = 0
    private var lastZ = 0f
    private var tightest = 9f
    private var frameAt = 0L
    /** Tempo medio fra una mano e l'altra: il disegno scorre per altrettanto. */
    @Volatile var gapS = 0.05f
        private set

    /** Gli oggetti della stanza, quando c'è ([com.rayneodex.render.RoomScene]). */
    @Volatile var toys: Toys? = null
    @Volatile private var roam: FloatArray? = null
    @Volatile private var roamAt = 0L

    /** Puntatore fuori dagli schermi: destra, alto (gradi), distanza (metri), 1 = tiene qualcosa. Null = è su uno schermo. */
    fun roaming() = roam?.takeIf { enabled && Prefs.inRoom && System.nanoTime() - roamAt < 400_000_000L }

    private fun wander(yaw: Float, pitch: Float, dist: Float, held: Boolean) {
        roam = floatArrayOf(yaw, pitch, dist, if (held) 1f else 0f)
        roamAt = System.nanoTime()
    }

    /** La mano nei pixel della camera ([FlowMouse]). */
    val flow = FlowMouse { w, h -> FlowEye(w, h) }
    val pixels get() = enabled && !paused && Prefs.handPixels && handFirst
    private val hop = FloatArray(2)

    private fun flowing(o: One) = pixels && !headLocked && o.aimedAt == o.t && flow.follows(o.key)

    val aim = HandAim()
    private val hands = LinkedHashMap<String, One>()
    private val eye = floatArrayOf(0f, 0.05f, 0.55f)
    private val tip = FloatArray(3)
    private val ang = FloatArray(2)
    private val rest = FloatArray(3)
    @Volatile private var lastYaw = 0f
    @Volatile private var lastPitch = 0f
    private val head = FloatArray(9)
    private var contactDisplay = -1
    private var contactDown = 0L

    fun start() {
        synchronized(this) {
            hands.clear()
            flow.reset()
            grip = null
            two.reset(); pulling = false; hinted = false
            aim.reset()
            enabled = true
            tipUntil = 0L
            calibrating = true
            status = "cerco le mani"
            guide = tr("Accendo la camera…", "Starting the camera…")
            logAt = System.nanoTime()
            frames = 0; withHand = 0; badDepth = 0; folded = 0; aimed = 0; pinches = 0; missed = 0
        }
        SnapTargets.start()
        hint()
    }

    fun stop() {
        SnapTargets.stop()
        com.rayneodex.pose.Trace.flush()
        synchronized(this) {
            if (!enabled) return
            releaseAll()
            enabled = false
            calibrating = false
            second = null
            shapes = emptyList()
            target = null
            grabbing = false
            status = "spente"
        }
        HoloDesk.hint(null)
    }

    /** Rifà l'allineamento: serve se il telefono si è mosso. */
    fun recalibrate() {
        if (!enabled) return
        val gaze = if (headLed) PoseHub.angles() else null
        synchronized(this) {
            calibrating = true
            // mira la testa: «Allinea» riporta il puntatore dove si guarda
            if (gaze != null && !busy) { hands.clear(); lastYaw = gaze[0]; lastPitch = gaze[1] }
        }
        hint()
    }

    @Volatile private var tipUntil = 0L
    /** Appena partiti: due parole su come si fa, senza coprire niente, finché non si vede una mano. */
    val starting get() = headAlone && System.nanoTime() < tipUntil

    /**
     * Mira la testa: non c'è niente da allineare, si parte subito. Prima il desktop restava coperto e il puntatore fermo finché la camera non trovava
     * una mano (visto dal vivo il 2026-12-29, e nella prova dell'utente il primo clic era arrivato dopo 24 secondi).
     */
    private fun ready() {
        if (!calibrating || !headLed) return
        calibrating = false
        HoloDesk.hint(null)
        // una volta sola: cambiando camera per cercare chi c'è ricominciava ogni 9 secondi e non spariva mai
        if (tipUntil == 0L) tipUntil = System.nanoTime() + 10_000_000_000L
    }

    private fun hint() = HoloDesk.hint(
        if (Prefs.handMouse) tr("Alza una mano fra te e il telefono", "Raise a hand between you and the phone")
        else tr("Punta il cerchio con l'indice e pizzica", "Point at the circle with your index finger and pinch"),
    )

    /** Prima che la visuale si ricentri: gli assi degli schermi girano con la testa. */
    fun beforeRecenter() {
        if (!enabled) return
        val a = PoseHub.angles() ?: return
        synchronized(this) {
            aim.recentered(a[0], a[1])
            for (o in hands.values) if (o.mouse.placed) o.mouse.put(o.mouse.yaw - a[0], o.mouse.pitch - a[1])
            lastYaw -= a[0]; lastPitch -= a[1]
        }
        WebXr.recentered()
    }

    private var born = 0

    /**
     * Di chi è ogni mano: quella che stava più vicino un attimo prima. «Destra» e «sinistra» di MediaPipe si scambiano da
     * sole, e ogni volta la presa cadeva e il puntatore ripartiva da capo (2026-12-22).
     */
    private fun match(list: List<HandTracker.Hand>, focal: Float, t: Long): Map<HandTracker.Hand, One> {
        val out = LinkedHashMap<HandTracker.Hand, One>()
        val at = list.associateWith { floatArrayOf((it.px[0] + it.px[18]) / 2 / focal, (it.px[1] + it.px[19]) / 2 / focal) }
        fun far(a: FloatArray, x: Float, y: Float) = kotlin.math.hypot(a[0] - x, a[1] - y)
        // la stessa mano vista due volte
        val real = list.filterIndexed { i, h -> list.take(i).none { far(at.getValue(h), at.getValue(it)[0], at.getValue(it)[1]) < 0.06f } }
        val pairs = real.flatMap { h -> hands.values.map { Triple(h, it, far(at.getValue(h), it.x, it.y)) } }.sortedBy { it.third }
        for ((h, o, d) in pairs) if (d < 0.35f && h !in out && o !in out.values) out[h] = o
        for (h in real) if (h !in out) {
            val key = "mano ${++born}"
            out[h] = One(key).also {
                hands[key] = it
                // la stessa mano persa per poco: non ricomincia l'attesa da capo
                if (goneOld && t - goneAt < 1_500_000_000L && far(at.getValue(h), goneX, goneY) < 0.35f) it.since = t - SETTLE_NS + 400_000_000L
            }
        }
        for ((h, o) in out) { o.x = at.getValue(h)[0]; o.y = at.getValue(h)[1] }
        return out
    }

    /** Dove stanno le mani viste per ultime: x e y minimi e massimi, in frazioni della distanza, negli assi del telefono. */
    @Volatile private var covers: List<FloatArray> = emptyList()
    private val corner = FloatArray(3)

    /** Una mano copre (o ha appena coperto) il viso che sta in [x],[y], largo [half] da ogni lato. */
    fun covers(x: Float, y: Float, half: Float): Boolean =
        inView() && covers.any { x + half > it[0] && x - half < it[1] && y + half > it[2] && y - half < it[3] }

    /** Una mano si è vista da pochissimo. */
    fun inView() = enabled && System.nanoTime() - seenAt < 400_000_000L

    /** Posizione degli occhi negli assi del telefono, quando la camera vede il viso. */
    fun onEyes(x: Float, y: Float, z: Float) = synchronized(this) {
        // liscia: il rettangolo del viso balla, gli occhi no
        eye[0] += 0.04f * (x - eye[0]); eye[1] += 0.04f * (y - eye[1]); eye[2] += 0.04f * (z - eye[2])
    }

    internal fun onHands(list: List<HandTracker.Hand>, focal: Float, turn: Int, front: Boolean, t: Long) {
        if (!enabled) return
        if (paused) {
            // la camera e le reti devono continuare a pieno ritmo
            if (list.isNotEmpty()) seenAt = System.nanoTime()
            return
        }
        busy = true
        try { read(list, focal, turn, front, t) } finally { busy = false }
    }

    @Volatile private var busy = false

    /** Mani lette ma senza effetto sul desktop: prova del movimento in corso ([com.rayneodex.ui.FlowCoach]). */
    @Volatile private var paused = false

    fun pause(on: Boolean) = synchronized(this) {
        if (on == paused) return@synchronized
        if (on) {
            releaseAll()
            hands.clear()
            second = null
            shapes = emptyList()
            grabbing = false
        }
        paused = on
    }

    /** La testa porta il puntatore e la mano lo ritocca. Solo se la testa la dicono gli occhiali: senza, si saprebbe solo dove guarda il telefono. */
    val headLed get() = Prefs.headAim && Prefs.handMouse && (GlassesImu.isStreaming() || PoseHub.tour != null)

    /** Il puntatore lo porta la mano, la testa aiuta ([HeadAim.assist]). */
    val handFirst get() = headLed && Prefs.handFirst

    /** Nessuna mano in vista: intanto il puntatore lo porta [HeadPointer], e la mano lo ritrova dove si guarda. */
    val headAlone get() = enabled && headLed && !calibrating && drill == null && !paused && System.nanoTime() - seenAt > 350_000_000L

    /** [HeadPointer] ha lasciato qui il puntatore. */
    fun rest(yaw: Float, pitch: Float) { lastYaw = yaw; lastPitch = pitch }

    /** Prova guidata in corso ([PinchDrill]): i pizzichi vanno a lei, al desktop non arriva niente. */
    @Volatile var drill: PinchDrill? = null

    /**
     * Mira con la testa ([HeadAim]): a ogni fotogramma, non solo a ogni immagine della camera, se no girandosi il puntatore va a scatti.
     * Dal thread del disegno: se le mani stanno lavorando si salta il giro, senza aspettare.
     */
    fun onHead() {
        if (enabled) ready()
        if (!enabled || !headLed || busy || calibrating || drill != null || paused || headLocked) return
        synchronized(this) {
            val t = System.nanoTime()
            val o = hands.values.firstOrNull { it.mouse.placed && t - it.t < 200_000_000L } ?: return
            val quick = flowing(o)
            if (o.touch.down || o.roll.on || o.pose.closing || (o.pose.waving && !(quick && o.mouse.speed >= 6f)) || toys?.holds(o.key) == true) return flow.skip()
            if (!quick) flow.skip()
            // riaprendo le dita la mano torna indietro: non conta
            else if (flow.step(t, Prefs.handGain, hop) && t >= o.openingUntil) { nudge(o, o.mouse.yaw, o.mouse.pitch, hop[0], hop[1]); o.dueAt = 0L }
            byHead(o, t)
            if (quick) { o.going = maxOf(flow.speed, o.head.speed); o.steps.add(t, o.mouse.yaw, o.mouse.pitch) }
            lastYaw = o.mouse.yaw; lastPitch = o.mouse.pitch
            if (WebXr.takes) return WebXr.aimed(lastYaw, lastPitch)
            land(o, o.mouse.yaw, o.mouse.pitch, false, t)
            show()
        }
    }

    private fun byHead(o: One, t: Long) {
        val gaze = PoseHub.angles() ?: return
        o.spot[0] = o.mouse.yaw; o.spot[1] = o.mouse.pitch
        if (handFirst) {
            // la strada della mano, distribuita fino alla prossima immagine
            val k = if (t >= o.dueAt) 1f else ((t - o.paidAt).toFloat() / (o.dueAt - o.paidAt)).coerceIn(0f, 1f)
            o.paidAt = t
            o.spot[0] += o.dueYaw * k; o.spot[1] += o.duePitch * k
            o.dueYaw -= o.dueYaw * k; o.duePitch -= o.duePitch * k
            o.head.assist(gaze[0], gaze[1], t, o.spot)
            o.going = maxOf(o.mouse.speed, o.head.speed)
            o.mouse.put(o.spot[0], o.spot[1])
            return keepInView(o.mouse)
        }
        o.head.follow(gaze[0], gaze[1], t, o.spot, home = true)
        o.going = o.head.speed
        o.mouse.put(o.spot[0], o.spot[1])
        keepInView(o.mouse)
        o.head.shift(o.mouse.yaw - o.spot[0], o.mouse.pitch - o.spot[1])
    }

    /** Quello che si sta puntando gira con la testa (video fisso, o il menu nel Cinema): la testa non può indicarlo, fa tutto la mano. */
    val headLocked get() = glued() || (HoloDesk.inCinema && HoloDesk.open)

    /** Una mano si è vista negli ultimi [ns]. */
    fun lately(ns: Long) = enabled && System.nanoTime() - seenAt < ns

    /** Il video del Cinema, come una parete con uno schermo solo. */
    fun cinemaWall() = HandAim.Wall(listOf(Place.CENTER), Prefs.cinemaDeg, false, Cursor.width / Cursor.height)

    /** Video del Cinema fisso davanti agli occhi. */
    private fun glued() = Cinema.active && Cinema.onGlasses && !CinemaSpatial.active

    private fun read(list: List<HandTracker.Hand>, focal: Float, turn: Int, front: Boolean, t: Long) {
        synchronized(this) {
            val rot = FaceCamera.rotation() ?: return
            PoseHub.computeHead(System.nanoTime(), head, advanceFollow = false)
            frames++
            if (t - frameAt in 1..200_000_000L) gapS += ((t - frameAt) / 1e9f - gapS) * 0.1f
            frameAt = t
            if (list.any { it.edge }) edge++
            if (list.isNotEmpty()) { half(list.all { it.cut }); rim = (rim + if (list.all { it.low }) 1 else -2).coerceIn(0, 60); if (rim >= 50) rimUntil = System.nanoTime() + 3_000_000_000L }
            if (list.isEmpty()) advise(tr("Non vedo la mano: alzala fra te e il telefono", "I can't see your hand: raise it between you and the phone")) else withHand++
            if (list.isNotEmpty()) covers = list.map { h ->
                val b = floatArrayOf(9f, -9f, 9f, -9f)
                for (k in 0 until 21) {
                    PhoneTurn.toDevice(h.px[k * 2] / focal, h.px[k * 2 + 1] / focal, 1f, turn, front, corner)
                    b[0] = minOf(b[0], corner[0]); b[1] = maxOf(b[1], corner[0])
                    b[2] = minOf(b[2], corner[1]); b[3] = maxOf(b[3], corner[1])
                }
                b
            }
            val who = match(list, focal, t)
            for (h in list) {
                val one = who[h] ?: continue
                step(one, h, rot, focal, turn, front, t)
            }
            // mano uscita dall'immagine: si molla la presa, ma non per un attimo perso mentre si trascina
            for (o in hands.values) if (o.touch.down && o.edge && t - o.t > 60_000_000L) {
                // uscita dal bordo mentre scorreva: si lascia la pagina finché corre, così continua da sola. Prima restava incollata al dito e si fermava
                if (o.contact >= 0 && o.touch.moved && held().size == 1) { Log.i("RayNeoDesk", "mani: uscita scorrendo"); release(o) }
                else if (o.wrist.state == WristScroll.State.ON) { coast = o.flow; release(o); pump() }
            }
            // lanciando la mano esce dall'immagine o si sfoca prima di aprirsi: l'oggetto restava fermo a mezz'aria e poi cadeva (due volte su cinque, 2026-12-30)
            toys?.let { all ->
                for (o in hands.values) if (t - o.t > 110_000_000L && all.holds(o.key)) {
                    val speed = all.speed(o.key, o.t)
                    if (speed > THROW_SPEED) letGo(o, all, o.t, speed, " (mano sparita in corsa)")
                }
            }
            for (o in hands.values.toList()) if (t - o.t > if (o.touch.down) 450_000_000L else 300_000_000L) {
                if (o.touch.down) {
                    // dita appena chiuse, e la mano è uscita dall'immagine prima di riaprirsi: era un clic. Non se era appena comparsa: passando si raccoglie, e
                    // il 2026-12-29 ha aperto così la Fotocamera, che si è presa la camera
                    val screen = o.screen
                    if (screen != null && o.contact < 0 && o.pose.pinched && !o.touch.moved && o.wrist.state != WristScroll.State.ON && o.t - o.pinchedAt < 600_000_000L && o.t - o.since > SETTLE_NS) {
                        Log.i("RayNeoDesk", "mani: uscita pizzicando")
                        tap(o, screen)
                    }
                    release(o)
                }
                toys?.release(o.key, t, false)
                hands.remove(o.key)
                two.drop(o.key)
                fistsNow()
                if (o.y < -0.4f) tooHigh(t)
                goneAt = o.t; goneX = o.x; goneY = o.y; goneOld = o.t - o.since > SETTLE_NS
            }
            if (hands.isEmpty()) HoloDesk.leave()
            if (list.isNotEmpty()) seenAt = System.nanoTime()
            status = when {
                hands.isEmpty() -> "cerco le mani"
                calibrating -> "da allineare"
                else -> "✋ ${hands.size}, ${HandTracker.costMs.toInt()} ms"
            }
            show()
            log()
        }
    }

    /** Registrazione chiesta dal PC, per tarare i gesti sulle mani vere: solo punti e misure, mai immagini. */
    @Volatile var record: HandRecord? = null

    private fun advise(s: String) {
        if (s == guide) return
        guide = s
        if (calibrating) HoloDesk.redraw()
    }

    private fun log() {
        val now = System.nanoTime()
        if (now - logAt < 3_000_000_000L) return
        val secs = (now - logAt) / 1e9f
        Log.i(
            "RayNeoDesk", "mani: %.0f immagini/s (camera %.0f) da %.0f ms, mano in %d su %d, indice chiuso %d, distanza strana %d (%.2f m), mira %.0f° %.0f° in %d, fuori %d, pizzichi %d (dita a %.2f), %s, viso %d%%, camera %d, al bordo %d, fantasmi %d, disegno %.0f al secondo con %d ritardi, flusso %.0f al secondo"
                .format(frames / secs, HandTracker.fed / secs, HandTracker.costMs, withHand, frames, folded, badDepth, lastZ, ang[0], ang[1], aimed, missed, pinches, tightest,
                    if (calibrating) "da allineare" else "allineate", (FaceCamera.seen * 100).toInt(), Prefs.cameraSpot, edge, HandTracker.faked, drawn / secs, slow, flow.followed / secs),
        )
        logAt = now
        tightest = 9f
        HandTracker.fed = 0
        HandTracker.faked = 0
        flow.followed = 0
        drawn = 0; slow = 0
        edge = 0
        frames = 0; withHand = 0; badDepth = 0; folded = 0; aimed = 0; pinches = 0; missed = 0
    }

    private fun step(o: One, h: HandTracker.Hand, rot: FloatArray, focal: Float, turn: Int, front: Boolean, t: Long) {
        val dt = if (o.t == 0L) 0f else ((t - o.t) / 1e9f).coerceIn(0f, 0.2f)
        val before = o.t
        o.t = t
        if (o.since == 0L) o.since = t
        val was = o.pose.pinched
        val z = HandAim.depth(h.world, h.px, focal)
        if (pixels && z in 0.08f..1.2f && hands.values.takeWhile { it !== o }.none { it.mouse.placed && t - it.t < 200_000_000L }) flow.hand(o.key, h.px, focal, turn, front, z, t)
        // alzando la mano, o spostandola in fretta, non si clicca
        val settled = t - o.since > (if (o.pose.calm) CALM_NS else SETTLE_NS)
        o.pose.dragging = o.touch.down && (o.touch.travel > 150f || o.wrist.state == WristScroll.State.ON)
        o.pose.update(h.world, t, o.x * z, o.y * z, settled && (!Prefs.handMouse || o.mouse.speed < 38f),
            kotlin.math.hypot(h.px[8] - h.px[16], h.px[9] - h.px[17]) * z / focal, settled && (!Prefs.handMouse || o.mouse.speed < 90f))
        if (WebXr.takes) WebXr.hand(o.key, h, focal, turn, front, rot, o.pose.pinched, o.pose.curl(h.world), t)
        if (o.pose.flick) o.closingAt = o.pose.flickFrom else if (!o.pose.closing && !o.pose.pinched) o.closingAt = 0L else if (o.closingAt == 0L) o.closingAt = t
        o.edge = h.cut
        record?.add(h, o.pose, t)
        val facing = Prefs.cameraSpot != CameraSpot.BODY
        o.seen(seen(h.world, facing), t, before)
        o.flow = 0f
        if (Prefs.wristScroll && o.pose.pinched) {
            if (!was) o.wrist.begin(h.world, h.px, focal, z, facing)
            else if (o.touch.down && dt > 0f && held().none { it !== o }) {
                val idle = o.wrist.state != WristScroll.State.ON
                o.flow = o.wrist.update(h.world, h.px, dt, Prefs.wristSpeed, !o.touch.moved || (o.touch.vertical && !o.onBar)) / dt
                if (idle && o.wrist.state == WristScroll.State.ON) {
                    Log.i("RayNeoDesk", "mani: scorre col polso")
                    lift(o)
                }
            }
        }
        drill?.let { d ->
            if (!Prefs.handMouse || !calibrating) {
                // la mano si segue lo stesso: un pizzico vale solo se non si sta spostando in fretta, come sul desktop
                if (z in 0.08f..1.2f) o.mouse.move(rot, Prefs.cameraSpot.coerceAtLeast(CameraSpot.FRONT), knuckles(h, 0) / focal, knuckles(h, 1) / focal, z, turn, front, t, 1f, true)
                if (hands.values.firstOrNull() === o) d.hand(t, (o.pose.pinched && !was) || o.pose.flick, o.pose.pinched, h.cut)
                o.pose.missed?.let { Log.i("RayNeoDesk", "mani: pizzico scartato, $it"); o.pose.missed = null }
                return
            }
        }
        if (!WebXr.takes && fists(o, h, t)) return
        if (toy(o, h, rot, focal, z, turn, front, t, !was)) return
        if (!WebXr.takes && rolls(o, h, rot, focal, z, turn, front, t)) return
        if (o.pose.fired != HandPose.Sign.NONE) Log.i("RayNeoDesk", "mani: gesto ${o.pose.fired}")
        // cominciando un gesto la mano si muove: vale dove si mirava prima
        if (o.pose.begun) o.touch.calm(t, o.target)
        if (o.pose.tapped) context(o)
        if (o.pose.fired != HandPose.Sign.NONE) return gesture(o)
        lastZ = z
        if (z !in 0.08f..1.2f || !o.pose.pointing) {
            o.mouse.lift()
            if (z !in 0.08f..1.2f) {
                badDepth++
                advise(if (z < 0.08f) tr("Mano troppo vicina al telefono", "Your hand is too close to the phone") else tr("Mano troppo lontana dal telefono", "Your hand is too far from the phone"))
            } else {
                folded++
                if (folded % 3 == 0) com.rayneodex.pose.Trace.add("f,%d,%s,%.2f,%s,%.2f,%.2f,%.3f,%.3f".format(java.util.Locale.US, t / 1_000_000, o.key.takeLast(3), o.pose.curl(h.world), o.pose.sign, o.pose.hold, z, o.x, o.y))
                advise(if (Prefs.handMouse) tr("Mano vista: apri un po' le dita", "I see your hand: open your fingers a little")
                    else tr("Mano vista: stendi l'indice verso il cerchio", "I see your hand: point your index finger at the circle"))
            }
            if (o.touch.down) release(o)
            return
        }
        tightest = minOf(tightest, o.pose.gap)
        if (Prefs.handMouse) return mouse(o, h, rot, focal, z, turn, front, t, !was)
        advise(tr("Perfetto: ora unisci pollice e indice", "Perfect: now touch thumb and index finger"))
        // dita aperte: la punta dell'indice; chiuse: il punto in cui si toccano
        val px = if (o.pose.pinched) (h.px[16] + h.px[8]) / 2 else h.px[16]
        val py = if (o.pose.pinched) (h.px[17] + h.px[9]) / 2 else h.px[17]
        PhoneTurn.toDevice(px / focal, py / focal, z, turn, front, tip)
        val spot = Prefs.cameraSpot.coerceAtLeast(CameraSpot.FRONT)
        if (!aim.angles(rot, if (spot == CameraSpot.BODY) null else eye, tip, ang, spot)) return
        var yaw = o.fx.filter(ang[0], dt)
        var pitch = o.fy.filter(ang[1], dt)
        val pressed = (o.pose.pinched && !was) || o.pose.flick
        aimed++
        if (pressed) pinches++

        if (calibrating) {
            // un pizzico mentre la mano si sta ancora alzando allineava a caso
            if (pressed && t - o.since > 400_000_000L) {
                o.seen[0] = yaw; o.seen[1] = pitch
                // nel Cinema il cerchio sta davanti agli occhi, ovunque guardino
                val at = if (HoloDesk.inCinema) PoseHub.angles() else null
                aim.calibrate(o.seen, if (at == null) CENTER else floatArrayOf(at[0], at[1]))
                o.fx.reset(); o.fy.reset()
                calibrating = false
                HoloDesk.hint(null)
            }
            return
        }
        if (o.pose.waving && !o.touch.down) return
        // Chi punta guarda dove punta: il puntatore non esce mai dalla vista, e se la mano insiste oltre il bordo la mira si
        // corregge da sola, come un mouse contro il bordo. Così un allineamento storto o il telefono spostato non lo perdono.
        PoseHub.angles()?.let { gaze ->
            val h = Prefs.hfovDeg / 2 - 0.7f
            val v = Prefs.hfovDeg * 9 / 32 - 0.7f
            val inYaw = yaw.coerceIn(gaze[0] - h, gaze[0] + h)
            val inPitch = pitch.coerceIn(gaze[1] - v, gaze[1] + v)
            if (!o.touch.down) {
                val k = (dt * 1.5f).coerceAtMost(0.3f)
                aim.nudge((inYaw - yaw) * k, (inPitch - pitch) * k)
            }
            yaw = inYaw
            pitch = inPitch
        }
        if (o.pose.closing) { yaw = o.seen[0]; pitch = o.seen[1] } else { o.seen[0] = yaw; o.seen[1] = pitch }
        land(o, yaw, pitch, pressed, t)
    }

    /**
     * Oggetti della stanza: si prendono pizzicando o chiudendo tutta la mano, come si farebbe con una lattina, e si lasciano aprendola.
     * Vero = la mano è impegnata lì: niente clic, niente gesti.
     */
    private fun toy(o: One, h: HandTracker.Hand, rot: FloatArray, focal: Float, z: Float, turn: Int, front: Boolean, t: Long, wasOpen: Boolean): Boolean {
        val all = toys?.takeIf { Prefs.inRoom && !WebXr.takes } ?: return false
        val m = o.mouse
        val curl = o.pose.curl(h.world)
        if (all.holds(o.key)) {
            if (z !in 0.08f..1.2f) return true // letta male: l'oggetto resta in mano
            val kx = knuckles(h, 0) / focal
            val ky = knuckles(h, 1) / focal
            val wasYaw = m.yaw; val wasPitch = m.pitch
            m.move(rot, Prefs.cameraSpot.coerceAtLeast(CameraSpot.FRONT), kx, ky, z, turn, front, t, Prefs.handGain, false)
            o.farYaw += m.yaw - wasYaw; o.farPitch += m.pitch - wasPitch
            keepInView(m)
            lastYaw = m.yaw; lastPitch = m.pitch
            all.carry(o.key, m.yaw, m.pitch, z, if (Prefs.cameraSpot == CameraSpot.BODY) -1 else 1, t, o.farYaw, o.farPitch)
            wander(m.yaw, m.pitch, 0.62f, true)
            val speed = all.speed(o.key, t)
            val gap = o.pose.gap
            com.rayneodex.pose.Trace.add("g,%d,%s,%.2f,%.2f,%d,%.1f,%.1f,%.2f,%.2f".format(java.util.Locale.US, t / 1_000_000, o.key.takeLast(3), gap, curl, if (o.pose.pinched) 1 else 0, o.farYaw, o.farPitch, z, speed))
            // in corsa le dita si vedono aperte per una sola immagine, e mai del tutto: basta che si siano allargate rispetto a come tenevano
            val quick = speed > THROW_SPEED
            val open = !o.pose.pinched && (curl > 1.35f && gap > 0.4f || quick && gap > 0.28f && curl > 1.2f && (gap > o.tightGap + 0.15f || curl > o.tightCurl + 0.2f))
            o.tightGap = minOf(o.tightGap, gap); o.tightCurl = minOf(o.tightCurl, curl)
            o.loose = if (open) o.loose + 1 else 0
            if (o.loose >= if (quick) 1 else 2) letGo(o, all, t, speed, "")
            return true
        }
        val fist = curl < 1.2f
        val closed = fist && !o.fist
        o.fist = fist
        if (!Prefs.handMouse || calibrating || HoloDesk.open || o.touch.down || !m.placed || z !in 0.08f..1.2f) return false
        val seen = all.aim(m.yaw, m.pitch) ?: return false
        if (!(o.pose.pinched && wasOpen) && !closed) return false
        if (!all.grab(o.key, seen, z, t)) return false
        o.loose = 0
        o.grabbedAt = t
        o.tightGap = o.pose.gap; o.tightCurl = curl
        o.farYaw = m.yaw; o.farPitch = m.pitch
        Log.i("RayNeoDesk", "mani: preso l'oggetto ${seen.index}")
        return true
    }

    private fun letGo(o: One, all: Toys, t: Long, speed: Float, how: String) {
        all.release(o.key, t)
        o.fist = true
        Log.i("RayNeoDesk", "mani: oggetto lasciato$how dopo ${(t - o.grabbedAt) / 1_000_000} ms, a %.1f m/s".format(java.util.Locale.US, speed))
    }

    /** Centro delle quattro nocche, che pizzicando restano ferme: con due sole ballava di più. [axis] 0 = x, 1 = y. */
    private fun knuckles(h: HandTracker.Hand, axis: Int) = (h.px[10 + axis] + h.px[18 + axis] + h.px[26 + axis] + h.px[34 + axis]) / 4

    private fun keepInView(m: HandMouse) {
        val gaze = PoseHub.angles() ?: CENTER
        val h = Prefs.hfovDeg / 2 - 0.7f
        val v = Prefs.hfovDeg * 9 / 32 - 0.7f
        m.put(m.yaw.coerceIn(gaze[0] - h, gaze[0] + h), m.pitch.coerceIn(gaze[1] - v, gaze[1] + v))
    }

    /** I punti come li vede chi muove la mano: la camera che lo guarda li ha a specchio. */
    private fun seen(w: FloatArray, facing: Boolean): FloatArray {
        val cx = (w[12] + w[24]) / 2
        val cy = (w[13] + w[25]) / 2
        return FloatArray(42) { i -> if (i % 2 == 1) cy - w[i / 2 * 3 + 1] else (w[i / 2 * 3] - cx) * if (facing) -1 else 1 }
    }

    /** La mano muove il puntatore come un mouse ([HandMouse]). */
    private fun mouse(o: One, h: HandTracker.Hand, rot: FloatArray, focal: Float, z: Float, turn: Int, front: Boolean, t: Long, wasOpen: Boolean) {
        val m = o.mouse
        val pressed = (o.pose.pinched && wasOpen) || o.pose.flick
        aimed++
        if (pressed) pinches++
        val lead = hands.values.takeWhile { it !== o }.firstOrNull { it.mouse.placed && t - it.t < 200_000_000L }
        val locked = headLocked
        val head = headLed && lead == null && !locked
        val kx = knuckles(h, 0) / focal
        val ky = knuckles(h, 1) / focal
        if (locked) {
            // il puntatore va con la testa, come quello che indica: girandosi non scappa dal menu
            val g = PoseHub.angles() ?: CENTER
            if (o.locked && m.placed) m.put(m.yaw + g[0] - o.gazeYaw, m.pitch + g[1] - o.gazePitch)
            o.gazeYaw = g[0]; o.gazePitch = g[1]
        }
        o.locked = locked
        val fromYaw = m.yaw
        val fromPitch = m.pitch
        val fresh = !m.placed
        o.aimedAt = t
        // la strada la dice il flusso, a ogni fotogramma ([onHead]): qui resta solo quanto va in fretta la mano, che serve ai gesti
        val quick = head && handFirst && !fresh && flowing(o)
        m.move(rot, Prefs.cameraSpot.coerceAtLeast(CameraSpot.FRONT), kx, ky, z, turn, front, t, Prefs.handGain, o.pose.closing || pressed || o.wrist.state == WristScroll.State.ON || (quick && !o.touch.down), o.touch.down && !o.touch.moved)
        o.going = m.speed
        val gaze = PoseHub.angles() ?: CENTER
        if (calibrating) {
            advise(tr("Mano vista", "Hand found"))
            if (t - o.since < 400_000_000L) return
            calibrating = false
            m.put(gaze[0], gaze[1])
            HoloDesk.hint(null)
        }
        val h2 = Prefs.hfovDeg / 2 - 0.7f
        val v2 = Prefs.hfovDeg * 9 / 32 - 0.7f
        if (lead != null && !o.touch.down && !o.pose.closing && !pressed) {
            // seconda mano: accanto alla prima, dalla parte giusta, pronta per ingrandire
            val side = (m.right - lead.mouse.right) * 60f
            m.put(lead.mouse.yaw + (if (side < 0) -1 else 1) * abs(side).coerceIn(4f, 8f), lead.mouse.pitch + ((m.up - lead.mouse.up) * 40f).coerceIn(-5f, 5f))
        } else if (!m.placed) {
            val inView = abs(lastYaw - gaze[0]) < h2 && abs(lastPitch - gaze[1]) < v2
            if (inView) m.put(lastYaw, lastPitch) else m.put(gaze[0], gaze[1])
        }
        if (head && handFirst) byHand(o, fresh, pressed, fromYaw, fromPitch, t, quick)
        else if (head) {
            if (o.touch.down || o.pose.closing || pressed) o.head.hold(o.touch.moved) else {
                // la strada lunga la fa la testa: alla mano restano i ritocchi, a metà velocità
                if (!o.head.held) o.head.nudge((m.yaw - fromYaw) * FINE, (m.pitch - fromPitch) * FINE, m.speed)
                byHead(o, System.nanoTime())
            }
        }
        // non esce mai dalla vista: al bordo si ferma, come un mouse
        m.put(m.yaw.coerceIn(gaze[0] - h2, gaze[0] + h2), m.pitch.coerceIn(gaze[1] - v2, gaze[1] + v2))
        if (lead == null) { lastYaw = m.yaw; lastPitch = m.pitch }
        ang[0] = m.yaw; ang[1] = m.pitch
        o.pose.missed?.let { Log.i("RayNeoDesk", "mani: pizzico scartato, $it"); o.pose.missed = null }
        com.rayneodex.pose.Trace.add(
            "m,%d,%s,%.2f,%d%d,%s,%.2f,%.2f,%.1f,%.1f,%.0f,%.0f,%d%d,%.2f,%.2f,%.4f,%.4f,%.0f,%.1f,%.1f".format(java.util.Locale.US, t / 1_000_000, o.key.takeLast(3), o.pose.gap,
                if (o.pose.closing) 1 else 0, if (o.pose.pinched) 1 else 0, o.pose.sign, o.pose.hold, z, m.yaw, m.pitch, o.touch.x, o.touch.y,
                if (o.snap != null) 1 else 0, if (HoloDesk.open) 1 else 0, o.pose.flat, o.pose.middle, o.x * z, o.y * z, m.speed, gaze[0], gaze[1]),
        )
        // un gesto si fa a mano ferma: se si sta spostando il puntatore la segue (restava fermo un quarto di secondo e poi saltava)
        if (WebXr.takes) { if (lead == null) WebXr.aimed(m.yaw, m.pitch); return }
        if (o.pose.waving && !o.touch.down && m.speed < 6f) return
        land(o, m.yaw, m.pitch, pressed, if (quick && !pressed && !o.touch.down && !o.pose.closing) System.nanoTime() else t)
    }

    /**
     * Mira la mano e la testa aiuta. Dal movimento appena letto ([HandMouse] l'ha già messo nel puntatore) si toglie il tremito, il resto si disegna
     * fotogramma per fotogramma in [byHead]. A dita chiuse decide solo la mano; dopo un clic il puntatore torna dov'era prima di chiuderle.
     */
    private fun byHand(o: One, fresh: Boolean, pressed: Boolean, fromYaw: Float, fromPitch: Float, t: Long, quick: Boolean) {
        val m = o.mouse
        val now = System.nanoTime()
        if (o.touch.down || o.pose.closing || pressed) {
            if (!o.pinching) { o.pinching = true; o.dragged = false; o.homeYaw = fromYaw; o.homePitch = fromPitch; if (quick) rewind(o) }
            if (o.touch.moved) o.dragged = true
            o.dueYaw = 0f; o.duePitch = 0f; o.restYaw = 0f; o.restPitch = 0f
            return o.head.hold()
        }
        if (fresh) { o.dueYaw = 0f; o.duePitch = 0f }
        else if (o.pinching) {
            o.pinching = false
            if (!o.dragged) { m.put(o.homeYaw, o.homePitch); o.openingUntil = t + OPENING_NS }
        } else if (!quick) {
            val dx = m.yaw - fromYaw
            val dy = m.pitch - fromPitch
            m.put(fromYaw, fromPitch)
            if (t >= o.openingUntil) {
                nudge(o, fromYaw, fromPitch, dx, dy)
                o.paidAt = now
                o.dueAt = now + (gapS * 1e9f).toLong().coerceIn(10_000_000L, 60_000_000L)
            }
        }
        byHead(o, now)
    }

    /** Le dita hanno cominciato a chiudersi 100 ms fa e il puntatore intanto è andato avanti: torna dov'era. Se correva non era un pizzico, e resta lì. */
    private fun rewind(o: One) {
        if (o.closingAt == 0L || !o.steps.at(o.closingAt, hop) || kotlin.math.hypot(hop[0] - o.mouse.yaw, hop[1] - o.mouse.pitch) > 2.5f) return
        o.mouse.put(hop[0], hop[1])
        o.homeYaw = hop[0]; o.homePitch = hop[1]
    }

    /** La mano ha fatto [moveX],[moveY] gradi col puntatore in [fromYaw],[fromPitch]: tolto il tremito, il resto si disegna in [byHead]. */
    private fun nudge(o: One, fromYaw: Float, fromPitch: Float, moveX: Float, moveY: Float) {
        var dx = moveX
        var dy = moveY
        // Girandosi, mano e testa vanno insieme e il puntatore passava oltre (testa 6,9 gradi, puntatore 11,7). Finché la testa gira, la mano può avvicinarlo a
        // dove si guarda ma non portarlo più in là. Sul diario del 2026-12-30: a fine girata a 4,0 gradi dallo sguardo invece di 7,8.
        PoseHub.angles()?.let { g ->
            val ax = fromYaw - g[0]
            val ay = fromPitch - g[1]
            val away = kotlin.math.hypot(ax, ay)
            val out = if (away > 0.5f) (dx * ax + dy * ay) / away else 0f
            if (out > 0f) {
                val k = out * o.head.turning * (away / 4f).coerceAtMost(1f) / away
                dx -= ax * k; dy -= ay * k
            }
        }
        o.restYaw += dx; o.restPitch += dy
        val far = kotlin.math.hypot(o.restYaw, o.restPitch)
        if (far > TREMOR) {
            val k = (far - TREMOR) / far
            o.dueYaw += o.restYaw * k; o.duePitch += o.restPitch * k
            o.restYaw -= o.restYaw * k; o.restPitch -= o.restPitch * k
        }
    }

    private class Grip(val a: One, val b: One, val size: Stretch)
    private var grip: Grip? = null

    /** Schermo del Cinema preso con due mani ([Stretch]). Vero = questa mano è impegnata lì, all'app non arriva niente. */
    private fun gripping(o: One, pressed: Boolean, t: Long): Boolean {
        fun far(a: One, b: One) = kotlin.math.hypot(a.x - b.x, a.y - b.y)
        val g = grip
        if (g == null) {
            if (!pressed || HoloDesk.open || !Cinema.active || !Cinema.onGlasses || !CinemaSpatial.active) return false
            val other = hands.values.firstOrNull { it !== o && it.pose.pinched && !it.pose.cancelled && t - it.t < 200_000_000L } ?: return false
            // il pizzico della prima mano non deve diventare un clic
            for (x in listOf(o, other)) if (x.touch.down) release(x)
            grip = Grip(other, o, Stretch(far(o, other), Prefs.cinemaDeg, Prefs.PANEL_MIN, Prefs.PANEL_MAX))
            return true
        }
        if (g.a.pose.pinched && g.b.pose.pinched && CinemaSpatial.active && !HoloDesk.open && hands[g.a.key] === g.a && hands[g.b.key] === g.b) {
            if (o !== g.a && o !== g.b) return false
            Prefs.cinemaDeg = g.size.at(far(g.a, g.b))
            return true
        }
        grip = null
        Prefs.save()
        Log.i("RayNeoDesk", "mani: schermo del Cinema a %.0f°".format(Prefs.cinemaDeg))
        return o === g.a || o === g.b
    }

    private val two = TwoFists(Prefs.PANEL_MIN, Prefs.PANEL_MAX)
    private var pulling = false
    private var hinted = false

    /** Due pugni che si allontanano o si avvicinano ([TwoFists]). Il pizzico con due mani resta lo zoom del contenuto; tenuti fermi riallineano la mira. Vero = la mano è impegnata qui. */
    private fun fists(o: One, h: HandTracker.Hand, t: Long): Boolean {
        val free = !calibrating && drill == null && !HoloDesk.keyboard && toys?.holds(o.key) != true && !o.pose.dragging && !o.roll.on
        val deg = two.step(o.key, o.pose.curl(h.world) < 1.1f, o.x, o.y, t, free, Prefs.shownDeg)
        if (deg != null) {
            pulling = true
            for (x in hands.values.filter { two.busy(it.key) }) { if (x.touch.down) release(x); x.mouse.lift() }
            Prefs.zoomTo(deg)
        }
        fistsNow()
        return two.busy(o.key)
    }

    private val shift = FloatArray(2)

    /** Un pugno solo che va su o giù ([FistScroll]): scorre la pagina sotto al puntatore, che resta dov'è. Tenuto fermo è il menu. Vero = la mano è impegnata qui. */
    private fun rolls(o: One, h: HandTracker.Hand, rot: FloatArray, focal: Float, z: Float, turn: Int, front: Boolean, t: Long): Boolean {
        PhoneTurn.toDevice(knuckles(h, 0) / focal, knuckles(h, 1) / focal, 1f, turn, front, tip)
        FistScroll.shift(rot, if (o.knownAt != 0L && t - o.knownAt < 250_000_000L) o.known else tip, tip, z.coerceIn(0.15f, 0.7f), shift)
        tip.copyInto(o.known); o.knownAt = t
        val free = Prefs.fistScroll != 0 && !calibrating && drill == null && !Cinema.active && !HoloDesk.open && !two.paired && z in 0.08f..1.2f &&
            toys?.holds(o.key) != true && !(o.touch.down && (o.contact >= 0 || o.touch.moved)) && held().isEmpty() && hands.values.none { it !== o && it.roll.on }
        val was = o.roll.on
        val v = o.roll.step(o.pose.curl(h.world), shift[0], shift[1], t, free)
        if (!o.roll.on) return false
        if (!was) {
            Log.i("RayNeoDesk", "mani: scorre col pugno")
            // chiudendo la mano pollice e indice si toccano: non deve diventare un clic
            if (o.touch.down) release(o)
        }
        o.mouse.lift()
        com.rayneodex.pose.Trace.add("r,%d,%s,%.2f,%.4f,%.4f,%.1f".format(java.util.Locale.US, t / 1_000_000, o.key.takeLast(3), o.pose.curl(h.world), shift[0], shift[1], v))
        // tirando la pagina in su si va avanti a leggere, cioè rotella in giù
        o.flow = v * Prefs.wristSpeed * if (Prefs.fistScroll == 1) -1 else 1
        pump()
        return true
    }

    /** Si vede che i pugni sono stati presi, e a presa finita la grandezza resta. */
    private fun fistsNow() {
        if (two.paired != hinted) {
            hinted = two.paired
            HoloDesk.note(if (hinted) tr("Allontana i pugni per ingrandire, avvicinali per rimpicciolire", "Move your fists apart to enlarge, together to shrink") else null)
        }
        if (pulling && !two.live) {
            pulling = false
            Prefs.save()
            Log.i("RayNeoDesk", "mani: due pugni, schermi a %.0f°".format(Prefs.shownDeg))
        }
    }

    private val snapLevel get() = if (headLed && Prefs.snapLevel == SnapTargets.MEDIUM) SnapTargets.HEAD else Prefs.snapLevel

    /** Riquadro che un pizzico premerebbe adesso, sullo schermo del puntatore: si illumina ([com.rayneodex.render.SpatialRenderer]). */
    @Volatile var target: SnapTargets.Box? = null
        private set

    /** Dal punto indicato ([yaw],[pitch]) a menu, icone, dita sullo schermo. */
    private fun land(o: One, yaw: Float, pitch: Float, pressed: Boolean, t: Long) {
        if (gripping(o, pressed, t)) return
        if (HoloDesk.open && !(HoloDesk.keyboard && o.touch.down)) {
            if (o.touch.down) release(o)
            val inside = HoloDesk.point(yaw, pitch, head)
            if (inside) {
                if (pressed) {
                    HoloDesk.click()
                    o.sliding = HoloDesk.sliding
                } else if (o.pose.pinched) HoloDesk.repeat()
                else if (o.sliding) {
                    o.sliding = false
                    HoloDesk.drop()
                }
                return
            }
            HoloDesk.leave()
            // fuori dal menu si lavora come sempre, e un tocco lo chiude: fermava tutto anche quando si era aperto per sbaglio
            if (!HoloDesk.keyboard && pressed) HoloDesk.close()
        }

        val cinema = Cinema.active && Cinema.onGlasses
        val glued = glued()
        if (o.touch.down && !pressed) o.eyes.copyInto(rest) else {
            EyePosition.compute(head, System.nanoTime(), rest)
            rest.copyInto(o.eyes)
        }
        val screens = DesktopSession.screens
        val fixed = o.screen?.takeIf { o.touch.down }
        val wall = when {
            cinema -> cinemaWall()
            else -> HandAim.Wall(
                if (fixed != null) listOf(fixed.place) else screens.filter { it.displayId >= 0 }.map { it.place },
                Prefs.panelDeg, Prefs.curved, DesktopSession.WIDTH.toFloat() / DesktopSession.HEIGHT,
            )
        }
        val room = Prefs.inRoom && toys != null
        // nel Cinema, guardando oltre il video, il puntatore resta sul suo bordo: sparire del tutto faceva credere di averlo perso
        val reach = if (o.touch.down) 3f else if (room) 0.03f else if (cinema && !pressed) 1f else 0.12f
        val hit = if (!glued) HandAim.hit(yaw, pitch, rest, wall, reach)
            else if (HandAim.onView(yaw, pitch, head, Prefs.hfovDeg, Cursor.width / Cursor.height, reach, ang)) HandAim.Hit(Place.CENTER, ang[0], ang[1])
            else null
        if (hit == null) {
            missed++
            if (room) wander(yaw, pitch, 1.5f, false)
            return
        }
        roam = null
        val screen = if (cinema) screens[0] else screens.firstOrNull { it.place == hit.place } ?: return
        val x = hit.u * (Cursor.width - 1)
        val y = hit.v * (Cursor.height - 1)
        o.used = t
        when {
            pressed -> {
                if (o.screen !== screen) o.touch.release()
                o.screen = screen
                o.touch.settleNs = if (headLed) 150_000_000L else 100_000_000L
                // pizzicando la mano fa anche 4 cm: mirando con la testa il puntatore era fermo, e di colpo diventava un trascinamento (dopo 84 ms, 2026-12-29)
                o.touch.wide = if (headLed) Float.MAX_VALUE else PinchTouch.WIDE
                o.touch.pressAt(x, y, o.closingAt, t)
                if (headLed) o.memory.wanted(if (o.closingAt != 0L) o.closingAt else t)?.let { w ->
                    if (o.snap?.same(w) != true) Log.i("RayNeoDesk", "mani: vale il pulsante di un attimo prima")
                    o.snap = w
                    val s = w.far(o.touch.x, o.touch.y)
                    if (s > 0f) o.touch.retarget(w.x(x, SnapTargets.STRONG), w.y(y, SnapTargets.STRONG))
                }
                o.onBar = !cinema && com.rayneodex.desktop.DesktopWindows.onBar(screen.displayId, o.touch.x, o.touch.y)
                // chiudendo le dita la mano si sposta: su un'icona o un pulsante quasi sempre si vuole cliccare, e i nostri
                // pulsanti non si trascinano mai
                o.touch.slop = when {
                    ScreenButtons.hit(screen.displayId, o.touch.x, o.touch.y) != null -> Float.MAX_VALUE
                    // pulsantini della barra del titolo: si trascina la barra, non loro
                    o.onBar && o.snap?.let { it.r - it.l < 90f } == true -> Float.MAX_VALUE
                    // erano 130 e 80: per scorrere servivano 2-3 cm prima che si muovesse qualcosa. Nei clic veri, passati 100 ms, la mano si sposta al massimo di 30 px
                    o.snap != null -> 60f
                    else -> 45f
                }
                if (o.pose.flick) Log.i("RayNeoDesk", "mani: pizzico veloce")
                o.pinchedAt = t
                // due mani chiuse = due dita vere, subito; con una sola si aspetta di capire se è un clic o un trascinamento
                val other = hands.values.firstOrNull { it !== o && it.touch.down && displayOf(it) == displayOf(o) }
                if (other != null) {
                    other.wrist.reset()
                    if (other.contact < 0) press(other)
                    press(o)
                }
            }
            o.touch.down && !o.pose.pinched -> {
                // Il clic parte aprendo le dita: tenerle chiuse non fa una pressione lunga, che apriva il menu dell'icona col suo
                // «Rimuovi» (2026-12-22: cancellata una cartella dal desktop). Il clic destro è la V.
                if (o.contact < 0 && !o.pose.cancelled && !o.touch.moved && o.wrist.state != WristScroll.State.ON && t - o.pinchedAt < 2_000_000_000L) tap(o, screen)
                if (o.touch.moved) Log.i("RayNeoDesk", "mani: lasciato dopo %d ms, %.0f px".format((t - o.pinchedAt) / 1_000_000, o.touch.travel))
                release(o)
            }
            // il polso scorre la pagina sotto al puntatore, che resta dov'è
            o.touch.down && o.wrist.state == WristScroll.State.ON -> pump()
            o.touch.down -> {
                // raccogliendo tutta la mano le nocche si spostano di più
                if (o.pose.gathered && o.touch.slop < 90f) o.touch.slop = 90f
                // e chi sta chiudendo il pugno del menu non trascina: prima di muovere qualcosa si aspetta di capirlo
                if (o.pose.gathered && headLed) o.touch.settleNs = 380_000_000L
                val go = o.touch.drag(x, y, t)
                // appena si muove davvero: il dito si appoggia dov'era il bersaglio e da lì trascina
                if (o.touch.moved && o.contact < 0 && t - o.pinchedAt < 2_000_000_000L) {
                    Log.i("RayNeoDesk", "mani: trascina dopo %d ms%s".format((t - o.pinchedAt) / 1_000_000, if (o.onBar) ", barra" else ""))
                    press(o)
                }
                if (go) o.finger.push(o.at, o.touch.x, o.touch.y)
            }
            else -> {
                if (o.screen !== screen) { o.touch.release(); o.memory.reset() }
                o.screen = screen
                // mira assistita; con le dita che si chiudono il bersaglio è già scelto
                if (!o.pose.closing) o.snap = SnapTargets.at(if (cinema) Cinema.displayId else screen.displayId, x, y, o.snap, o.going, snapLevel)
                if (!o.pose.closing) o.memory.add(o.snap, t)
                val s = o.snap
                if (!o.pose.closing) {
                    o.touch.hover(s?.x(x, snapLevel) ?: x, s?.y(y, snapLevel) ?: y, t)
                    o.pullX = o.touch.x - x; o.pullY = o.touch.y - y
                }
            }
        }
    }

    // ------------------------------------------------------------------ gesti

    private fun gesture(o: One) {
        when (o.pose.fired) {
            HandPose.Sign.FIST ->
                // tutti e due chiusi: mira persa, si ricomincia da dove si guarda (si può fare anche quando non si centra più niente)
                if (two.paired || hands.values.count { it.pose.sign == HandPose.Sign.FIST } > 1) {
                    if (System.nanoTime() - alignedAt < 2_000_000_000L) return
                    alignedAt = System.nanoTime()
                    releaseAll()
                    PoseHub.recenter()
                    recalibrate()
                } else if (!calibrating && !WebXr.takes) HoloDesk.toggle()
            HandPose.Sign.THREE -> if (!calibrating) back()
            HandPose.Sign.V -> if (!calibrating) {
                if (HoloDesk.open) HoloDesk.close()
                com.rayneodex.desktop.LookAhead.recenter("V", patient = false)
            }
            else -> {}
        }
    }

    /** V breve: clic destro dove si mirava. Sul video non serve, e una mano rilassata le somiglia: 4 in un minuto. */
    private fun context(o: One) {
        val screen = o.screen ?: return
        if (calibrating || HoloDesk.modal || Cinema.active || WebXr.takes) return
        Log.i("RayNeoDesk", "mani: V breve, clic destro %.0f,%.0f".format(o.target[0], o.target[1]))
        Cursor.place(screen, o.target[0], o.target[1])
        InputSender.hover()
        InputSender.click(android.view.MotionEvent.BUTTON_SECONDARY)
    }

    private var alignedAt = 0L

    /** Un'altra cosa prende le mani: quello che stavano premendo si lascia. */
    fun free() = synchronized(this) { releaseAll() }

    private fun back() {
        if (WebXr.takes) WebXr.leave?.invoke() else if (HoloDesk.open) HoloDesk.close() else Typing.key(android.view.KeyEvent.KEYCODE_BACK)
    }

    // ------------------------------------------------------------------ contatti

    private fun displayOf(o: One) = if (Cinema.active) Cinema.displayId else o.screen?.displayId ?: -1

    /** Un clic: dito giù e su nello stesso punto. */
    private fun tap(o: One, screen: DesktopSession.Screen) {
        val display = displayOf(o)
        if (display < 0 || held().isNotEmpty()) return
        Log.i("RayNeoDesk", "mani: clic %.0f,%.0f sullo schermo %d%s".format(o.touch.x, o.touch.y, screen.displayId, if (o.snap != null) ", agganciato" else ""))
        ScreenButtons.hit(display, o.touch.x, o.touch.y)?.let {
            DesktopSession.active = screen
            ScreenButtons.press(it)
            return
        }
        press(o)
    }

    /** Appoggia il dito dove il pizzico è cominciato. */
    private fun press(o: One) {
        val display = displayOf(o)
        if (display < 0) return
        val others = held()
        if (others.isNotEmpty() && display != contactDisplay) return // due dita valgono solo sullo stesso schermo
        o.contact = if (others.any { it.contact == 0 }) 1 else 0
        o.outX = o.touch.x; o.outY = o.touch.y
        o.finger.reset()
        o.finger.push(o.at, o.touch.x, o.touch.y)
        if (others.isEmpty()) {
            contactDisplay = display
            contactDown = android.os.SystemClock.uptimeMillis()
        }
        val all = held()
        send(if (all.size == 1) InputSender.TOUCH_DOWN else InputSender.TOUCH_MORE or (all.indexOf(o) shl 8), all)
        pump()
    }

    private var pumper: Thread? = null
    private var pumpAt = 0L
    private var ticks = 0f
    /** Rotella che continua da sola, sempre più piano: la mano è uscita dall'immagine mentre scorreva col polso. */
    private var coast = 0f
    private val spotOut = FloatArray(2)

    /**
     * Dita appoggiate e rotella 90 volte al secondo: alle app arrivavano solo le 28 letture della camera, a intervalli irregolari, e le pagine
     * scorrevano a scatti qualunque cosa facesse il puntatore. Il thread vive solo finché serve.
     */
    private fun pump() {
        if (pumper != null) return
        pumpAt = System.nanoTime()
        pumper = Thread({ while (beat()) Thread.sleep(10) }, "mani-90").apply { priority = Thread.MAX_PRIORITY - 2; start() }
    }

    private fun beat(): Boolean = synchronized(this) {
        val now = System.nanoTime()
        val dt = ((now - pumpAt) / 1e9f).coerceIn(0f, 0.05f)
        pumpAt = now
        val all = held()
        var go = false
        for (o in all) if (o.touch.moved && o.finger.at(now, spotOut) && kotlin.math.hypot(spotOut[0] - o.outX, spotOut[1] - o.outY) > 0.4f) {
            o.outX = spotOut[0]; o.outY = spotOut[1]
            go = true
        }
        if (go) send(InputSender.TOUCH_MOVE, all)
        val wrist = hands.values.firstOrNull { it.roll.on || (it.touch.down && it.wrist.state == WristScroll.State.ON) }
        if (wrist != null) coast = 0f else {
            coast *= kotlin.math.exp(-dt / 0.3f)
            if (abs(coast) < 0.5f) coast = 0f
        }
        ticks += (if (wrist == null) coast else if (now - wrist.t < 250_000_000L) wrist.flow else 0f) * dt
        // frazioni troppo piccole si perdono: molte app arrotondano ai pixel interi
        if (abs(ticks) >= 0.04f) { if (all.isEmpty()) InputSender.scroll(ticks); ticks = 0f }
        val more = all.isNotEmpty() || wrist != null || coast != 0f
        if (!more) { pumper = null; ticks = 0f }
        more
    }

    /** Alza il dito, se è appoggiato. */
    private fun lift(o: One) {
        if (o.contact < 0) return
        val all = held()
        send(if (all.size == 1) InputSender.TOUCH_UP else InputSender.TOUCH_LESS or (all.indexOf(o) shl 8), all)
        o.contact = -1
    }

    private var highAt = 0L
    private var highUntil = 0L
    /** La mano continua a uscire dall'alto dell'immagine: 14 volte su 16 nella prova del 2026-12-29. */
    val high get() = enabled && System.nanoTime() < highUntil

    private var cut = 0
    private var cutUntil = 0L
    /** Per due secondi la camera ha visto solo mezza mano: le dita fuori dall'immagine sono inventate, e il puntatore con loro (2026-12-29). */
    val cutOff get() = enabled && System.nanoTime() < cutUntil

    private var rim = 0
    private var rimUntil = 0L
    /** Il palmo sta da un po' sul bordo dell'immagine: pizzicando la mano scende di 3-5 cm ed esce (63% delle letture nella prova da seduti del 2026-12-29). */
    val onRim get() = enabled && System.nanoTime() < rimUntil

    private fun half(is1: Boolean) {
        cut = (cut + if (is1) 1 else -2).coerceIn(0, 60)
        if (cut >= 56) cutUntil = System.nanoTime() + 3_000_000_000L
    }

    private fun tooHigh(t: Long) {
        if (highAt != 0L && t - highAt < 15_000_000_000L) highUntil = System.nanoTime() + 5_000_000_000L
        highAt = t
    }

    private fun release(o: One) {
        lift(o)
        o.touch.release()
        o.wrist.reset()
    }

    private fun releaseAll() = hands.values.filter { it.touch.down }.forEach { release(it) }

    private fun held() = hands.values.filter { it.contact >= 0 }.sortedBy { it.contact }

    private fun send(action: Int, all: List<One>) {
        val xy = FloatArray(all.size * 2) { if (it % 2 == 0) all[it / 2].outX else all[it / 2].outY }
        InputSender.touch(contactDisplay, action, IntArray(all.size) { all[it].contact }, xy, contactDown)
    }

    /** Puntatore normale = mano usata per ultima; l'altra si disegna a parte. */
    private fun show() {
        val live = hands.values.filter { it.screen != null && it.used != 0L && (it.touch.down || it.t - it.used < 200_000_000L) }
            .sortedByDescending { if (it.touch.down) Long.MAX_VALUE else it.used }
        val a = live.firstOrNull()
        val b = live.getOrNull(1)
        second = b?.let { Mark(it.screen!!, it.touch.x, it.touch.y, it.touch.down) }
        grabbing = a?.touch?.down == true
        strength = if (grabbing) 1f else a?.pose?.strength ?: 0f
        val lead = a ?: hands.values.firstOrNull()
        shapes = if (calibrating) emptyList() else listOfNotNull(lead?.let { it to null }, b?.let { it to second }).map { (o, at) ->
            Shape(o.key, o.shape, o.pose.pinched, o.roll.on || o.wrist.state == WristScroll.State.ON, if (o.roll.on || o.pose.sign == HandPose.Sign.NONE) 0f else o.pose.hold, at, o.at, System.nanoTime())
        }
        target = a?.takeIf { !it.touch.moved && !HoloDesk.over && !calibrating }?.snap
        if (a == null || HoloDesk.over || calibrating) return
        Cursor.place(a.screen!!, a.touch.x, a.touch.y)
        if (trailOn !== a.screen) { trailOn = a.screen; trail.reset() }
        // mirando con la testa il puntatore si muove a ogni lettura dei sensori: è già fluido
        if (!headLed) {
            trail.push(a.at, a.touch.x - a.pullX, a.touch.y - a.pullY, a.touch.moved || !(a.pose.closing || a.pose.pinched), a.pullX, a.pullY)
        }
        if (held().isNotEmpty()) return
        // nel lettore ogni movimento tiene accesi i comandi: il tremito no
        val now = System.nanoTime()
        if (Cinema.active && now - hoverAt < 1_000_000_000L && kotlin.math.hypot(Cursor.x - hoverX, Cursor.y - hoverY) < 3f) return
        hoverAt = now; hoverX = Cursor.x; hoverY = Cursor.y
        InputSender.hover()
    }

    private var hoverAt = 0L
    private var hoverX = 0f
    private var hoverY = 0f
    private val CENTER = FloatArray(2)
    /** Quanto conta la mano quando il puntatore lo porta la testa. */
    private const val FINE = 0.5f
    /** Gradi: a mano ferma le letture ballano di 1,5-3,4 mm, cioè fino a 0,7 gradi da un capo all'altro. Restano fuori senza filtri, quindi senza ritardo. */
    private const val TREMOR = 0.35f
    private const val OPENING_NS = 160_000_000L

    /** Mano appena comparsa: niente clic. A 0,6 s ne partivano da soli alzandola, quasi tutti entro 1,3 s (2026-12-22). */
    /** Mano in corsa, m/s: tenendo un oggetto fermo o spostandolo piano non ci si arriva. */
    private const val THROW_SPEED = 0.9f
    private const val SETTLE_NS = 1_300_000_000L
    /** Se nel frattempo è rimasta ben aperta. Al bordo dell'immagine la mano sparisce spesso, e ogni volta si aspettava 1,3 s. */
    private const val CALM_NS = 600_000_000L
    /** Sotto questa velocità il puntatore non si anticipa: 3 gradi al secondo. */
    private const val CALM_PX = 144f
    private var goneAt = 0L
    private var goneX = 0f
    private var goneY = 0f
    private var goneOld = false
    private var edge = 0
}
