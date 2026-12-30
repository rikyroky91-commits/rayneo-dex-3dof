package com.rayneodex.hands

import kotlin.math.exp
import kotlin.math.hypot

/**
 * Mira con la testa e con la mano insieme (chiesto dall'utente, 2026-12-29: «unire la mira assistita con i movimenti della testa, non rinunciare
 * completamente all'hand tracking»): girando la testa il puntatore arriva vicino a quello che si guarda, la mano lo ritocca ([nudge]) e pizzica. Gli occhiali non leggono gli occhi, ma la testa la misurano 500 volte al secondo e quasi senza tremolio, molto meglio di
 * quanto la camera veda una mano. Trascinando comanda invece la mano ([hold]); lasciata la presa il puntatore riparte da dov'è, e lo
 * scarto dal centro si consuma mentre la testa gira, così non salta mai.
 *
 * Solo conti. Angoli in gradi negli assi degli schermi.
 */
class HeadAim {
    private val smooth = HandLead(slow = 1.6f, quick = 1.2f, lead = 0f, calm = 1f)
    private var offYaw = 0f
    private var offPitch = 0f
    /** Ritocco della mano: piccolo, e torna a zero da solo. */
    private var handYaw = 0f
    private var handPitch = 0f
    private var lastYaw = 0f
    private var lastPitch = 0f
    private var at = 0L
    var held = true
        private set
    private var from = false
    private var fromYaw = 0f
    private var fromPitch = 0f

    private var moved = true

    /**
     * Comanda la mano, o le dita si stanno chiudendo: il puntatore non segue la testa. [dragged] = la mano lo sta portando davvero altrove, e poi si
     * riparte da lì. Con un semplice pizzico no: chiudendo le dita la mano si sposta sempre un po', e di clic in clic il puntatore si allontanava dallo
     * sguardo (mano vera ripassata il 2026-12-29: 1 clic su 11 sull'icona guardata).
     */
    fun hold(dragged: Boolean = true) {
        if (!held) moved = false
        held = true
        if (dragged) moved = true
    }

    /** Se si sta per ripartire: il puntatore è lì. */
    fun start(yaw: Float, pitch: Float) { from = true; fromYaw = yaw; fromPitch = pitch }

    private var rawYaw = 0f
    private var rawPitch = 0f
    private var slackX = 0f
    private var slackY = 0f

    /**
     * La mano si è spostata di tanti gradi. I primi [SLACK] non contano, in qualunque verso: le letture della mano ballano di 1,5-3,4 mm anche a mano
     * ferma, e così il tremito resta fuori senza filtri, cioè senza ritardo.
     *
     * [speed] = gradi al secondo della mano: chi la alza o la porta altrove non sta ritoccando. Nella prova del 2026-12-29, seduti e a testa ferma, così
     * il puntatore attraversava tutta la vista (da -17 a +8 gradi). Per lo stesso motivo la mano non lo allontana più di [REACH] da dove si guarda.
     */
    fun nudge(yaw: Float, pitch: Float, speed: Float = 0f) {
        // girando la testa la mano le va dietro: il ritocco vale quando ci si è fermati
        val part = ((FAST - speed) / (FAST - CAREFUL)).coerceIn(0f, 1f) * ((TURNING - smooth.speed) / (TURNING - QUIET)).coerceIn(0f, 1f)
        if (part == 0f) { slackX = 0f; slackY = 0f; return }
        touch(yaw * part, pitch * part)
    }

    private fun touch(yaw: Float, pitch: Float) {
        slackX += yaw
        slackY += pitch
        val far = hypot(slackX, slackY)
        if (far <= SLACK) return
        val k = (far - SLACK) / far
        handYaw += slackX * k
        handPitch += slackY * k
        val now = hypot(handYaw, handPitch)
        if (now > REACH) { handYaw *= REACH / now; handPitch *= REACH / now }
        slackX -= slackX * k
        slackY -= slackY * k
    }

    /** Spostato di forza, per esempio dal bordo della vista. */
    fun shift(yaw: Float, pitch: Float) { offYaw += yaw; offPitch += pitch }

    /**
     * Il contrario di [follow]: mira la mano, la testa aiuta (chiesto dall'utente, 2026-12-29). A testa quasi ferma [out] resta dov'è nello spazio: respiro
     * e deriva non lo toccano. Quando ci si gira davvero le va dietro, e intanto si avvicina a dove si guarda: la strada lunga non tocca alla mano.
     */
    fun assist(gazeYaw: Float, gazePitch: Float, t: Long, out: FloatArray) {
        val dt = (t - at) / 1e9f
        at = t
        // nessuna testa gira così in fretta: è un ricentro
        val jumped = dt > 0f && hypot(gazeYaw - rawYaw, gazePitch - rawPitch) / dt > 500f
        rawYaw = gazeYaw
        rawPitch = gazePitch
        if (held || jumped || dt !in 0f..0.3f) {
            held = false
            smooth.reset()
            smooth.add(gazeYaw, gazePitch, 0f)
            turning = 0f
        } else {
            smooth.add(gazeYaw, gazePitch, dt)
            val part = ((smooth.speed - QUIET) / (TURNING - QUIET)).coerceIn(0f, 1f)
            turning = part
            val dx = (smooth.x - lastYaw) * part
            val dy = (smooth.y - lastPitch) * part
            val k = exp(-hypot(dx, dy) / GATHER)
            out[0] = smooth.x + (out[0] + dx - smooth.x) * k
            out[1] = smooth.y + (out[1] + dy - smooth.y) * k
        }
        lastYaw = smooth.x
        lastPitch = smooth.y
    }

    /** Quanto la testa sta girando davvero, 0..1: in [assist] il puntatore le va dietro di tanto. */
    var turning = 0f
        private set

    /** Gradi al secondo della testa. */
    val speed get() = smooth.speed

    /** Sguardo in [gazeYaw],[gazePitch]; il puntatore si trova in [out] e lì si riscrive. [home] = torna da solo dove si guarda, anche a testa ferma. */
    fun follow(gazeYaw: Float, gazePitch: Float, t: Long, out: FloatArray, home: Boolean = false) {
        val dt = (t - at) / 1e9f
        if (held && !moved) {
            held = false
            smooth.reset()
            smooth.add(gazeYaw, gazePitch, 0f)
            slackX = 0f; slackY = 0f
        } else if (held || dt !in 0f..0.3f) {
            held = false
            smooth.reset()
            smooth.add(gazeYaw, gazePitch, 0f)
            offYaw = (if (from) fromYaw else out[0]) - gazeYaw
            offPitch = (if (from) fromPitch else out[1]) - gazePitch
            slackX = 0f; slackY = 0f
            handYaw = 0f; handPitch = 0f
        } else {
            smooth.add(gazeYaw, gazePitch, dt)
            val k = exp(-hypot(gazeYaw - lastYaw, gazePitch - lastPitch) / FADE)
            offYaw *= k
            offPitch *= k
            val back = exp(-dt / BACK_S)
            if (home) { offYaw *= back; offPitch *= back }
            handYaw *= back
            handPitch *= back
        }
        from = false
        at = t
        lastYaw = gazeYaw
        lastPitch = gazePitch
        out[0] = smooth.x + offYaw + handYaw
        out[1] = smooth.y + offPitch + handPitch
    }

    private companion object {
        /** Girando la testa di tanti gradi lo scarto scende a un terzo. */
        const val FADE = 8f
        /** Lo stesso quando mira la mano: più lento, perché il puntatore l'ha messo lei. */
        const val GATHER = 12f
        /** Circa 6 mm di mano. Provato sui diari veri: a 0,4 il tremito passava ancora, oltre 0,8 il ritocco parte tardi. */
        const val SLACK = 0.6f
        /** Gradi dallo sguardo. Era 4: a testa ferma su un'icona, la mano vera teneva acceso il pulsante giusto solo nell'8% del tempo (2026-12-29); ora 84%. */
        const val REACH = 1.2f
        /** In quanto il ritocco, e il puntatore lasciato altrove, tornano verso lo sguardo. */
        const val BACK_S = 1f
        /** Gradi al secondo della mano: fino a qui è un ritocco (circa 9 cm al secondo), oltre [FAST] (20) si sta solo spostando. */
        const val CAREFUL = 20f
        const val FAST = 45f
        /** Gradi al secondo della testa: sotto è ferma sul bersaglio, sopra sta andando altrove. */
        const val QUIET = 5f
        const val TURNING = 14f
    }
}
