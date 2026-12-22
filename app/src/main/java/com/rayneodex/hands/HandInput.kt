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
import com.rayneodex.desktop.Typing
import com.rayneodex.math.OneEuro
import com.rayneodex.pose.EyePosition
import com.rayneodex.pose.FaceCamera
import com.rayneodex.pose.PoseHub
import com.rayneodex.render.CinemaSpatial
import com.rayneodex.tr

/**
 * Le mani comandano il desktop: l'indice sposta il puntatore dov'è il dito (visto attraverso gli occhiali), il pizzico è un
 * dito appoggiato sullo schermo. Con due mani sono due dita: ingrandire, ruotare, scorrere li fa l'app stessa. V = menu
 * contestuale, tre dita = Indietro, palmo aperto = Holo Desk, due palmi = riallinea: non serve toccare altro. Tutto sul thread di MediaPipe; gli eventi partono dal thread di [InputSender].
 */
object HandInput {
    private class One(val key: String) {
        val pose = HandPose()
        val touch = PinchTouch()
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
    }

    /** Seconda mano, da disegnare accanto al puntatore. */
    class Mark(val screen: DesktopSession.Screen, val x: Float, val y: Float, val pinched: Boolean)

    @Volatile var enabled = false
        private set
    /** Il puntatore principale sta «toccando». */
    @Volatile var grabbing = false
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

    val aim = HandAim()
    private val hands = LinkedHashMap<String, One>()
    private val eye = floatArrayOf(0f, 0.05f, 0.55f)
    private val tip = FloatArray(3)
    private val ang = FloatArray(2)
    private val rest = FloatArray(3)
    private val head = FloatArray(9)
    private var contactDisplay = -1
    private var contactDown = 0L

    fun start() {
        synchronized(this) {
            hands.clear()
            aim.reset()
            enabled = true
            calibrating = true
            status = "cerco le mani"
            guide = tr("Accendo la camera…", "Starting the camera…")
            logAt = System.nanoTime()
            frames = 0; withHand = 0; badDepth = 0; folded = 0; aimed = 0; pinches = 0; missed = 0
        }
        hint()
    }

    fun stop() {
        synchronized(this) {
            if (!enabled) return
            releaseAll()
            enabled = false
            calibrating = false
            second = null
            grabbing = false
            status = "spente"
        }
        HoloDesk.hint(null)
    }

    /** Rifà l'allineamento: serve se il telefono si è mosso. */
    fun recalibrate() {
        if (!enabled) return
        synchronized(this) { calibrating = true }
        hint()
    }

    private fun hint() = HoloDesk.hint(
        tr("Punta il cerchio con l'indice e pizzica", "Point at the circle with your index finger and pinch"),
    )

    /** Prima che la visuale si ricentri: gli assi degli schermi girano con la testa. */
    fun beforeRecenter() {
        if (!enabled) return
        val a = PoseHub.angles() ?: return
        synchronized(this) { aim.recentered(a[0], a[1]) }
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
            out[h] = One(key).also { hands[key] = it }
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
        eye[0] += 0.2f * (x - eye[0]); eye[1] += 0.2f * (y - eye[1]); eye[2] += 0.2f * (z - eye[2])
    }

    internal fun onHands(list: List<HandTracker.Hand>, focal: Float, turn: Int, front: Boolean, t: Long) {
        if (!enabled) return
        synchronized(this) {
            val rot = FaceCamera.rotation() ?: return
            PoseHub.computeHead(System.nanoTime(), head, advanceFollow = false)
            frames++
            if (t - frameAt in 1..200_000_000L) gapS += ((t - frameAt) / 1e9f - gapS) * 0.1f
            frameAt = t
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
            for (o in hands.values.toList()) if (t - o.t > if (o.touch.down) 450_000_000L else 300_000_000L) {
                if (o.touch.down) release(o)
                hands.remove(o.key)
            }
            if (hands.isEmpty()) HoloDesk.leave()
            if (list.isNotEmpty()) seenAt = System.nanoTime()
            status = when {
                hands.isEmpty() -> "cerco le mani"
                calibrating -> "da allineare"
                else -> "${hands.size} ${if (hands.size == 1) "mano" else "mani"}, ${HandTracker.costMs.toInt()} ms"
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
            "RayNeoDesk", "mani: %.0f immagini/s (camera %.0f) da %.0f ms, mano in %d su %d, indice chiuso %d, distanza strana %d (%.2f m), mira %.0f° %.0f° in %d, fuori %d, pizzichi %d (dita a %.2f), %s, viso %d%%, camera %d"
                .format(frames / secs, HandTracker.fed / secs, HandTracker.costMs, withHand, frames, folded, badDepth, lastZ, ang[0], ang[1], aimed, missed, pinches, tightest,
                    if (calibrating) "da allineare" else "allineate", (FaceCamera.seen * 100).toInt(), Prefs.cameraSpot),
        )
        logAt = now
        tightest = 9f
        HandTracker.fed = 0
        frames = 0; withHand = 0; badDepth = 0; folded = 0; aimed = 0; pinches = 0; missed = 0
    }

    private fun step(o: One, h: HandTracker.Hand, rot: FloatArray, focal: Float, turn: Int, front: Boolean, t: Long) {
        val dt = if (o.t == 0L) 0f else ((t - o.t) / 1e9f).coerceIn(0f, 0.2f)
        o.t = t
        if (o.since == 0L) o.since = t
        val was = o.pose.pinched
        val z = HandAim.depth(h.world, h.px, focal)
        o.pose.update(h.world, t, o.x * z, o.y * z)
        record?.add(h, o.pose, t)
        if (o.pose.fired != HandPose.Sign.NONE) Log.i("RayNeoDesk", "mani: gesto ${o.pose.fired}")
        // cominciando un gesto la mano si muove: vale dove si mirava prima
        if (o.pose.begun) o.touch.aimed(t, o.target)
        if (o.pose.fired != HandPose.Sign.NONE) return gesture(o)
        lastZ = z
        if (z !in 0.08f..1.2f || !o.pose.pointing) {
            if (z !in 0.08f..1.2f) {
                badDepth++
                advise(if (z < 0.08f) tr("Mano troppo vicina al telefono", "Your hand is too close to the phone") else tr("Mano troppo lontana dal telefono", "Your hand is too far from the phone"))
            } else {
                folded++
                advise(tr("Mano vista: stendi l'indice verso il cerchio", "I see your hand: point your index finger at the circle"))
            }
            if (o.touch.down) release(o)
            return
        }
        tightest = minOf(tightest, o.pose.gap)
        advise(tr("Perfetto: ora unisci pollice e indice", "Perfect: now touch thumb and index finger"))
        // dita aperte: la punta dell'indice; chiuse: il punto in cui si toccano
        val px = if (o.pose.pinched) (h.px[16] + h.px[8]) / 2 else h.px[16]
        val py = if (o.pose.pinched) (h.px[17] + h.px[9]) / 2 else h.px[17]
        PhoneTurn.toDevice(px / focal, py / focal, z, turn, front, tip)
        val spot = Prefs.cameraSpot.coerceAtLeast(CameraSpot.FRONT)
        if (!aim.angles(rot, if (spot == CameraSpot.BODY) null else eye, tip, ang, spot)) return
        var yaw = o.fx.filter(ang[0], dt)
        var pitch = o.fy.filter(ang[1], dt)
        val pressed = o.pose.pinched && !was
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
        if (HoloDesk.open && !(HoloDesk.keyboard && o.touch.down)) {
            if (o.touch.down) release(o)
            val inside = HoloDesk.point(yaw, pitch, head)
            if (inside) {
                if (pressed) HoloDesk.click() else if (o.pose.pinched) HoloDesk.repeat()
                return
            }
            if (!HoloDesk.keyboard) return
            HoloDesk.leave()
        }

        val cinema = Cinema.active && Cinema.onGlasses
        val glued = cinema && !CinemaSpatial.active // video fisso davanti agli occhi
        EyePosition.compute(head, System.nanoTime(), rest)
        val screens = DesktopSession.screens
        val fixed = o.screen?.takeIf { o.touch.down }
        val wall = when {
            cinema -> HandAim.Wall(listOf(Place.CENTER), Prefs.cinemaDeg, false, Cursor.width / Cursor.height)
            else -> HandAim.Wall(
                if (fixed != null) listOf(fixed.place) else screens.filter { it.displayId >= 0 }.map { it.place },
                Prefs.panelDeg, Prefs.curved, DesktopSession.WIDTH.toFloat() / DesktopSession.HEIGHT,
            )
        }
        val reach = if (o.touch.down) 3f else 0.12f
        val hit = if (!glued) HandAim.hit(yaw, pitch, rest, wall, reach)
            else if (HandAim.onView(yaw, pitch, head, Prefs.hfovDeg, Cursor.width / Cursor.height, reach, ang)) HandAim.Hit(Place.CENTER, ang[0], ang[1])
            else null
        if (hit == null) {
            missed++
            return
        }
        val screen = if (cinema) screens[0] else screens.firstOrNull { it.place == hit.place } ?: return
        val x = hit.u * (Cursor.width - 1)
        val y = hit.v * (Cursor.height - 1)
        o.used = t
        when {
            pressed -> {
                if (o.screen !== screen) o.touch.release()
                o.screen = screen
                o.touch.press(x, y, t)
                press(o)
            }
            o.touch.down && !o.pose.pinched -> release(o)
            o.touch.down -> if (o.touch.drag(x, y)) moveAll()
            else -> {
                if (o.screen !== screen) o.touch.release()
                o.screen = screen
                o.touch.hover(x, y, t)
            }
        }
    }

    // ------------------------------------------------------------------ gesti

    private fun gesture(o: One) {
        when (o.pose.fired) {
            HandPose.Sign.PALM ->
                // tutte e due aperte: mira persa, si ricomincia da dove si guarda (si può fare anche quando non si centra più niente)
                if (hands.values.count { it.pose.sign == HandPose.Sign.PALM } > 1) {
                    if (System.nanoTime() - alignedAt < 2_000_000_000L) return
                    alignedAt = System.nanoTime()
                    releaseAll()
                    PoseHub.recenter()
                    recalibrate()
                } else if (!calibrating) HoloDesk.toggle()
            HandPose.Sign.THREE -> if (!calibrating) back()
            HandPose.Sign.V -> if (!calibrating && !HoloDesk.modal && o.screen != null) {
                // clic destro dove si mirava
                Cursor.place(o.screen!!, o.target[0], o.target[1])
                InputSender.hover()
                InputSender.click(android.view.MotionEvent.BUTTON_SECONDARY)
            }
            else -> {}
        }
    }

    private var alignedAt = 0L

    private fun back() {
        if (HoloDesk.open) HoloDesk.close() else Typing.key(android.view.KeyEvent.KEYCODE_BACK)
    }

    // ------------------------------------------------------------------ contatti

    private fun displayOf(o: One) = if (Cinema.active) Cinema.displayId else o.screen?.displayId ?: -1

    private fun press(o: One) {
        val display = displayOf(o)
        if (display < 0) return
        ScreenButtons.hit(display, o.touch.x, o.touch.y)?.let {
            DesktopSession.active = o.screen ?: return
            ScreenButtons.press(it)
            return
        }
        val others = held()
        if (others.isNotEmpty() && display != contactDisplay) return // due dita valgono solo sullo stesso schermo
        o.contact = if (others.any { it.contact == 0 }) 1 else 0
        if (others.isEmpty()) {
            contactDisplay = display
            contactDown = android.os.SystemClock.uptimeMillis()
        }
        val all = held()
        send(if (all.size == 1) InputSender.TOUCH_DOWN else InputSender.TOUCH_MORE or (all.indexOf(o) shl 8), all)
    }

    private fun moveAll() = held().let { if (it.isNotEmpty()) send(InputSender.TOUCH_MOVE, it) }

    private fun release(o: One) {
        if (o.contact >= 0) {
            val all = held()
            send(if (all.size == 1) InputSender.TOUCH_UP else InputSender.TOUCH_LESS or (all.indexOf(o) shl 8), all)
            o.contact = -1
        }
        o.touch.release()
    }

    private fun releaseAll() = hands.values.filter { it.touch.down }.forEach { release(it) }

    private fun held() = hands.values.filter { it.contact >= 0 }.sortedBy { it.contact }

    private fun send(action: Int, all: List<One>) {
        val xy = FloatArray(all.size * 2) { if (it % 2 == 0) all[it / 2].touch.x else all[it / 2].touch.y }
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
        if (a == null || HoloDesk.modal || HoloDesk.over || calibrating) return
        Cursor.place(a.screen!!, a.touch.x, a.touch.y)
        if (held().isEmpty()) InputSender.hover()
    }

    private val CENTER = FloatArray(2)
}
