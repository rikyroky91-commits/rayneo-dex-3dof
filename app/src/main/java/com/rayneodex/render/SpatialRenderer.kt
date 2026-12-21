package com.rayneodex.render

import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.view.Surface
import com.rayneodex.Prefs
import com.rayneodex.desktop.Cursor
import com.rayneodex.desktop.DesktopSession
import com.rayneodex.desktop.DesktopWindows
import com.rayneodex.desktop.Place
import com.rayneodex.math.Mat3
import com.rayneodex.pose.EyePosition
import com.rayneodex.pose.PoseHub
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Disegna il desktop virtuale come uno schermo fermo nello spazio (piatto o curvo),
 * con la rotazione della testa e il cursore. La texture arriva dal display virtuale
 * direttamente in GPU (SurfaceTexture, nessuna copia).
 */
class SpatialRenderer : GLSurfaceView.Renderer {
    private val surfaceLock = Any()

    private var panelProgram = 0
    private var cursorProgram = 0
    private var uPanelMvp = -1
    private var uPanelTex = -1
    private var uPanelTexture = -1
    private var uPanelSpread = -1
    private var uCursorMvp = -1

    /** Uno schermo virtuale disegnato nello spazio. */
    private class Panel(val screen: DesktopSession.Screen, val texture: Int) {
        @Volatile var frameAvailable = false
        val texMatrix = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
        val surfaceTexture = SurfaceTexture(texture).apply {
            setDefaultBufferSize(DesktopSession.WIDTH * DesktopSession.scale, DesktopSession.HEIGHT * DesktopSession.scale)
            setOnFrameAvailableListener { frameAvailable = true }
        }
        val surface = Surface(surfaceTexture)

        fun release() {
            try {
                surfaceTexture.setOnFrameAvailableListener(null)
                surfaceTexture.release()
            } catch (_: Throwable) {
            }
            try {
                surface.release()
            } catch (_: Throwable) {
            }
        }
    }

    private var panels: List<Panel> = emptyList()
    private var shownScreens: List<DesktopSession.Screen>? = null
    private var released = false
    private val model = FloatArray(16)
    private val panelMvp = FloatArray(16)
    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val mvp = FloatArray(16)
    private val head = FloatArray(9)
    private val eye = FloatArray(3)
    private var aspect = 16f / 9f
    private var viewWidth = 0
    private var viewHeight = 0
    private val eyeView = FloatArray(16)
    private val eyeProj = FloatArray(16)
    private val crop = FloatArray(4)
    private var uPanelCrop = -1

    /** Frequenza degli occhiali; 0 = anteprima sul telefono, senza disegno ritardato. */
    @Volatile var refreshHz = 0f
    private var pacer: FramePacer? = null

    private var mesh: FloatBuffer? = null
    private var meshVertices = 0
    private var meshCurved = false
    private var meshPanelDeg = -1f
    private var panelWidth = 1f
    private var panelHeight = 1f
    private val cursorBuffer: FloatBuffer =
        ByteBuffer.allocateDirect(4 * 5 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        panelProgram = GlUtil.program(PANEL_VS, PANEL_FS)
        cursorProgram = GlUtil.program(CURSOR_VS, CURSOR_FS)
        uPanelMvp = GLES30.glGetUniformLocation(panelProgram, "uMvp")
        uPanelTex = GLES30.glGetUniformLocation(panelProgram, "uTex")
        uPanelTexture = GLES30.glGetUniformLocation(panelProgram, "uTexture")
        uPanelSpread = GLES30.glGetUniformLocation(panelProgram, "uSpread")
        uPanelCrop = GLES30.glGetUniformLocation(panelProgram, "uCrop")
        uCursorMvp = GLES30.glGetUniformLocation(cursorProgram, "uMvp")

        synchronized(surfaceLock) { releaseLocked() }
        meshPanelDeg = -1f
        syncPanels()
    }

    /** Crea o toglie i pannelli quando cambia l'elenco degli schermi (thread OpenGL). */
    private fun syncPanels() {
        val want = DesktopSession.screens
        if (want === shownScreens) return
        val fresh = ArrayList<Panel>()
        synchronized(surfaceLock) {
            if (released) return
            val (keep, gone) = panels.partition { it.screen in want }
            for (p in gone) {
                p.release()
                GLES30.glDeleteTextures(1, intArrayOf(p.texture), 0)
            }
            panels = want.map { s -> keep.firstOrNull { it.screen === s } ?: Panel(s, newTexture()).also { fresh += it } }
            shownScreens = want
        }
        for (p in fresh) DesktopSession.onRendererSurface(p.screen, p.surface)
    }

    private fun newTexture(): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val target = GLES11Ext.GL_TEXTURE_EXTERNAL_OES
        GLES30.glBindTexture(target, ids[0])
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        return ids[0]
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewWidth = width
        viewHeight = height
        val hz = refreshHz
        pacer = if (hz > 0f) FramePacer(hz).also { it.surfaceChanged() } else null
        stereo = Stereo.isSideBySide(width, height)
        val eyeWidth = if (stereo) width / 2 else width
        aspect = if (height > 0) eyeWidth.toFloat() / height else 16f / 9f
    }

    override fun onDrawFrame(gl: GL10?) {
        syncPanels()
        // si aspetta qui: anche le immagini dei desktop saranno le più recenti
        val present = pacer?.begin() ?: 0L
        val list: List<Panel>
        synchronized(surfaceLock) {
            if (released) return
            list = panels
            for (p in list) {
                if (!p.frameAvailable) continue
                p.frameAvailable = false
                try {
                    p.surfaceTexture.updateTexImage()
                    p.surfaceTexture.getTransformMatrix(p.texMatrix)
                } catch (_: Throwable) {
                }
            }
        }

        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        ensureMesh()

        val hfov = Math.toRadians(Prefs.hfovDeg.toDouble())
        val vfovDeg = Math.toDegrees(2.0 * atan(tan(hfov / 2.0) / aspect)).toFloat()
        Matrix.perspectiveM(proj, 0, vfovDeg, aspect, 0.05f, 50f)
        // computeHead aggiunge Prefs.predictionMs: coi tempi veri quel valore resta solo come ritocco attorno a 35
        val now = if (present != 0L) present - MEASURED_AHEAD_NS else System.nanoTime()
        if (PoseHub.computeHead(now, head)) {
            EyePosition.compute(head, now, eye)
            Mat3.toView(head, view, eye)
        } else Matrix.setIdentityM(view, 0)
        if (!stereo) {
            GLES30.glViewport(0, 0, viewWidth, viewHeight)
            Matrix.multiplyMM(mvp, 0, proj, 0, view, 0)
            drawScreens(list, 0)
            return
        }
        for (side in 0..1) {
            GLES30.glViewport(side * viewWidth / 2, 0, viewWidth / 2, viewHeight)
            view.copyInto(eyeView)
            proj.copyInto(eyeProj)
            Stereo.shift(eyeProj, eyeView, side)
            Matrix.multiplyMM(mvp, 0, eyeProj, 0, eyeView, 0)
            drawScreens(list, side)
        }
    }

    private fun drawScreens(list: List<Panel>, side: Int) {
        // gli schermi stanno attorno a quello centrale, ognuno rivolto verso gli occhi
        val stepX = Place.stepX(Prefs.panelDeg)
        val stepY = Place.stepY(Prefs.panelDeg, Prefs.curved, DesktopSession.WIDTH.toFloat() / DesktopSession.HEIGHT)
        val active = DesktopSession.active
        val alone = DesktopWindows.isFullscreen(active.displayId)
        for (p in list) {
            if (alone && p.screen !== active) continue
            val place = p.screen.place
            Matrix.setRotateM(model, 0, -place.col * stepX, 0f, 1f, 0f)
            if (place.row != 0) Matrix.rotateM(model, 0, place.row * stepY, 1f, 0f, 0f)
            Matrix.multiplyMM(panelMvp, 0, mvp, 0, model, 0)
            // un video 3D ha due immagini in una: ogni occhio vede la sua (senza 3D negli occhiali, solo la sinistra)
            Stereo.crop(if (alone) Prefs.video3d else Stereo.FLAT, side, crop)
            drawPanel(p)
            if (p.screen === active && !Cursor.hidden) drawCursor()
        }
    }

    /** Ricostruisce la geometria se cambiano dimensione o curvatura. */
    private fun ensureMesh() {
        val curved = Prefs.curved
        val deg = Prefs.panelDeg
        if (mesh != null && curved == meshCurved && deg == meshPanelDeg) return
        meshCurved = curved
        meshPanelDeg = deg
        val theta = Math.toRadians(deg.toDouble()).toFloat()
        val columns = if (curved) 64 else 1
        panelWidth = if (curved) DISTANCE * theta else 2f * DISTANCE * tan(theta / 2f)
        panelHeight = panelWidth * DesktopSession.HEIGHT / DesktopSession.WIDTH
        val data = FloatArray((columns + 1) * 2 * 5)
        var k = 0
        for (i in 0..columns) {
            val u = i.toFloat() / columns
            val x: Float
            val z: Float
            if (curved) {
                val a = (u - 0.5f) * theta
                x = DISTANCE * sin(a)
                z = -DISTANCE * cos(a)
            } else {
                x = (u - 0.5f) * panelWidth
                z = -DISTANCE
            }
            // in basso (v = 0) e in alto (v = 1)
            data[k++] = x; data[k++] = -panelHeight / 2f; data[k++] = z; data[k++] = u; data[k++] = 0f
            data[k++] = x; data[k++] = panelHeight / 2f; data[k++] = z; data[k++] = u; data[k++] = 1f
        }
        val fb = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fb.put(data).position(0)
        mesh = fb
        meshVertices = (columns + 1) * 2
    }

    private fun drawPanel(p: Panel) {
        val fb = mesh ?: return
        GLES30.glUseProgram(panelProgram)
        GLES30.glUniformMatrix4fv(uPanelMvp, 1, false, panelMvp, 0)
        GLES30.glUniformMatrix4fv(uPanelTex, 1, false, p.texMatrix, 0)
        GLES30.glUniform4f(uPanelCrop, crop[0], crop[1], crop[2], crop[3])
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p.texture)
        GLES30.glUniform1i(uPanelTexture, 0)
        GLES30.glUniform1f(uPanelSpread, if (DesktopSession.scale > 1) 1f else 0f)
        fb.position(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 20, fb)
        GLES30.glEnableVertexAttribArray(0)
        fb.position(3)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 20, fb)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, meshVertices)
    }

    private fun drawCursor() {
        if (DesktopSession.displayId < 0) return
        val w = Cursor.width.coerceAtLeast(1f)
        val h = Cursor.height.coerceAtLeast(1f)
        val u = (Cursor.x / w).coerceIn(0f, 1f)
        val vTop = (Cursor.y / h).coerceIn(0f, 1f)
        val y = panelHeight / 2f - vTop * panelHeight
        val cx: Float
        val cz: Float
        val rx: Float
        val rz: Float
        if (Prefs.curved) {
            val theta = Math.toRadians(Prefs.panelDeg.toDouble()).toFloat()
            val a = (u - 0.5f) * theta
            val r = DISTANCE - 0.01f
            cx = r * sin(a); cz = -r * cos(a)
            rx = cos(a); rz = sin(a)
        } else {
            cx = (u - 0.5f) * panelWidth; cz = -DISTANCE + 0.01f
            rx = 1f; rz = 0f
        }
        val s = panelWidth * 0.007f
        cursorBuffer.position(0)
        for (i in 0 until 4) {
            val lx = CURSOR_CORNERS[i * 2]
            val ly = CURSOR_CORNERS[i * 2 + 1]
            cursorBuffer.put(cx + rx * lx * s)
            cursorBuffer.put(y + ly * s)
            cursorBuffer.put(cz + rz * lx * s)
            cursorBuffer.put(lx)
            cursorBuffer.put(ly)
        }
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glUseProgram(cursorProgram)
        GLES30.glUniformMatrix4fv(uCursorMvp, 1, false, panelMvp, 0)
        cursorBuffer.position(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 20, cursorBuffer)
        GLES30.glEnableVertexAttribArray(0)
        cursorBuffer.position(3)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 20, cursorBuffer)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    /** Idempotente e sicuro rispetto al thread OpenGL. */
    fun release() {
        synchronized(surfaceLock) {
            released = true
            releaseLocked()
        }
    }

    private fun releaseLocked() {
        for (p in panels) p.release()
        panels = emptyList()
        shownScreens = null
    }

    companion object {
        /** Distanza virtuale dello schermo (metri). La dimensione apparente dipende solo dall'angolo. */
        internal const val DISTANCE = 2f
        private const val MEASURED_AHEAD_NS = 35_000_000L
        /** Gli occhiali sono in 3D (3840x1080). */
        @Volatile var stereo = false
            private set
        private val CURSOR_CORNERS = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)

        private const val PANEL_VS = """#version 300 es
uniform mat4 uMvp;
uniform mat4 uTex;
uniform vec4 uCrop;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec2 aUv;
out vec2 vUv;
void main() {
    gl_Position = uMvp * vec4(aPos, 1.0);
    vUv = (uTex * vec4(uCrop.xy + aUv * uCrop.zw, 0.0, 1.0)).xy;
}"""

        private const val PANEL_FS = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
uniform samplerExternalOES uTexture;
uniform float uSpread;
in vec2 vUv;
out vec4 fragColor;
void main() {
    if (uSpread == 0.0) { fragColor = texture(uTexture, vUv); return; }
    // 4K visto da lontano: più punti per pixel, altrimenti il testo sfarfalla (niente mipmap su queste texture)
    vec2 dx = dFdx(vUv) * uSpread;
    vec2 dy = dFdy(vUv) * uSpread;
    fragColor = 0.25 * (texture(uTexture, vUv + 0.125 * dx + 0.375 * dy) + texture(uTexture, vUv - 0.125 * dx - 0.375 * dy)
        + texture(uTexture, vUv + 0.375 * dx - 0.125 * dy) + texture(uTexture, vUv - 0.375 * dx + 0.125 * dy));
}"""

        private const val CURSOR_VS = """#version 300 es
uniform mat4 uMvp;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec2 aLocal;
out vec2 vLocal;
void main() {
    gl_Position = uMvp * vec4(aPos, 1.0);
    vLocal = aLocal;
}"""

        private const val CURSOR_FS = """#version 300 es
precision mediump float;
in vec2 vLocal;
out vec4 fragColor;
void main() {
    float d = length(vLocal);
    if (d > 1.0) discard;
    vec3 c = d < 0.62 ? vec3(1.0) : vec3(0.05, 0.05, 0.05);
    fragColor = vec4(c, 0.95);
}"""
    }
}

object GlUtil {
    fun program(vs: String, fs: String): Int {
        val v = shader(GLES30.GL_VERTEX_SHADER, vs)
        val f = shader(GLES30.GL_FRAGMENT_SHADER, fs)
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, v)
        GLES30.glAttachShader(p, f)
        GLES30.glLinkProgram(p)
        GLES30.glDeleteShader(v)
        GLES30.glDeleteShader(f)
        val status = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) throw RuntimeException("link: " + GLES30.glGetProgramInfoLog(p))
        return p
    }

    private fun shader(type: Int, src: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        val status = IntArray(1)
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) throw RuntimeException("shader: " + GLES30.glGetShaderInfoLog(s))
        return s
    }
}
