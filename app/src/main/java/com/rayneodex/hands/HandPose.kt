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
        /** Indice e medio aperti. Tenuta così a lungo ricentra la visuale (chiesto dall'utente, 2026-12-30: la teneva 2-4 s aspettandolo); lasciata prima è il
         * menu contestuale, vedi [tapped]. Nei 13 diari di prima nessuna V involontaria arriva a 1,2 s. */
        V(1_200_000_000L, 0.03f),
        /** Tre dita: Indietro. */
        THREE(600_000_000L, 0.03f),
        /** Pugno tenuto fermo: Holo Desk; con due mani, riallinea. Era il palmo aperto, cioè la posa di chi sta solo puntando:
         * il menu si apriva da solo e il puntatore si fermava a tratti (2026-12-22). */
        FIST(1_200_000_000L, 0.025f),
    }

    /** V breve appena lasciata: menu contestuale. */
    var tapped = false
        private set
    private var vFrom = 0L
    private var vLast = 0L
    /** V vera, non un'occhiata: finché dura, e per un attimo dopo, il pizzico è disarmato. */
    private var showing = false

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
    // pizzico in cui si raccolgono anche le altre dita: per un attimo sembra un pugno
    /** Con le dita chiuse si sta già trascinando o scorrendo: lo dice chi usa il pizzico. */
    var dragging = false
    /** Pizzico fatto raccogliendo tutta la mano. */
    var gathered = false
        private set
    private var curlFrom = 0L
    private var curlLow = 0f
    private var curlMove = 0f
    private var curlX = 0f
    private var curlY = 0f
    private var wideSince = 0L
    /** Da quando si vede, la mano è rimasta ben aperta per un po': non sta passando per caso, si può cliccare prima. */
    var calm = false
        private set
    private var since = 0L
    private var wideAt = 0L
    private var mayFist = false
    private var done = false
    private var other = 0
    private var otherAt = 0L
    private var atX = 0f
    private var atY = 0f
    /** Un gesto è cominciato proprio adesso. */
    var begun = false
        private set

    // le punte viste nell'immagine nell'ultimo secondo, a dita non chiuse: il pizzico è un crollo rispetto a queste
    private val flatT = LongArray(64)
    private val flatV = FloatArray(64)
    private var flats = 0
    private val sorted = FloatArray(64)
    private var base = -1f
    private var baseAt = 0L
    private var rawFlat = -1f
    private var rawBefore = -1f
    private var pinchBase = -1f
    private var tightFlat = 0f
    private var dipBase = -1f
    private var dipFlat = 0f
    /** Il medio, in lunghezze della mano: per il diario. */
    var middle = 0f
        private set
    private val lastFlat = FloatArray(3)
    /** Distanza fra le punte com'è nell'immagine, in lunghezze della mano: quella vera non può essere più piccola. Negativa = non si sa. */
    var flat = -1f
        private set

    /** Quanto sono chiuse le dita, 0..1: il puntatore si stringe con loro, così si vede il pizzico prima che valga. */
    val strength get() = if (pinched) 1f else ((0.5f - gap) / 0.2f).coerceIn(0f, 0.9f)

    /** [steady] falso = mano in volo o appena alzata: non comincia nessun pizzico. [tips] = distanza fra le punte nell'immagine, in metri.
     * [settled] = in vista da un po', anche se si sta spostando: le punte che si toccano senza dubbi valgono lo stesso.
     * [x],[y] = dove sta la mano, in metri: un gesto vale solo tenendola ferma, così spostando il puntatore non ne partono. */
    fun update(w: FloatArray, t: Long, x: Float = 0f, y: Float = 0f, steady: Boolean = true, tips: Float = -1f, settled: Boolean = steady) {
        begun = false
        tapped = false
        val hand = dist(w, 0, 9).coerceAtLeast(0.03f)
        flick = false
        lastFlat[seen % 3] = tips / hand
        flat = if (seen < 2) tips / hand else middle(lastFlat)
        rawBefore = rawFlat
        rawFlat = if (tips < 0f) -1f else tips / hand
        middle = dist(w, 0, 12) / hand
        vSign(w, t)
        usual(t)
        pinch(dist(w, 4, 8) / hand, t, steady, settled)
        // chiudendo il pugno pollice e indice si toccano: non è un clic. Chi trascina può invece stringere le altre dita
        val closed = fist(w, if (pinched) 1.2f else 1.1f)
        // e se nell'immagine le punte si erano toccate resta un pizzico: nella prova del 2026-12-29 chi scorreva raccogliendo la mano perdeva la presa
        val sure = pinched && pinchBase > 0f
        if (sure && closed) gathered = true
        val fist = closed && !sure && !(pinched && t - pinchedAt > 300_000_000L)
        if (fist) {
            if (curlFrom == 0L && steady && sign != Sign.FIST && (pinched || closing || dipAt != 0L)) {
                curlFrom = if (pinched) pinchedAt else if (dipAt != 0L) dipAt else closingAt
                curlLow = gap; curlMove = 0f
                curlX = x; curlY = y
            }
            if (pinched) cancel()
            closing = false
            armed = false
            openSince = 0L
            shut = 0
            dipAt = 0L
        } else dip(t, x, y, middle, steady)
        val index = extended(w, 6, 8)
        // per puntare basta che non sia chiuso nel pugno: verso la camera, o mentre va al pollice, sembra più corto
        pointing = pinched || index || dist(w, 0, 8) > dist(w, 0, 6)
        curled(t, x, y, fist)
        if (gap < 0.6f) wideSince = 0L else if (wideSince == 0L) wideSince = t else if (t - wideSince >= 300_000_000L) calm = true
        fired = Sign.NONE
        // il pugno vale solo se prima la mano era aperta, e una volta sola per apertura: a dita piegate il menu si apriva e chiudeva da solo
        if (!index || fist) wideAt = 0L else if (wideAt == 0L) wideAt = t else if (t - wideAt >= 400_000_000L) mayFist = true
        // il pugno del menu comincia quasi sempre con un pizzico: vale se resta chiuso e fermo
        val now = if ((fist || (sure && closed && !dragging)) && (mayFist || sign == Sign.FIST)) Sign.FIST else if (fist || pinched || !index) Sign.NONE else read(w)
        if (now != sign) {
            // qualche fotogramma letto male non azzera un gesto già tenuto
            if (sign != Sign.NONE && !pinched) {
                if (other++ == 0) otherAt = t
                if (other < 3 || t - otherAt < 120_000_000L) return
            }
            if (sign == Sign.V && now != Sign.THREE && !done && vLast - since >= SHORT_V) tapped = true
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
        // a mano rilassata le punte sono più vicine: la V vera ha il pollice ben lontano (0,77-1,12)
        if (hold >= 1f && (sign != Sign.V || gap > 0.6f)) {
            done = true
            fired = sign
            if (sign == Sign.FIST) {
                mayFist = false
                if (pinched) cancel()
            }
        }
    }

    /**
     * Lasciando la V il pollice, che era lontanissimo, torna di colpo verso l'indice: per l'immagine è un pizzico. Il 2026-12-30 tutti i clic e i trascinamenti
     * partiti da soli (7 su 7) venivano dopo una V. Le sue misure non contano nemmeno come apertura solita.
     */
    private fun vSign(w: FloatArray, t: Long) {
        if (!pinched && extended(w, 6, 8) && read(w) == Sign.V) {
            if (t - vLast > 120_000_000L) vFrom = t
            vLast = t
        }
        val was = showing
        showing = vLast != 0L && t - vLast < 150_000_000L && vLast - vFrom >= 250_000_000L
        if (!showing) return
        if (!was) for (i in flatT.indices) if (flatT[i] >= vFrom) flatT[i] = 0L
        armed = false
        openSince = 0L
        dipAt = 0L
        curlFrom = 0L
    }

    /** Quanto sono lontane di solito le punte nell'immagine: ultimi 0,9 s, senza l'attimo appena passato. */
    private fun usual(t: Long) {
        if (rawFlat < 0f) { base = -1f; return }
        var n = 0
        for (i in 0 until minOf(flats, 64)) if (t - flatT[i] in 60_000_000L..900_000_000L) sorted[n++] = flatV[i]
        if (n >= 4) {
            sorted.sort(0, n)
            base = sorted[(n * 7 / 10).coerceAtMost(n - 1)]
            baseAt = t
        } else if (t - baseAt > 3_000_000_000L) base = -1f
        if (!pinched && !showing) { flatT[flats % 64] = t; flatV[flats % 64] = flat; flats++ }
    }

    /** L'immagine basta a decidere: si sa com'erano le dita, e non erano già una davanti all'altra. */
    private val seesTips get() = base > 0.16f

    /**
     * Tarato su una prova vera (2026-12-22): con la mano rilassata l'apertura sta a 0,45-0,55 e un pizzico scende a 0,15-0,38,
     * con letture sbagliate in mezzo. Quindi: valore di mezzo fra tre, due letture di fila, partenza da dita aperte.
     *
     * Dal 2026-12-29 decide soprattutto l'immagine ([contact]): nella prova di quel giorno i pizzichi veri la facevano crollare (0,43 → 0,07), quelli
     * partiti da soli no (0,29 → 0,25), mentre la distanza nello spazio scendeva in tutti e due i casi.
     */
    private fun pinch(raw: Float, t: Long, steady: Boolean, settled: Boolean) {
        last[seen++ % 3] = raw
        gap = if (seen < 3) raw else middle(last)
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
            if (flat >= 0f) tightFlat = minOf(tightFlat, flat)
            // il clic parte riaprendo: vedendolo nell'immagine parte 0,2 s prima. Tenendo chiuso a lungo si trascina, e lì si molla meno volentieri
            val long = t - pinchedAt > 600_000_000L
            val apart = pinchBase > 0f && flat > tightFlat + (if (long) 0.6f else 0.4f) * (pinchBase - tightFlat) && gap > tight + (if (long) 0.12f else 0.06f)
            opened = if (apart || gap > (tight + 0.16f).coerceIn(0.44f, 0.55f)) opened + 1 else 0
            if (opened >= 2) {
                pinched = false
                openSince = 0L
                // mano chiusa e tenuta: era un pugno, non un clic
                if (gathered && !dragging && t - pinchedAt > 600_000_000L) cancelled = true
            }
            // mai chiuse davvero e non si riaprono: la mano si è solo rilassata
            else if (tight >= (if (pinchBase < 0f) DIP else LIMP) && t - pinchedAt > 400_000_000L) cancel()
            closing = false
            return
        }
        // chi tiene le dita rilassate non torna mai a 0,46: dopo il primo clic gli altri si perdevano
        if (gap > (tight + 0.2f).coerceIn(0.46f, 0.6f) || (flat > tightFlat + 0.12f && gap > tight + 0.1f)) {
            if (openSince == 0L) openSince = t
            if (!showing && t - openSince >= 100_000_000L) armed = true
        } else openSince = 0L
        // da dita spalancate basta che crollino: un pizzico vero da 1,39 a 0,48 non veniva preso
        // i punti nello spazio sbagliano in profondità: se nell'immagine le punte sono lontane, non si toccano di sicuro
        val low = flat < APART && (gap < CLOSE || (peak > 0.62f && gap < (peak * 0.42f).coerceIn(DIP, 0.52f)))
        // chiuse nettamente per tutte e due le misure: non serve aspettare un'altra immagine
        val sure = gap < TOUCH && flat in 0f..TOUCH
        val go = if (seesTips) contact(raw, steady, settled) else {
            if (!low) shut = 0
            low && armed && steady && (++shut >= 2 || sure)
        }
        if (go) {
            pinchBase = if (seesTips) base else -1f
            tightFlat = flat
            pinched = true
            pinchedAt = t
            cancelled = false
            gathered = false
            armed = false
            tight = gap
            shut = 0
            opened = 0
        }
        val near = !pinched && armed && if (seesTips) gap < 0.7f && flat < base * 0.72f
            else low || (gap < 0.7f && before - gap > 0.12f) || (gap < 0.5f && peak > 0.62f)
        if (!near) closingAt = 0L else if (closingAt == 0L) closingAt = t
        closing = near && t - closingAt < if (seesTips) 250_000_000L else 400_000_000L
    }

    /** Le punte si toccano: nell'immagine sono crollate rispetto a com'erano, e la distanza nello spazio non dice il contrario. */
    private fun contact(raw: Float, steady: Boolean, settled: Boolean): Boolean {
        if (!armed) { shut = 0; return false }
        // da dita ben aperte l'immagine crolla da sola: vicino alla camera la distanza nello spazio si fermava a 0,48 e il pizzico si perdeva (1,23 → 0,21, 2026-12-29)
        val crash = base > 0.8f && flat < base * 0.4f
        if ((gap < 0.45f || (crash && gap < 0.56f)) && flat < base * 0.55f && (flat < 0.36f || crash)) {
            shut++
            // nettissime: valgono subito, e anche con la mano in movimento (se ne perdevano due su tre)
            if (flat < 0.16f || flat < base * 0.4f) return settled
            return steady && shut >= 2
        }
        shut = 0
        // colpetto visto toccarsi in una sola immagine, con quella prima già in discesa
        return steady && raw < CLOSE && rawFlat < base * 0.35f && rawBefore < base * 0.75f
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
            dipBase = if (seesTips) base else -1f
            dipFlat = rawFlat
            return
        }
        dipLow = minOf(dipLow, gap)
        dipFlat = minOf(dipFlat, rawFlat)
        dipBend = maxOf(dipBend, kotlin.math.abs(mid - dipMid))
        dipMove = maxOf(dipMove, kotlin.math.hypot(x - dipX, y - dipY))
        val moved = dipMove > 0.035f
        if (moved || t - dipAt > 550_000_000L || dipBend > 0.45f) {
            if (dipLow < dipFrom * LOOSE) missed = "%s %.2f>%.2f medio %.2f mano %.1f cm, immagine %.2f>%.2f".format(java.util.Locale.US,
                if (moved) "spostata" else if (dipBend > 0.45f) "medio piegato" else "lento", dipFrom, dipLow, dipBend, dipMove * 100, dipBase, dipFlat)
            dipAt = 0L
            restUntil = t + 300_000_000L
        } else if (gap > dipLow + 0.6f * (dipFrom - dipLow)) {
            // più un indizio è debole, più gli altri devono essere netti. Con limiti uguali per tutti (2 cm, medio 0,3) se ne perdevano
            // 26 in 8 minuti, molti con le dita chiuse a metà e la mano spostata di 2,0-2,4 cm (2026-12-22)
            val sure = when {
                // l'immagine dice che non si sono mai avvicinate davvero
                dipBase > 0f && (dipFlat > dipBase * 0.5f || dipFlat > 0.36f) -> false
                dipBend > 0.3f -> dipLow < dipFrom * 0.5f && dipMove < 0.01f
                dipMove > 0.02f -> dipLow < dipFrom * 0.6f && dipBend < 0.2f
                else -> dipLow < dipFrom * 0.6f || (dipLow < dipFrom * LOOSE && dipMove < 0.01f && dipBend < 0.2f)
            }
            if (dipLow < 0.6f && !sure && dipLow < dipFrom * LOOSE) missed = "incerto %.2f>%.2f medio %.2f mano %.1f cm, immagine %.2f>%.2f".format(java.util.Locale.US, dipFrom, dipLow, dipBend, dipMove * 100, dipBase, dipFlat)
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

    /**
     * Pizzicando in fretta molti raccolgono tutta la mano: le dita si toccavano (0,07) ma il clic si annullava come un pugno
     * (letto il 2026-12-22). Se la mano si riapre subito e non si è spostata era un pizzico; chi chiude il pugno per spostare la
     * mano lo tiene di più, o la muove.
     */
    private fun curled(t: Long, x: Float, y: Float, fist: Boolean) {
        if (curlFrom == 0L) return
        curlLow = minOf(curlLow, gap)
        curlMove = maxOf(curlMove, kotlin.math.hypot(x - curlX, y - curlY))
        val late = t - curlFrom > 450_000_000L
        if (late || curlMove > 0.03f) {
            if (curlLow < CLOSE) missed = "come un pugno %.2f mano %.1f cm".format(java.util.Locale.US, curlLow, curlMove * 100)
            curlFrom = 0L
        } else if (!fist && pointing && gap > curlLow + 0.15f) {
            if (curlLow < CLOSE) {
                flick = true
                flickFrom = curlFrom
                cancelled = false
                armed = false
                openSince = 0L
                restUntil = t + 300_000_000L
            }
            curlFrom = 0L
        }
    }

    private fun cancel() {
        pinched = false
        cancelled = true
        openSince = 0L
    }

    /**
     * Pugno vero: i polpastrelli tornano verso il polso, vicini quanto le nocche ([k]). Prima bastavano dita un po' piegate: nella prova del
     * 2026-12-22, con la mano vicina al telefono, il puntatore si fermava e il menu è partito 11 volte.
     */
    private fun fist(w: FloatArray, k: Float) = curl(w) < k

    /** Il dito meno chiuso: distanza dal polso del polpastrello rispetto alla nocca. Pugno sotto 1, dita distese quasi 2. */
    fun curl(w: FloatArray): Float {
        var most = 0f
        for (base in intArrayOf(5, 9, 13, 17)) most = maxOf(most, dist(w, 0, base + 3) / dist(w, 0, base).coerceAtLeast(0.01f))
        return most
    }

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
    val waving get() = sign != Sign.NONE && hold > (if (sign == Sign.V) 0.19f else 0.5f)

    private fun middle(v: FloatArray) = maxOf(minOf(v[0], v[1]), minOf(maxOf(v[0], v[1]), v[2]))

    private fun folded(w: FloatArray, joint: Int, tip: Int) = dist(w, 0, tip) < dist(w, 0, joint) * 1.04f

    private fun extended(w: FloatArray, joint: Int, tip: Int) = dist(w, 0, tip) > dist(w, 0, joint) * 1.12f

    private fun dist(w: FloatArray, a: Int, b: Int): Float {
        val x = w[a * 3] - w[b * 3]
        val y = w[a * 3 + 1] - w[b * 3 + 1]
        val z = w[a * 3 + 2] - w[b * 3 + 2]
        return sqrt(x * x + y * y + z * z)
    }

    companion object {
        /** Una V più breve di così è solo un'occhiata. */
        const val SHORT_V = 450_000_000L
        /** Dita chiuse, comunque ci siano arrivate. */
        const val CLOSE = 0.33f
        /** Pizzico veloce visto solo in parte, rispetto a quanto erano aperte. */
        const val LOOSE = 0.68f
        /** Basta questo se un attimo prima erano ben aperte: la camera spesso non le vede toccarsi. */
        const val DIP = 0.42f
        /** Tenute chiuse davvero le dita arrivano a 0,07-0,23; nelle due prese false delle prove del 2026-12-29 (mano rilassata) si fermavano a 0,32 e 0,36, e una è durata 5,7 s. */
        const val LIMP = 0.30f
        /** Punte lontane già nell'immagine. */
        const val APART = 0.45f
        /** Punte che si toccano senza dubbi. */
        const val TOUCH = 0.24f
    }
}
