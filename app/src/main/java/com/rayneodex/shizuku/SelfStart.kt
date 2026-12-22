package com.rayneodex.shizuku

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.util.Log
import com.rayneodex.BuildConfig
import com.rayneodex.Prefs
import com.rayneodex.R
import com.rayneodex.shown
import com.rayneodex.tr
import io.github.muntashirakon.adb.AdbPairingRequiredException
import io.github.muntashirakon.adb.android.AdbMdns
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Avvio senza Shizuku. Una volta sola: associazione al debug wireless del telefono, col codice scritto nella notifica.
 * Poi, dopo ogni riavvio, l'app accende da sé il debug wireless (serve il Wi-Fi), si collega e lancia [HelperMain].
 */
object SelfStart {
    private const val TAG = "RayNeoDesk"
    private const val CHANNEL = "associazione"
    private const val NOTE = 2
    internal const val CODE = "codice"

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "avvio-proprio") }
    private val busy = AtomicBoolean(false)
    private lateinit var app: Context
    private lateinit var sp: SharedPreferences
    private val link by lazy { AdbLink(app) }
    @Volatile private var arrived: CountDownLatch? = null

    @Volatile var status = "non associato"
        private set
    val paired get() = ::sp.isInitialized && sp.getBoolean("paired", false)

    fun init(c: Context) {
        if (::app.isInitialized) return
        app = c.applicationContext
        sp = app.getSharedPreferences("avvio", Context.MODE_PRIVATE)
        if (paired) status = "associato"
    }

    private fun port() = sp.getInt("port", 0).takeIf { it != 0 }
        ?: (41000 + SecureRandom().nextInt(8000)).also { sp.edit().putInt("port", it).apply() }

    private fun secret() = sp.getString("secret", null)
        ?: ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }.also { sp.edit().putString("secret", it).apply() }

    private fun version() = BuildConfig.VERSION_CODE.toString()

    internal fun onDelivered() {
        status = "attivo"
        arrived?.countDown()
    }

    // ------------------------------------------------------------------ associazione

    /** Notifica con il campo per il codice, poi le impostazioni: il codice si legge lì e la finestra deve restare aperta. */
    fun beginPairing(c: Context) {
        init(c)
        status = "scrivi il codice nella notifica"
        note(tr("Associa Real Dex for Glasses", "Pair Real Dex for Glasses"), tr("In «Debug wireless» tocca «Associa dispositivo con codice», poi scrivi qui le 6 cifre", "In Wireless debugging tap “Pair device with pairing code”, then type the 6 digits here"), input = true)
        val i = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
            .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", "toggle_adb_wireless") })
        try {
            c.startActivity(i)
        } catch (t: Throwable) {
            status = "apri a mano Opzioni sviluppatore → Debug wireless"
        }
    }

    internal fun pair(code: String, done: () -> Unit) = worker.execute {
        try {
            val digits = code.filter { it.isDigit() }
            if (digits.length != 6) {
                note(tr("Codice non valido", "Code not valid"), tr("Servono le 6 cifre", "All 6 digits are needed"), input = true)
                return@execute
            }
            status = "associazione"
            note(tr("Associazione…", "Pairing…"), tr("Un momento", "One moment"), input = false)
            val at = find(AdbMdns.SERVICE_TYPE_TLS_PAIRING, 7000)
                ?: throw IllegalStateException("la finestra del codice non è aperta")
            link.pair(at.first, at.second, digits)
            sp.edit().putBoolean("paired", true).apply()
            status = "associato"
            note(tr("Associato", "Paired"), tr("Real Dex for Glasses ora parte da solo, senza Shizuku", "Real Dex for Glasses now starts by itself, without Shizuku"), input = false)
            launch()
        } catch (t: Throwable) {
            Log.w(TAG, "associazione", t)
            status = "associazione non riuscita: ${t.message}"
            note(tr("Associazione non riuscita", "Pairing failed"), shown(t.message.orEmpty()) + ". " + tr("Riapri «Associa dispositivo con codice» e riprova", "Open “Pair device with pairing code” again and retry"), input = true)
        } finally {
            done()
        }
    }

    fun forget() {
        sp.edit().putBoolean("paired", false).apply()
        status = "non associato"
    }

    private fun find(type: String, timeoutMs: Long): Pair<String, Int>? {
        val got = CountDownLatch(1)
        var found: Pair<String, Int>? = null
        val m = AdbMdns(app, type) { host, port ->
            if (host != null && port > 0) {
                found = (host.hostAddress ?: "127.0.0.1") to port
                got.countDown()
            }
        }
        m.start()
        try {
            got.await(timeoutMs, TimeUnit.MILLISECONDS)
        } finally {
            try { m.stop() } catch (_: Throwable) {}
        }
        return found
    }

    // ------------------------------------------------------------------ avvio

    /** Riprende il servizio già acceso o lo avvia; se non riesce prova Shizuku. */
    fun start() {
        if (!busy.compareAndSet(false, true)) return
        worker.execute {
            try {
                launch()
            } catch (t: Throwable) {
                Log.w(TAG, "avvio senza Shizuku", t)
                status = when (t) {
                    is AdbPairingRequiredException -> { forget(); "da associare di nuovo" }
                    else -> t.message ?: t.toString()
                }
                ShizukuBridge.connectShizuku()
            } finally {
                busy.set(false)
            }
        }
    }

    private fun launch() {
        if (ShizukuBridge.service != null) return
        val wait = CountDownLatch(1)
        arrived = wait
        when (val r = ask()) {
            HelperTalk.OK -> if (wait.await(3, TimeUnit.SECONDS)) return
            HelperTalk.OLD -> Thread.sleep(800) // si sta chiudendo
            else -> if (r != null) Log.i(TAG, "servizio già acceso: $r")
        }
        status = "accendo il debug wireless"
        if (!wirelessOn()) throw IllegalStateException("accendi il debug wireless (serve il Wi-Fi)")
        status = "mi collego al telefono"
        val at = find(AdbMdns.SERVICE_TYPE_TLS_CONNECT, 10_000) ?: throw IllegalStateException("debug wireless non trovato: sei collegato al Wi-Fi?")
        try {
            link.setTimeout(10, TimeUnit.SECONDS)
            link.setThrowOnUnauthorised(true)
            if (!link.connect(at.first, at.second) && !link.isConnected) throw IllegalStateException("collegamento rifiutato")
            status = "avvio il servizio"
            val cmd = HelperTalk.launch(app.applicationInfo.sourceDir, app.packageName, port(), secret(), version(), Process.myUid() / 100000)
            // il permesso serve per riaccendere da soli il debug wireless dopo un riavvio
            val out = shell("pm grant ${app.packageName} android.permission.WRITE_SECURE_SETTINGS; $cmd sleep 1; echo lanciato")
            Log.i(TAG, "servizio senza Shizuku: ${out.trim()}")
            if (!wait.await(12, TimeUnit.SECONDS)) {
                val log = shell("tail -n 4 /data/local/tmp/rayneodesk.log").trim()
                throw IllegalStateException("il servizio non risponde: ${log.takeLast(200)}")
            }
        } finally {
            try { link.disconnect() } catch (_: Throwable) {}
        }
    }

    private fun shell(command: String): String {
        val s = link.openStream("shell:$command")
        return try {
            s.openInputStream().bufferedReader().readText()
        } catch (_: java.io.IOException) {
            "" // la connessione si chiude a comando finito
        } finally {
            try { s.close() } catch (_: Throwable) {}
        }
    }

    /** null = nessuno in ascolto. */
    private fun ask(): String? = try {
        Socket().use { s ->
            s.connect(InetSocketAddress("127.0.0.1", port()), 500)
            s.soTimeout = 5000
            s.getOutputStream().write((HelperTalk.ask(secret(), version()) + "\n").toByteArray())
            s.getOutputStream().flush()
            s.getInputStream().bufferedReader().readLine()
        }
    } catch (_: java.io.IOException) {
        null
    }

    private fun wirelessOn(): Boolean {
        val key = "adb_wifi_enabled"
        fun on() = Settings.Global.getInt(app.contentResolver, key, 0) == 1
        if (on()) return true
        try {
            Settings.Global.putInt(app.contentResolver, key, 1)
        } catch (_: SecurityException) {
            return false // primo avvio: il permesso lo dà il servizio
        }
        repeat(10) {
            Thread.sleep(300)
            if (!on()) return false // senza Wi-Fi il sistema lo rispegne
        }
        return true
    }

    // ------------------------------------------------------------------ notifica

    private fun note(title: String, text: String, input: Boolean) {
        val nm = app.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, tr("Associazione", "Pairing"), NotificationManager.IMPORTANCE_HIGH))
        val icon = Icon.createWithResource(app, R.drawable.ic_recenter)
        val b = Notification.Builder(app, CHANNEL).setSmallIcon(icon).setContentTitle(title).setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true)
        if (input) {
            val pi = PendingIntent.getBroadcast(app, 0, Intent(app, PairingReceiver::class.java), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            b.addAction(Notification.Action.Builder(icon, tr("Scrivi il codice", "Type the code"), pi)
                .addRemoteInput(RemoteInput.Builder(CODE).setLabel(tr("6 cifre", "6 digits")).build()).build())
        }
        nm.notify(NOTE, b.build())
    }
}

class PairingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val code = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(SelfStart.CODE)?.toString() ?: return
        Prefs.init(context) // la lingua scelta
        SelfStart.init(context)
        ShizukuBridge.init(context)
        val pending = goAsync()
        SelfStart.pair(code) { pending.finish() }
    }
}
