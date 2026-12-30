package com.rayneodex.pose

import kotlin.math.sqrt

/**
 * L'errore del giroscopio salta di 2-3 °/s e **dopo un po' torna com'era**: il 2026-12-29 è durato una ventina di secondi, la correzione è rimasta e lo schermo
 * è scivolato di 2,4 °/s per quasi un minuto. [WornBias] non poteva accorgersene, perché vuole la testa quieta. Qui invece si conoscono già i
 * due soli valori possibili, quello di adesso e quello di prima del salto: si tengono due filtri e la gravità dice quale dei due sbaglia, anche
 * con la testa che si muove, perché scosse e movimenti pesano uguale su tutti e due. Vale nei due versi: se il salto si ripete si torna di là.
 * Un errore tutto attorno alla verticale la gravità non lo vede ([MIN_FLAT_DEG]): lì resta solo [WornBias].
 */
class BiasCheck {
    private val other = OrientationFilter()
    private var alt: FloatArray? = null
    private var score = 0f
    private var from = 0L
    /** Da quanto l'inclinazione di partenza è buona, secondi: prima il confronto premierebbe chi per caso va verso quella giusta. */
    private var ready = 0f
    private var since = 0L

    /** L'altro valore possibile meno quello in uso, rad/s; null = nessuno. */
    fun gap(bias: FloatArray): FloatArray? = alt?.let { a -> FloatArray(3) { a[it] - bias[it] } }

    fun reset() { alt = null; score = 0f }

    /** Un errore grande è stato corretto: prima il bias era [before]. */
    fun jumped(before: FloatArray, t: Long = 0L) {
        alt = before.copyOf()
        since = t
        ready = 0f
        score = 0f
    }

    /** Buco nei dati: tutti e due ripartono da capo. */
    fun settle() { ready = 0f; score = 0f }

    /**
     * Giroscopio grezzo in rad/s, dopo aver aggiornato [main] con [bias]. Ritorna da quanti secondi si usava quello sbagliato, e allora il
     * nuovo bias è già scritto in [bias]; 0 = tutto a posto.
     */
    fun add(gx: Float, gy: Float, gz: Float, ax: Float, ay: Float, az: Float, dt: Float, t: Long, main: OrientationFilter, bias: FloatArray): Float {
        val a = alt ?: return 0f
        if (since == 0L) since = t
        // il salto rientra in una ventina di secondi. Tenendo il valore vecchio per sempre, due minuti e mezzo dopo la gravità di una testa che si muoveva l'ha fatto
        // rimettere per sbaglio: 16 gradi di scatto e 11 secondi di deriva (2026-12-30)
        if (t - since > KEEP_NS) { alt = null; return 0f }
        if (ready < WARM_S) {
            ready = if (main.settling) 0f else ready + dt
            other.q.set(main.q)
            return 0f
        }
        other.kp = main.kp
        other.update(gx - a[0], gy - a[1], gz - a[2], ax, ay, az, dt)
        if (!main.tiltValid || !other.tiltValid) return 0f
        if (flat(a, bias, main) < MIN_FLAT_DEG) { score = 0f; return 0f }
        score += (square(main.tiltError) - square(other.tiltError)) * DEG2 * dt
        if (score <= 0f) { score = 0f; from = t; return 0f }
        if (score < ENOUGH) return 0f
        score = 0f
        val was = bias.copyOf()
        a.copyInto(bias)
        was.copyInto(a)
        // l'inclinazione buona è quella dell'altro
        main.q.set(leveled(main.q, other))
        ready = 0f
        since = t
        return ((t - from) / 1e9f + LATE_S).coerceAtMost(15f)
    }

    /** Imbardata di [mine], inclinazione dell'altro filtro. */
    private fun leveled(mine: com.rayneodex.math.Quat, good: OrientationFilter): com.rayneodex.math.Quat {
        val r = FloatArray(9)
        good.q.toMatrix(r)
        val up = floatArrayOf(r[6], r[7], r[8])
        mine.toMatrix(r)
        val w = FloatArray(3) { r[3 * it] * up[0] + r[3 * it + 1] * up[1] + r[3 * it + 2] * up[2] }
        return (com.rayneodex.math.Quat.fromTwoVectors(w, floatArrayOf(0f, 0f, 1f)) * mine).normalize()
    }

    /** Quanta parte della differenza sta di piatto, °/s: è l'unica che inclina. */
    private fun flat(a: FloatArray, b: FloatArray, f: OrientationFilter): Float {
        val x = a[0] - b[0]; val y = a[1] - b[1]; val z = a[2] - b[2]
        val up = f.aroundUp(x, y, z)
        return Math.toDegrees(sqrt((x * x + y * y + z * z - up * up).coerceAtLeast(0f).toDouble())).toFloat()
    }

    private fun square(v: FloatArray) = v[0] * v[0] + v[1] * v[1] + v[2] * v[2]

    private companion object {
        const val DEG2 = 3282.8f // da radianti al quadrato a gradi al quadrato
        const val MIN_FLAT_DEG = 0.4f
        const val WARM_S = 2.5f
        const val KEEP_NS = 45_000_000_000L
        /** Gradi al quadrato per secondo: circa 3 s con l'errore del 2026-12-29. */
        const val ENOUGH = 12f
        /** L'inclinazione ci mette un po' a scostarsi. */
        const val LATE_S = 2.2f
    }
}
