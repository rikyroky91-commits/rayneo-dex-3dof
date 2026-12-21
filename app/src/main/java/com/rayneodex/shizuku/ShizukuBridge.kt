package com.rayneodex.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.rayneodex.BuildConfig
import com.rayneodex.IDesktopService
import com.rayneodex.desktop.DesktopSession
import com.rayneodex.render.GlassesCover
import rikka.shizuku.Shizuku

/** Collegamento dell'app al servizio che gira dentro Shizuku. */
object ShizukuBridge {
    private const val REQUEST_CODE = 4242

    @Volatile var service: IDesktopService? = null
        private set
    @Volatile var status = "Shizuku non controllato"
        private set

    /** Avvisa la schermata quando il servizio è (di nuovo) pronto. */
    @Volatile var onReady: (() -> Unit)? = null

    private var initialized = false
    private var bound = false

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(BuildConfig.APPLICATION_ID, DesktopService::class.java.name))
            .daemon(false)
            .processNameSuffix("desktop")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder == null || !binder.pingBinder()) {
                status = "servizio Shizuku non valido"
                return
            }
            // il servizio proprio può essere arrivato prima
            if (service == null) use(IDesktopService.Stub.asInterface(binder), "con Shizuku")
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            bound = false
            status = "servizio Shizuku chiuso"
            DesktopSession.onServiceLost()
        }
    }

    private fun use(svc: IDesktopService, how: String) {
        service = svc
        val uid = try { svc.uid } catch (_: Throwable) { -1 }
        status = "collegato $how${if (uid == 2000) "" else " (utente $uid)"}"
        DesktopSession.onServiceReady()
        GlassesCover.onServiceReady()
        onReady?.invoke()
    }

    /** Arriva il servizio avviato dall'app stessa ([SelfStart]). */
    internal fun attachHelper(binder: IBinder) {
        if (service?.asBinder() !== binder) {
            val svc = IDesktopService.Stub.asInterface(binder)
            binder.linkToDeath({
                if (service?.asBinder() === binder) {
                    service = null
                    status = "servizio chiuso"
                    DesktopSession.onServiceLost()
                }
            }, 0)
            use(svc, "senza Shizuku")
        }
        SelfStart.onDelivered()
    }

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        SelfStart.init(context)
        Shizuku.addBinderReceivedListenerSticky { if (!SelfStart.paired) connectShizuku() }
        Shizuku.addBinderDeadListener {
            val ours = bound
            bound = false
            if (!ours) return@addBinderDeadListener // si usa il servizio proprio
            service = null
            status = "Shizuku si è fermato"
            DesktopSession.onServiceLost()
        }
        Shizuku.addRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQUEST_CODE) {
                if (grantResult == PackageManager.PERMISSION_GRANTED) connectShizuku()
                else status = "permesso Shizuku negato"
            }
        }
    }

    fun connect() {
        if (service != null) return
        if (SelfStart.paired) SelfStart.start() else connectShizuku()
    }

    internal fun connectShizuku() {
        if (!Shizuku.pingBinder()) {
            status = if (SelfStart.paired) SelfStart.status else "non avviato: tocca «Associa» in Avvio, oppure avvia Shizuku"
            return
        }
        if (Shizuku.isPreV11()) {
            status = "Shizuku troppo vecchio: aggiornalo"
            return
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            status = "serve il permesso Shizuku"
            Shizuku.requestPermission(REQUEST_CODE)
            return
        }
        if (service != null) return
        if (!bound) {
            bound = true
            status = "avvio del servizio..."
            try {
                Shizuku.bindUserService(args, connection)
            } catch (t: Throwable) {
                bound = false
                status = "errore Shizuku: $t"
            }
        }
    }

    fun disconnect() {
        if (!bound) return
        try {
            Shizuku.unbindUserService(args, connection, true)
        } catch (_: Throwable) {
        }
        bound = false
        service = null
        status = "scollegato"
    }
}
