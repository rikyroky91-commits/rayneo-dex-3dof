package com.rayneodex.pose

import android.content.Context
import com.rayneodex.usb.GlassesImu
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Diario di una camminata, solo numeri dei sensori: dopo la prima prova vera si rifanno i conti sul PC (`WalkReplay` nei test) senza
 * doverla ripetere. Mai immagini né posti: le posizioni sono in metri da dov'era il telefono. Resta sul telefono, in
 * Android/data/com.rayneodex/files/camminata.csv; ogni partenza butta quella di due volte prima.
 *
 * Tempi in microsecondi dalla partenza, misure per 10000: `a` = occhiali (accelerazione, giri, spostamento dovuto al collo, 1 se la testa è ferma), `p` = posa di
 * ARCore (e 1 se c'erano i sensori degli occhiali), `t` = telefono in tasca, `o` = spostamento mostrato, `e` = cos'è successo.
 */
object WalkLog {
    private const val MAX = 30_000_000L
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "diario-camminata") }
    private val pending = StringBuilder()
    private var file: File? = null
    private var size = 0L
    @Volatile private var began = 0L
    @Volatile var on = false
        private set

    fun start(c: Context, how: String) {
        val dir = c.getExternalFilesDir(null) ?: return
        worker.execute {
            try {
                val f = File(dir, "camminata.csv")
                if (f.length() > 20_000) f.renameTo(File(dir, "camminata-prima.csv").also { it.delete() })
                f.writeText("")
                file = f; size = 0; pending.setLength(0)
            } catch (_: Throwable) {
                file = null
            }
        }
        began = System.nanoTime()
        area = null
        on = true
        event("parte: $how")
        val neck = FloatArray(3)
        val turn = FloatArray(1)
        val calm = FloatArray(1)
        val m = GlassesImu.pose.motion
        m.each = { t, a ->
            EyePosition.neckAt(t, neck)
            turn[0] = m.spin
            calm[0] = if (GlassesImu.pose.still) 1f else 0f
            row('a', t, a, turn, neck, calm)
        }
    }

    fun stop() {
        if (!on) return
        event("fine")
        GlassesImu.pose.motion.each = null
        on = false
        worker.execute { write(); file = null }
    }

    fun event(what: String) { if (on) add("e,${us(System.nanoTime())},${what.replace(',', ' ').replace('\n', ' ')}") }
    fun row(kind: Char, t: Long, vararg v: FloatArray) { if (on) add(line(kind, us(t), *v)) }

    private var shownAt = 0L
    @Volatile private var area: BodyWalk.Zone? = null

    /** Quanto lontano si può andare prima che gli schermi vengano dietro: cambia fra desktop, salotto e Cinema. */
    fun zone(z: BodyWalk.Zone) {
        if (!on || z == area) return
        area = z
        event("zona ${BodyWalk.ZONES.indexOf(z)}")
    }

    /** Dov'è chi guarda, secondo l'app: dieci volte al secondo bastano. */
    fun shown(t: Long, v: FloatArray) {
        if (!on || t - shownAt in 0..100_000_000L) return
        shownAt = t
        row('o', t, v)
    }

    private fun us(t: Long) = (t - began) / 1000

    fun line(kind: Char, us: Long, vararg v: FloatArray) = buildString {
        append(kind).append(',').append(us)
        for (a in v) for (x in a) append(',').append(if (x.isFinite()) (x * 10_000).roundToInt() else 0)
    }

    private fun add(line: String) = worker.execute {
        if (file == null || size > MAX) return@execute
        pending.append(line).append('\n')
        // se l'app si chiude di colpo il più utile è proprio la fine: si perde al massimo circa un secondo
        if (pending.length > 2_000) write()
    }

    private fun write() {
        val f = file ?: return
        size += pending.length
        try { f.appendText(pending.toString()) } catch (_: Throwable) {}
        pending.setLength(0)
    }
}
