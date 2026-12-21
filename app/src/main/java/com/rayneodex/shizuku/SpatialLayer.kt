package com.rayneodex.shizuku

import android.annotation.SuppressLint
import android.graphics.Rect
import android.view.SurfaceControl

/**
 * Cinema in 3DoF: copia dal vivo di tutto un display, messa sopra a se stesso su sfondo nero e spostata secondo la
 * testa. Il video resta uno strato del compositore (HDR e protezione anticopia compresi) e non passa da OpenGL.
 * La copia contiene solo le finestre: gli strati messi da noi fuori dalle finestre non ci finiscono dentro.
 */
@SuppressLint("NewApi", "PrivateApi", "BlockedPrivateApi", "SoonBlockedPrivateApi")
internal class SpatialLayer(val displayId: Int, private val width: Int, private val height: Int) {
    private val root: SurfaceControl
    /** Quello che si muove; anche la freccia del mouse ci sta dentro, così resta sul punto giusto del video. */
    val content: SurfaceControl
    private val black: SurfaceControl
    private val mirror: SurfaceControl
    private var released = false
    private var visible = true
    @Volatile private var matrix = floatArrayOf(1f, 0f, 0f, 1f, 0f, 0f)

    init {
        mirror = SurfaceControl::class.java.getConstructor().newInstance()
        // non WindowManagerGlobal: nel processo shell la prima chiamata fallisce («ApplicationSharedMemory not initialized»)
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "window")
        val wm = Class.forName("android.view.IWindowManager\$Stub")
            .getMethod("asInterface", android.os.IBinder::class.java).invoke(null, binder)!!
        val ok = Class.forName("android.view.IWindowManager")
            .getMethod("mirrorDisplay", Int::class.java, SurfaceControl::class.java).invoke(wm, displayId, mirror)
        if (ok != true || !mirror.isValid) throw IllegalStateException("copia del display $displayId rifiutata")
        root = container("RayNeoSpatial")
        content = container("RayNeoSpatialContent")
        val b = SurfaceControl.Builder().setName("RayNeoSpatialBlack")
        b.javaClass.getMethod("setColorLayer").invoke(b)
        black = b.build()
        SurfaceControl.Transaction().use { t ->
            SurfaceControl.Transaction::class.java
                .getMethod("setColor", SurfaceControl::class.java, FloatArray::class.java)
                .invoke(t, black, floatArrayOf(0f, 0f, 0f))
            t.reparent(black, root).setLayer(black, 0).setCrop(black, Rect(0, 0, width, height)).setVisibility(black, true)
            t.reparent(content, root).setLayer(content, 2).setCrop(content, Rect(0, 0, width, height)).setVisibility(content, true)
            t.reparent(mirror, content).setLayer(mirror, 0).setVisibility(mirror, true)
            t.onTop(root, displayId, Int.MAX_VALUE - 1).setVisibility(root, true).apply()
        }
    }

    private var room: SurfaceControl? = null

    /** Lo sfondo disegnato dall'app, tra il nero e il video. */
    @Synchronized
    fun setRoom(sc: SurfaceControl, bw: Int, bh: Int) {
        if (released) return
        SurfaceControl.Transaction().use { t ->
            t.reparent(sc, root).setLayer(sc, 1).setVisibility(sc, true)
            SET_MATRIX.invoke(t, sc, width.toFloat() / bw, 0f, 0f, height.toFloat() / bh)
            t.apply()
        }
        room = sc
    }

    fun colors(cols: Int, rows: Int): IntArray = VideoColors.read(mirror, width, height, cols, rows)

    private fun container(name: String): SurfaceControl {
        val b = SurfaceControl.Builder().setName(name)
        b.javaClass.getMethod("setContainerLayer").invoke(b)
        return b.build()
    }

    /** x' = a·x + b·y + tx, y' = c·x + d·y + ty; [show] falso = fuori dalla vista. */
    @Synchronized
    fun move(show: Boolean, a: Float, b: Float, c: Float, d: Float, tx: Float, ty: Float) {
        if (released) return
        if (show) matrix = floatArrayOf(a, b, c, d, tx, ty)
        SurfaceControl.Transaction().use { t ->
            if (show) {
                // ordine di SurfaceFlinger: dsdx, dtdx, dtdy, dsdy = (a, c, b, d)
                SET_MATRIX.invoke(t, content, a, c, b, d)
                t.setPosition(content, tx, ty)
            }
            if (show != visible) t.setVisibility(content, show)
            t.apply()
        }
        visible = show
    }

    /**
     * Dove si vede adesso il punto [x],[y] del video. Anche i clic vanno mandati lì: Android li dà alla copia, che li
     * riporta da sé nelle coordinate dell'app. Le finestre vere, sotto allo sfondo nero, non li ricevono mai.
     */
    fun place(x: Float, y: Float): FloatArray {
        val m = matrix
        return floatArrayOf(m[0] * x + m[1] * y + m[4], m[2] * x + m[3] * y + m[5])
    }

    @Synchronized
    fun release() {
        if (released) return
        released = true
        room?.let { r ->
            room = null
            try { SurfaceControl.Transaction().use { it.reparent(r, null).apply() } } catch (_: Throwable) {}
            r.release()
        }
        SurfaceControl.Transaction().use {
            it.reparent(mirror, null).reparent(black, null).reparent(content, null).reparent(root, null).apply()
        }
        for (s in listOf(mirror, black, content, root)) s.release()
    }

    private companion object {
        val F: Class<*> = Float::class.java
        val SET_MATRIX: java.lang.reflect.Method =
            SurfaceControl.Transaction::class.java.getMethod("setMatrix", SurfaceControl::class.java, F, F, F, F)
    }
}
