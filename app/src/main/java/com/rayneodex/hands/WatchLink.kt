package com.rayneodex.hands

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import com.rayneodex.Prefs
import com.rayneodex.tr
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

/**
 * Movimenti del polso da un Apple Watch (chiesto dall'utente, 2026-12-30). Li manda un'app già pronta, TDInput, dall'iPhone sulla rete di casa.
 * Per ora si ricevono e basta, in Android/data/com.rayneodex/files/orologio.csv accanto a mani-diario.csv, con lo stesso orologio: prima di farci muovere il puntatore vanno
 * misurati ritardo, buchi e quanto si vede un pizzico. L'unica cosa che comanda è la grandezza degli schermi con la corona ([CrownZoom]): chi è sulla stessa rete non può cliccare al posto di chi usa l'app. Il battito cardiaco non si legge.
 */
object WatchLink {
    const val PORT = 9000
    private const val MAX_ROWS = 50 * 3600
    @Volatile private var thread: Thread? = null
    @Volatile private var socket: DatagramSocket? = null
    /** Letture al secondo; 0 = non arriva niente. */
    @Volatile var rate = 0
        private set
    @Volatile private var failed = false
    /**
     * Il desktop è acceso: si registra e la corona comanda. Spento, la porta resta aperta lo stesso: se il telefono risponde che lì non ascolta nessuno, l'iPhone può
     * considerare caduto il collegamento, e chi usa l'app deve ricollegarlo a mano ogni volta (segnalato dall'utente, 2026-12-30). TDInput non riceve comandi: da qui non lo si può far ripartire.
     */
    @Volatile var active = false

    /** Accende o spegne secondo [Prefs.watchMotion]. */
    @Synchronized fun sync(c: Context) {
        if (!Prefs.watchMotion) return stop()
        if (thread?.isAlive == true) return
        val app = c.applicationContext
        failed = false
        thread = Thread({ run(app) }, "orologio").apply { isDaemon = true; start() }
    }

    @Synchronized fun stop() {
        thread = null
        try { socket?.close() } catch (_: Throwable) {}
        socket = null
        rate = 0
    }

    private fun run(c: Context) {
        val me = Thread.currentThread()
        val rows = WatchRows()
        val text = StringBuilder()
        var file: File? = null
        var written = 0
        var got = 0
        var worst = 0L
        var last = 0L
        var tick = System.nanoTime()
        var told = 0L
        val crown = CrownZoom()
        val names = HashSet<String>()
        var turned = 0L
        var on = false
        var lock: WifiManager.WifiLock? = null
        fun save() { try { file?.appendText(text.toString()) } catch (_: Throwable) {}; text.setLength(0) }
        fun switch() {
            on = active
            if (!on) {
                save()
                file = null
                try { lock?.release() } catch (_: Throwable) {}
                lock = null
                return
            }
            // senza, per risparmiare il Wi-Fi consegna i pacchetti a gruppi
            lock = try {
                c.getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "RayNeoDesk:orologio").apply { setReferenceCounted(false); acquire() }
            } catch (_: Throwable) { null }
            written = 0
            c.getExternalFilesDir(null)?.let { dir ->
                val f = File(dir, "orologio.csv")
                if (f.length() > 2000) f.renameTo(File(dir, "orologio-prima.csv").also { it.delete() })
                f.writeText(WatchRows.HEADER + "\n")
                file = f
            }
        }
        while (thread === me) try {
            val s = DatagramSocket(null).apply { reuseAddress = true; soTimeout = 500; bind(InetSocketAddress(PORT)) }
            synchronized(this) { if (thread !== me) { s.close(); return }; socket = s }
            failed = false
            val b = ByteArray(4096)
            val p = DatagramPacket(b, b.size)
            Log.i("RayNeoDesk", "orologio: in ascolto sulla porta $PORT")
            while (thread === me) {
                if (on != active) switch()
                p.setData(b, 0, b.size)
                val some = try { s.receive(p); true } catch (_: SocketTimeoutException) { false }
                val now = System.nanoTime()
                if (some) Osc.read(b, p.length) { name, v ->
                    if (name.startsWith("/watch/crown") && v.isNotEmpty()) {
                        // di ogni nome si annota un valore: serve a sapere quanto vale uno scatto
                        if (names.size < 8 && names.add(name)) Log.i("RayNeoDesk", "orologio: corona $name ${v.joinToString(" ")}")
                        val k = crown.turn(name, v[0], now / 1_000_000)
                        if (Prefs.crownZoom != 0 && on) {
                            if (k != 1f) { Prefs.zoomAll(if (Prefs.crownZoom == 1) k else 1 / k); turned = now }
                        }
                    }
                    rows.add(name, v, now / 1_000_000)?.let { (ms, r) ->
                        got++
                        if (last != 0L) worst = maxOf(worst, ms - last)
                        last = ms
                        if (file != null && written++ < MAX_ROWS) {
                            text.append(ms)
                            for (x in r) if (x.isNaN()) text.append(',') else text.append(',').append("%.4f".format(java.util.Locale.ROOT, x))
                            text.append('\n')
                        }
                    }
                }
                if (now - tick >= 1_000_000_000L) {
                    rate = (got * 1e9 / (now - tick)).toInt()
                    if (rate > 0 && now - told > 10_000_000_000L) { told = now; Log.i("RayNeoDesk", "orologio: $rate letture al secondo, buco più lungo $worst ms"); worst = 0 }
                    got = 0
                    tick = now
                    if (text.isNotEmpty()) save()
                    if (turned != 0L && now - turned > 1_000_000_000L) { turned = 0L; Prefs.save(); Log.i("RayNeoDesk", "orologio: schermi a %.0f°, corona a %.0f".format(Prefs.shownDeg, crown.value)) }
                }
            }
        } catch (e: Throwable) {
            rate = 0
            try { socket?.close() } catch (_: Throwable) {}
            // rete cambiata, o porta occupata: si riprova da soli
            if (thread === me) { if (!failed) Log.w("RayNeoDesk", "orologio: $e"); failed = true; try { Thread.sleep(3000) } catch (_: InterruptedException) {} }
        }
        save()
        rate = 0
        try { lock?.release() } catch (_: Throwable) {}
    }

    /** Indirizzo del telefono sul Wi-Fi, da scrivere nell'app dell'iPhone. Si mostra soltanto: nel registro non va. */
    private fun address(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && (it.name.startsWith("wlan") || it.name.startsWith("swlan") || it.name.startsWith("ap")) }
            .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address }?.hostAddress
    } catch (_: Throwable) { null }

    /** Per la pagina delle impostazioni. */
    fun words(): String {
        val where = address()?.let { tr("Indirizzo: %s, porta %s", "Address: %s, port %s").format(it, PORT) } ?: tr("Il telefono non è sul Wi-Fi", "The phone isn't on Wi-Fi")
        return where + "\n" + when {
            !Prefs.watchMotion -> tr("Spento", "Off")
            failed -> tr("Non riesco ad ascoltare: spegni e riaccendi", "I can't listen: turn it off and on again")
            rate > 0 -> tr("Orologio collegato, %s letture al secondo", "Watch connected, %s readings per second").format(rate)
            else -> tr("Non arriva niente: apri TDInput su iPhone e orologio, sulla stessa rete Wi-Fi, tocca Reconnect e controlla l'indirizzo", "Nothing is arriving: open TDInput on your iPhone and watch, on the same Wi-Fi, tap Reconnect and check the address")
        }
    }
}
