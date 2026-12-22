package com.rayneodex.hands

import kotlin.math.sqrt

/**
 * Cosa sta facendo una mano, dai suoi 21 punti in metri (MediaPipe): pizzico, dito che punta, V, tre dita, pugno.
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
        /** Pugno tenuto fermo: Holo Desk; con due mani, riallinea. Era il palmo aperto, cioè la posa di chi sta solo puntando:
         * il menu si apriva da solo e il puntatore si fermava a tratti (2026-12-22). */
        FIST(1_200_000_000L, 0.025f),
    }

    private val last = FloatArray(3)
    private var seen = 0
    private val pastT = LongArray(32)
    private val pastGap = FloatArray(32)
    private val pastMid = FloatArray(32)
    private var past = 0
    private var openSince = 0L
    /** La mano si è riaperta davvero dopo l'ultimo pizzico: solo allora può farne un altro. */
    private var armed = false
    private var shut = 0
    private var opened = 0
    private var tight = 0f
    private var pinchedAt = 0L
    /** L'ultimo pizzico è finito senza valere: mano chiusa a pugno, o dita solo socchiuse. */
    var cancelled = false
        private set
    private var closingAt = 0L
    /** Pollice e indice si stanno avvicinando: il bersaglio si blocca adesso, prima del pizzico. */
    var closing = false
        private set
    /** Pizzico veloce appena finito: le dita si sono avvicinate di colpo e riaperte, senza che la camera le vedesse toccarsi. */
    var flick = false
        private set
    /** Quando era cominciato. */
    var flickFrom = 0L
        private set
    private var dipAt = 0L
    private var dipFrom = 0f
    private var dipLow = 0f
    private var dipMid = 0f
    private var dipBend = 0f
    private var dipMove = 0f
    /** Perché l'ultimo pizzico veloce non è stato preso: per il registro. Chi lo legge lo azzera. */
    var missed: String? = null
    private var dipX = 0f
    private var dipY = 0f
    private var restUntil = 0L
    private var since = 0L
    private var done = false
    private var other = 0
    private var otherAt = 0L
    private var atX = 0f
    private var atY = 0f
    /** Un gesto è cominciato proprio adesso. */
    var begun = false
        private set

    /** [steady] falso = mano in volo o appena alzata: non comincia nessun pizzico.
     * [x],[y] = dove sta la mano, in metri: un gesto vale solo tenendola ferma, così spostando il puntatore non ne partono. */
    fun update(w: FloatArray, t: Long, x: Float = 0f, y: Float = 0f, steady: Boolean = true) {
        begun = false
        val hand = dist(w, 0, 9).coerceAtLeast(0.03f)
        flick = false
        pinch(dist(w, 4, 8) / hand, t, steady)
        // chiudendo il pugno pollice e indice si toccano: non è un clic. Chi trascina può invece stringere le altre dita
        val fist = fist(w) && !(pinched && t - pinchedAt > 300_000_000L)
        if (fist) {
            if (pinched) cancel()
            closing = false
            armed = false
            openSince = 0L
            shut = 0
            dipAt = 0L
        } else dip(t, x, y, dist(w, 0, 12) / hand, steady)
        val index = extended(w, 6, 8)
        // per puntare basta che non sia chiuso nel pugno: verso la camera, o mentre va al pollice, sembra più corto
        pointing = pinched || index || dist(w, 0, 8) > dist(w, 0, 6)
        fired = Sign.NONE
        val now = if (fist) Sign.FIST else if (pinched || !index) Sign.NONE else read(w)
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

    /**
     * Tarato su una prova vera (2026-12-22): con la mano rilassata l'apertura sta a 0,45-0,55 e un pizzico scende a 0,15-0,38,
     * con letture sbagliate in mezzo. Quindi: valore di mezzo fra tre, due letture di fila, partenza da dita aperte.
     */
    private fun pinch(raw: Float, t: Long, steady: Boolean) {
        last[seen++ % 3] = raw
        gap = if (seen < 3) raw else maxOf(minOf(last[0], last[1]), minOf(maxOf(last[0], last[1]), last[2]))
        pastT[past % 32] = t; pastGap[past % 32] = gap; past++
        var peak = 0f
        var before = gap
        for (i in 0 until minOf(past, 32)) {
            val age = t - pastT[i]
            if (age < 400_000_000L) peak = maxOf(peak, pastGap[i])
            if (age in 60_000_000L..140_000_000L) before = maxOf(before, pastGap[i])
        }
        if (pinched) {
            tight = minOf(tight, gap)
            opened = if (gap > (tight + 0.16f).coerceIn(0.44f, 0.55f)) opened + 1 else 0
            if (opened >= 2) { pinched = false; openSince = 0L }
            // mai chiuse davvero e non si riaprono: la mano si è solo rilassata
            else if (tight >= DIP && t - pinchedAt > 400_000_000L) cancel()
            closing = false
            return
        }
        if (gap > (tight + 0.2f).coerceIn(0.46f, 0.6f)) {
            if (openSince == 0L) openSince = t
            if (t - openSince >= 100_000_000L) armed = true
        } else openSince = 0L
        // da dita spalancate basta che crollino: un pizzico vero da 1,39 a 0,48 non veniva preso
        val low = gap < CLOSE || (peak > 0.62f && gap < (peak * 0.42f).coerceIn(DIP, 0.52f))
        if (!low) shut = 0 else if (armed && steady && ++shut >= 2) {
            pinched = true
            pinchedAt = t
            cancelled = false
            armed = false
            tight = gap
            shut = 0
            opened = 0
        }
        val near = !pinched && armed && (low || (gap < 0.7f && before - gap > 0.12f) || (gap < 0.5f && peak > 0.62f))
        if (!near) closingAt = 0L else if (closingAt == 0L) closingAt = t
        closing = near && t - closingAt < 400_000_000L
    }

    /**
     * Un colpetto di dita dura un decimo di secondo e la camera ne vede solo l'avvicinarsi: nelle prove del 2026-12-22 se ne
     * perdevano 21 su 31. Vale se la distanza crolla e torna su in fretta, a mano ferma e senza che il medio si pieghi con l'indice
     * (altrimenti è la mano che si chiude o si gira).
     */
    private fun dip(t: Long, x: Float, y: Float, mid: Float, steady: Boolean) {
        pastMid[(past - 1) % 32] = mid
        if (pinched) {
            dipAt = 0L
            restUntil = t + 300_000_000L
            return
        }
        if (dipAt == 0L) {
            var peak = 0f
            var open = mid // il medio com'era a dita aperte
            for (i in 0 until minOf(past, 32)) if (t - pastT[i] < 300_000_000L && pastGap[i] > peak) { peak = pastGap[i]; open = pastMid[i] }
            if (!armed || !steady || t < restUntil || peak < 0.7f || gap > peak * 0.8f) return
            dipAt = t
            dipFrom = peak
            dipLow = gap
            dipMid = open
            dipBend = 0f; dipMove = 0f
            dipX = x; dipY = y
            return
        }
        dipLow = minOf(dipLow, gap)
        val moved = (x - dipX) * (x - dipX) + (y - dipY) * (y - dipY) > 0.02f * 0.02f
        dipBend = maxOf(dipBend, kotlin.math.abs(mid - dipMid))
        dipMove = maxOf(dipMove, kotlin.math.hypot(x - dipX, y - dipY))
        if (!steady || moved || t - dipAt > 550_000_000L || dipBend > 0.3f) {
            if (dipLow < dipFrom * LOOSE) missed = "%s %.2f>%.2f medio %.2f mano %.1f cm".format(java.util.Locale.US,
                if (!steady) "in volo" else if (moved) "spostata" else if (dipBend > 0.3f) "medio piegato" else "lento", dipFrom, dipLow, dipBend, dipMove * 100)
            dipAt = 0L
            restUntil = t + 300_000_000L
        } else if (gap > dipLow + 0.6f * (dipFrom - dipLow)) {
            // viste chiudersi poco: vale solo a mano immobile e medio fermo (4 persi su 12, tutti così, 2026-12-22)
            val sure = dipLow < dipFrom * 0.6f || (dipLow < dipFrom * LOOSE && dipMove < 0.01f && dipBend < 0.2f)
            if (dipLow < 0.6f && !sure && dipLow < dipFrom * LOOSE) missed = "incerto %.2f>%.2f medio %.2f mano %.1f cm".format(java.util.Locale.US, dipFrom, dipLow, dipBend, dipMove * 100)
            if (dipLow < 0.65f && sure && t - dipAt >= 40_000_000L) {
                flick = true
                flickFrom = dipAt
                cancelled = false
                armed = false
                openSince = 0L
                restUntil = t + 300_000_000L
            }
            dipAt = 0L
        }
    }

    private fun cancel() {
        pinched = false
        cancelled = true
        openSince = 0L
    }

    private fun fist(w: FloatArray) = dist(w, 0, 8) < dist(w, 0, 6) * 0.95f && dist(w, 0, 12) < dist(w, 0, 10) &&
        dist(w, 0, 16) < dist(w, 0, 14) && dist(w, 0, 20) < dist(w, 0, 18)

    private fun read(w: FloatArray): Sign {
        if (!extended(w, 10, 12)) return Sign.NONE
        val ring = extended(w, 14, 16)
        val little = extended(w, 18, 20)
        // l'immagine è raddrizzata con la gravità: Y cresce verso il basso
        val raised = w[12 * 3 + 1] < w[1] - 0.05f
        return when {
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
        /** Dita chiuse, comunque ci siano arrivate. */
        const val CLOSE = 0.33f
        /** Pizzico veloce visto solo in parte, rispetto a quanto erano aperte. */
        const val LOOSE = 0.68f
        /** Basta questo se un attimo prima erano ben aperte: la camera spesso non le vede toccarsi. */
        const val DIP = 0.42f
    }
}
