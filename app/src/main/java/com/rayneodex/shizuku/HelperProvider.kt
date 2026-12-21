package com.rayneodex.shizuku

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process

/** Porta d'ingresso per il servizio shell: accetta solo l'utente shell (adb), mai un'altra app. */
class HelperProvider : ContentProvider() {
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (Binder.getCallingUid() != Process.SHELL_UID) throw SecurityException("solo la shell")
        if (method != METHOD) return null
        val b = extras?.getBinder("binder") ?: return null
        ShizukuBridge.attachHelper(b)
        return Bundle().apply { putBinder("app", alive) }
    }

    override fun onCreate() = true
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun getType(u: Uri): String? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0

    companion object {
        const val METHOD = "servizio"
        /** Il servizio se ne accorge quando l'app muore. */
        private val alive = Binder()
    }
}
