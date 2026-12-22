package com.rayneodex.hands

import kotlin.math.sqrt

/**
 * Cosa sta facendo una mano, dai suoi 21 punti in metri (MediaPipe): pizzico, dito che punta, V, tre dita, palmo aperto.
 * Soglie diverse per iniziare e finire il pizzico, così al limite non tremola. Solo conti, niente Android.
 */
class HandPose {
    var pinched = false
        private set
    /** Indice disteso, o pizzico in corso: la mano sta comandando il puntatore. */
    var pointing = false
        private set
    /** Gesto tenuto abbastanza a lungo: vale una sola volta, finché la mano non cambia. */
    var fired = Sign.NONE
        private set
    /** Gesto in corso, e quanto manca (0..1). */
    var sign = Sign.NONE
        private set
    var hold = 0f
        private set
    /** Distanza fra pollice e indice, in lunghezze della mano. */
    var gap = 1f
        private set

    /** [still] = quanti metri si può spostare la mano senza ricominciare. */
    enum class Sign(val ns: Long, val still: Float) {
        NONE(0, 0f),
        /** Indice e medio aperti: menu contestuale. */
        V(450_000_000L, 0.03f),
        /** Tre dita: Indietro. */
        THREE(600_000_000L, 0.03f),
        /** Mano aperta: Holo Desk; con due mani, riallinea. */
        PALM(1_100_000_000L, 0.02f), // lungo e fermo: a mano rilassata il menu si apriva da solo e fermava tutto
    }

    private var openFrames = 0
    private var level = 0f
    private var tight = 0f
    private var lastT = 0L
    private var closingAt = 0L
    /** Pollice e indice si stanno avvicinando: il bersaglio si blocca adesso, prima del pizzico. */
    var closing = false
        private set
    private var since = 0L
    private var done = false
    private var other = 0
    private var otherAt = 0L
    private var atX = 0f
    private var atY = 0f
    /** Un gesto è cominciato proprio adesso. */
    var begun = false
        private set

    /** [x],[y] = dove sta la mano, in metri: un gesto vale solo tenendola ferma, così spostando il puntatore non ne partono. */
    fun update(w: FloatArray, t: Long, x: Float = 0f, y: Float = 0f) {
        begun = false
        val hand = dist(w, 0, 9).coerceAtLeast(0.03f)
        gap = dist(w, 4, 8) / hand
        // quanto sono aperte di solito le dita di questa mano: un pizzico è una chiusura netta rispetto a lì, anche se la camera
        // non le vede mai toccarsi (dal vivo si fermavano a 0,26-0,36)
        val dt = if (lastT == 0L) 0f else ((t - lastT) / 1e9f).coerceIn(0f, 0.2f)
        lastT = t
        if (gap > level) level = gap else if (!pinched) level += (gap - level) * (dt / 1.5f)
        if (!pinched && (gap < CLOSE || (gap < 0.5f && gap < level * 0.5f))) {
            pinched = true
            tight = gap
            openFrames = 0
        } else if (pinched) {
            tight = minOf(tight, gap)
            // un fotogramma sbagliato non deve lasciare la presa a metà trascinamento
            openFrames = if (gap > (tight + 0.12f).coerceIn(0.4f, OPEN)) openFrames + 1 else 0
            if (openFrames >= 2) pinched = false
        }
        val near = !pinched && gap < level * 0.72f && gap < 0.8f
        if (!near) closingAt = 0L else if (closingAt == 0L) closingAt = t
        closing = near && t - closingAt < 700_000_000L
        val index = extended(w, 6, 8)
        // per puntare basta che non sia chiuso nel pugno: verso la camera, o mentre va al pollice, sembra più corto
        pointing = pinched || index || dist(w, 0, 8) > dist(w, 0, 6)
        fired = Sign.NONE
        val now = if (pinched || !index) Sign.NONE else read(w, gap)
        if (now != sign) {
            // qualche fotogramma letto male non azzera un gesto già tenuto
            if (sign != Sign.NONE && !pinched) {
                if (other++ == 0) otherAt = t
                if (other < 3 || t - otherAt < 120_000_000L) return
            }
            sign = now
            since = t
            done = false
            hold = 0f
            begun = sign != Sign.NONE
            atX = x; atY = y
        }
        other = 0
        if (sign == Sign.NONE) return
        val moved = (x - atX) * (x - atX) + (y - atY) * (y - atY) > sign.still * sign.still
        if (done) {
            // gesto già partito: se la mano riparte, il puntatore la segue di nuovo
            if (moved) hold = 0f
            return
        }
        if (moved) {
            since = t
            hold = 0f
            begun = true
            atX = x; atY = y
        }
        hold = ((t - since).toFloat() / sign.ns).coerceAtMost(1f)
        if (hold >= 1f) {
            done = true
            fired = sign
        }
    }

    private fun read(w: FloatArray, gap: Float): Sign {
        if (!extended(w, 10, 12)) return Sign.NONE
        val ring = extended(w, 14, 16)
        val little = extended(w, 18, 20)
        // l'immagine è raddrizzata con la gravità: Y cresce verso il basso
        val raised = w[12 * 3 + 1] < w[1] - 0.05f
        return when {
            // dita dritte verso l'alto: una mano rilassata che fa da mouse sta inclinata verso il telefono
            ring && little && gap > 0.75f && w[1] - w[12 * 3 + 1] > dist(w, 0, 12) * 0.85f -> Sign.PALM
            ring && folded(w, 18, 20) && raised -> Sign.THREE
            // puntando verso la camera le dita si vedono di scorcio: soglie larghe, basta che le altre due siano meno distese
            !ring && !little && dist(w, 8, 12) > dist(w, 5, 9) * 1.1f -> Sign.V
            else -> Sign.NONE
        }
    }

    /** Gesto ormai voluto: il puntatore sta fermo. Prima no: con le dita rilassate sembrava che la mano si perdesse. */
    val waving get() = sign != Sign.NONE && hold > 0.5f

    private fun folded(w: FloatArray, joint: Int, tip: Int) = dist(w, 0, tip) < dist(w, 0, joint) * 1.04f

    private fun extended(w: FloatArray, joint: Int, tip: Int) = dist(w, 0, tip) > dist(w, 0, joint) * 1.12f

    private fun dist(w: FloatArray, a: Int, b: Int): Float {
        val x = w[a * 3] - w[b * 3]
        val y = w[a * 3 + 1] - w[b * 3 + 1]
        val z = w[a * 3 + 2] - w[b * 3 + 2]
        return sqrt(x * x + y * y + z * z)
    }

    companion object {
        const val CLOSE = 0.36f
        const val OPEN = 0.55f
    }
}
