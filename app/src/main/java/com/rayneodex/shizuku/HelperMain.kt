package com.rayneodex.shizuku

import android.annotation.SuppressLint
import android.content.AttributionSource
import android.content.Context
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.util.Log
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.system.exitProcess

/**
 * Il servizio shell senza Shizuku. Lo avvia [SelfStart] dal debug wireless con app_process, quindi gira come utente shell
 * e resta vivo anche ad app chiusa, fino al riavvio del telefono. Consegna [DesktopService] all'app chiamando il suo
 * [HelperProvider]; dopo, l'app può richiederlo da una porta locale con la parola segreta ricevuta all'avvio.
 *
 * Argomenti: pacchetto, porta, segreto, versione, utente.
 */
@SuppressLint("PrivateApi", "DiscouragedPrivateApi", "BlockedPrivateApi")
object HelperMain {
    private const val TAG = "RayNeoDesk"
    private lateinit var service: DesktopService
    private lateinit var pkg: String
    private var user = 0
    private var watched: IBinder? = null

    @JvmStatic
    fun main(args: Array<String>) {
        try {
            pkg = args[0]
            val port = args[1].toInt()
            val secret = args[2]
            val version = args[3]
            user = args[4].toInt()
            check(Process.myUid() == Process.SHELL_UID) { "utente ${Process.myUid()}, non shell" }
            // prima la porta: se è occupata ce n'è già uno
            val socket = ServerSocket(port, 4, InetAddress.getByName("127.0.0.1"))
            HiddenApiBypass.addHiddenApiExemptions("")
            @Suppress("DEPRECATION")
            Looper.prepareMainLooper()
            val at = Class.forName("android.app.ActivityThread")
            val thread = at.getMethod("systemMain").invoke(null)
            val system = at.getMethod("getSystemContext").invoke(thread) as Context
            service = DesktopService(system.createPackageContext(pkg, Context.CONTEXT_INCLUDE_CODE or Context.CONTEXT_IGNORE_SECURITY))
            Thread({ listen(socket, secret, version) }, "richieste").start()
            Thread({ println("consegna: ${deliver()}") }, "consegna").start()
            println("pronto, processo ${Process.myPid()}")
            Looper.loop()
        } catch (t: Throwable) {
            Log.e(TAG, "servizio senza Shizuku", t)
            println("errore: $t")
            t.printStackTrace()
            exitProcess(1)
        }
    }

    private fun listen(socket: ServerSocket, secret: String, version: String) {
        while (true) {
            try {
                socket.accept().use { s ->
                    s.soTimeout = 2000
                    // una riga corta: «segreto versione»
                    val b = ByteArray(200)
                    var n = 0
                    while (n < b.size) {
                        val c = s.getInputStream().read()
                        if (c < 0 || c == 10) break
                        b[n++] = c.toByte()
                    }
                    val answer = HelperTalk.answer(String(b, 0, n), secret, version)
                    val text = if (answer == HelperTalk.OK) deliver() else answer
                    s.getOutputStream().write("$text\n".toByteArray())
                    s.getOutputStream().flush()
                    if (answer == HelperTalk.OLD) {
                        // l'app è stata aggiornata: questo codice non va più bene
                        service.destroy()
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "richiesta al servizio: $t")
            }
        }
    }

    /** Dà il servizio all'app e, quando l'app muore, chiude schermi e strati rimasti aperti. */
    @Synchronized
    private fun deliver(): String = try {
        val authority = "$pkg.helper"
        val am = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null)!!
        val token = Binder()
        val holder = am.javaClass.methods.first { it.name == "getContentProviderExternal" && it.parameterTypes.size == 4 }
            .invoke(am, authority, user, token, TAG) ?: throw IllegalStateException("app non raggiungibile")
        val provider = holder.javaClass.getField("provider").get(holder) ?: throw IllegalStateException("provider assente")
        try {
            val from = AttributionSource.Builder(Process.myUid()).setPackageName("com.android.shell").build()
            val reply = provider.javaClass.methods
                .first { it.name == "call" && it.parameterTypes.size == 5 && it.parameterTypes[0] == AttributionSource::class.java }
                .invoke(provider, from, authority, HelperProvider.METHOD, null, Bundle().apply { putBinder("binder", service.asBinder()) }) as? Bundle
            val app = reply?.getBinder("app") ?: throw IllegalStateException("l'app non ha risposto")
            if (app !== watched) {
                watched = app
                app.linkToDeath({ if (watched === app) { watched = null; service.cleanUp() } }, 0)
            }
            HelperTalk.OK
        } finally {
            try {
                am.javaClass.methods.first { it.name == "removeContentProviderExternalAsUser" && it.parameterTypes.size == 3 }
                    .invoke(am, authority, token, user)
            } catch (_: Throwable) {
            }
        }
    } catch (t: Throwable) {
        val cause = (t as? java.lang.reflect.InvocationTargetException)?.cause ?: t
        Log.w(TAG, "consegna del servizio", cause)
        "errore: $cause"
    }
}

/** Le poche parole tra app e servizio, sulla porta locale. */
internal object HelperTalk {
    const val OK = "ok"
    const val OLD = "vecchio"
    const val NO = "no"

    fun ask(secret: String, version: String) = "$secret $version"

    fun answer(line: String, secret: String, version: String): String {
        val p = line.trim().split(' ')
        return when {
            p.size != 2 || !java.security.MessageDigest.isEqual(p[0].toByteArray(), secret.toByteArray()) -> NO
            p[1] != version -> OLD
            else -> OK
        }
    }

    private fun quote(s: String) = "'" + s.replace("'", "'\\''") + "'"

    /** Comando che lascia il servizio vivo dopo la chiusura della connessione ADB. */
    fun launch(apk: String, pkg: String, port: Int, secret: String, version: String, user: Int) =
        "CLASSPATH=${quote(apk)} setsid app_process /system/bin --nice-name=rayneodesk_helper " +
            "com.rayneodex.shizuku.HelperMain $pkg $port $secret $version $user </dev/null >/data/local/tmp/rayneodesk.log 2>&1 &"
}
