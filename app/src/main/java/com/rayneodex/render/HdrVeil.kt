package com.rayneodex.render

import android.graphics.PixelFormat
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.util.Log
import android.view.Surface
import android.view.SurfaceControl
import com.rayneodex.Prefs
import java.util.concurrent.Executors

/**
 * Tiene in HDR il collegamento con gli occhiali anche sul desktop: un quadratino trasparente a 10 bit, dichiarato
 * BT.2020 PQ, agganciato in un angolo della superficie 3DoF ([Prefs.COLORS_HDR]). Dopo un video HDR a schermo intero
 * tutto il desktop sembrava più ricco: così resta sempre. Il desktop è SDR come prima, lo converte il telefono.
 */
object HdrVeil {
    /** Cosa è successo davvero, per i dettagli tecnici. */
    @Volatile var status = "spento"
        private set

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "velo-hdr") }
    private var parent: SurfaceControl? = null
    private var layer: SurfaceControl? = null
    private var surface: Surface? = null

    /** La superficie 3DoF è comparsa sugli occhiali. */
    fun attach(sc: SurfaceControl) = worker.execute { drop(); parent = sc; apply() }

    /** Sta per sparire: si toglie solo se è ancora la sua. */
    fun detach(sc: SurfaceControl) = worker.execute { if (parent === sc) { drop(); parent = null } }

    /** L'impostazione dei colori è cambiata. */
    fun refresh() = worker.execute { apply() }

    private fun apply() {
        val p = parent
        val want = Prefs.colors == Prefs.COLORS_HDR && p != null && p.isValid
        if (want == (layer != null)) return
        if (!want) { drop(); return }
        status = try {
            open(p!!)
            "acceso"
        } catch (t: Throwable) {
            Log.w("RayNeoDesk", "velo HDR", t)
            drop()
            "non riuscito: ${t.message}"
        }
        Log.i("RayNeoDesk", "velo HDR: $status")
    }

    private fun drop() {
        val l = layer ?: return
        layer = null
        if (l.isValid) SurfaceControl.Transaction().use { it.setVisibility(l, false).reparent(l, null).apply() }
        surface?.release()
        surface = null
        l.release()
        status = "spento"
    }

    private fun open(p: SurfaceControl) {
        val l = SurfaceControl.Builder().setName("RayNeoHdr").setParent(p).setBufferSize(SIDE, SIDE)
            .setFormat(PixelFormat.RGBA_1010102).build()
        layer = l
        val s = Surface(l).also { surface = it }
        paint(s)
        SurfaceControl.Transaction().use { it.setLayer(l, 1).setVisibility(l, true).apply() }
    }

    /** Un solo fotogramma, tutto trasparente: basta che lo strato ci sia. */
    private fun paint(s: Surface) {
        val dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val ver = IntArray(2)
        check(EGL14.eglInitialize(dpy, ver, 0, ver, 1)) { "eglInitialize" }
        val ext = EGL14.eglQueryString(dpy, EGL14.EGL_EXTENSIONS).orEmpty()
        check("EGL_EXT_gl_colorspace_bt2020_pq" in ext) { "la scheda grafica non offre BT.2020 PQ" }
        val cfg = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        val want = intArrayOf(
            EGL14.EGL_RED_SIZE, 10, EGL14.EGL_GREEN_SIZE, 10, EGL14.EGL_BLUE_SIZE, 10, EGL14.EGL_ALPHA_SIZE, 2,
            EGL14.EGL_RENDERABLE_TYPE, 0x40, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT, EGL14.EGL_NONE,
        )
        check(EGL14.eglChooseConfig(dpy, want, 0, cfg, 0, 1, n, 0) && n[0] > 0) { "nessuna superficie a 10 bit" }
        var ctx: EGLContext = EGL14.EGL_NO_CONTEXT
        var win: EGLSurface = EGL14.EGL_NO_SURFACE
        try {
            ctx = EGL14.eglCreateContext(dpy, cfg[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
            win = EGL14.eglCreateWindowSurface(dpy, cfg[0], s, intArrayOf(0x309D, 0x3340, EGL14.EGL_NONE), 0) // spazio colore: BT.2020 PQ
            check(win != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(dpy, win, win, ctx)) { "superficie HDR rifiutata" }
            if ("EGL_EXT_surface_SMPTE2086_metadata" in ext) for ((i, v) in MASTERING.withIndex()) EGL14.eglSurfaceAttrib(dpy, win, 0x3341 + i, v)
            if ("EGL_EXT_surface_CTA861_3_metadata" in ext) {
                EGL14.eglSurfaceAttrib(dpy, win, 0x3360, 1000 * SCALE)
                EGL14.eglSurfaceAttrib(dpy, win, 0x3361, 400 * SCALE)
            }
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            check(EGL14.eglSwapBuffers(dpy, win)) { "fotogramma HDR non consegnato" }
        } finally {
            // senza eglTerminate: il display EGL è lo stesso del renderer 3DoF
            EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (win != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, win)
            if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dpy, ctx)
            EGL14.eglReleaseThread()
        }
    }

    private const val SIDE = 128
    private const val SCALE = 50000

    /** Schermo di riferimento BT.2020 da 1000 nit: rosso, verde, blu, bianco (x, y), massimo e minimo. */
    private val MASTERING = intArrayOf(35400, 14600, 8500, 39850, 6550, 2300, 15635, 16450, 1000 * SCALE, 250)
}
