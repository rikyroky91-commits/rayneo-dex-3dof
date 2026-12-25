package com.rayneodex.shizuku

import android.annotation.SuppressLint
import android.os.IBinder

/**
 * Lega un dispositivo di ingresso a uno schermo: i suoi eventi vanno alla finestra attiva di quello schermo, qualunque sia quello
 * che ha il fuoco. Così la tastiera scrive negli occhiali mentre il telefono resta il mouse. Serve Android 15.
 */
@SuppressLint("PrivateApi")
internal object DisplayLink {
    private val manager: Any by lazy {
        val b = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "input")
        Class.forName("android.hardware.input.IInputManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, b)!!
    }

    private fun call(name: String, vararg args: String): Boolean {
        val m = manager.javaClass.methods.firstOrNull { it.name == name && it.parameterTypes.size == args.size } ?: return false
        m.invoke(manager, *args)
        return true
    }

    fun uniqueId(displayId: Int): String? {
        val g = Class.forName("android.hardware.display.DisplayManagerGlobal").getMethod("getInstance").invoke(null)!!
        val info = g.javaClass.getMethod("getDisplayInfo", Int::class.java).invoke(g, displayId) ?: return null
        return info.javaClass.getField("uniqueId").get(info) as? String
    }

    /** "ok" o perché no. */
    fun set(port: String, displayId: Int): String = try {
        val unique = uniqueId(displayId)
        if (unique == null) "schermo $displayId assente"
        else if (call("addUniqueIdAssociationByPort", port, unique) || call("addUniqueIdAssociation", port, unique)) "ok"
        else "questo Android non lo permette"
    } catch (t: Throwable) {
        "${t.cause ?: t}"
    }

    fun clear(port: String) {
        try {
            if (!call("removeUniqueIdAssociationByPort", port)) call("removeUniqueIdAssociation", port)
        } catch (_: Throwable) {
        }
    }
}
