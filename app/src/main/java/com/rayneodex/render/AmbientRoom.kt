package com.rayneodex.render

import android.graphics.PixelFormat
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.util.Log
import android.view.Surface
import android.view.SurfaceControl
import com.rayneodex.Prefs
import com.rayneodex.shizuku.ShizukuBridge
import java.nio.ByteBuffer
import kotlin.math.exp
import kotlin.math.tan

/**
 * La stanza attorno al video del Cinema: buio con la luce dei colori del video che sfuma oltre i bordi, il riflesso sul
 * pavimento o un cielo di stelle ([Prefs.ambient]). È uno strato a parte, sotto al video: l'immagine HDR non si tocca.
 * I colori li legge il servizio shell, 16x9 punti otto volte al secondo; i video protetti danno nero → luce neutra.
 */
class AmbientRoom(private val width: Int, private val height: Int, private val hz: Float) {
    /** Nessuna stanza: resta lo sfondo nero, ma il ritmo degli occhiali serve lo stesso a [CinemaSpatial]. */
    val plain = Prefs.ambient == 0
    /** La stanza 3D ([RoomScene]) invece della sola luce: piena risoluzione, colori del video letti più fini, per i riflessi. */
    val real = Prefs.ambient == Prefs.ROOM_3D
    val bw = if (real) 1920 else if (plain) 64 else 960
    val bh = if (real) 1080 else if (plain) 36 else 540
    private val cols = if (real) 64 else 16
    private val rows = if (real) 36 else 9
    val layer: SurfaceControl = SurfaceControl.Builder().setName("RayNeoRoom").setBufferSize(bw, bh)
        .setFormat(PixelFormat.RGBA_8888).setOpaque(true).build()
    private val surface = Surface(layer)
    @Volatile private var running = true
    private val target = FloatArray(cols * rows * 3)
    @Volatile private var fresh = false

    private val pacer = FramePacer(hz)
    private val draw = Thread({ loop() }, "ambiente")
    private val sample = Thread({ sampleLoop() }, "colori-video")

    fun stop() {
        running = false
        sample.interrupt()
        try { draw.join(500) } catch (_: InterruptedException) {}
        surface.release()
        layer.release()
    }

    // ------------------------------------------------------------------ colori del video

    private fun sampleLoop() {
        var failed = 0
        var dark = 0
        var seen = false
        while (running) {
            val px = try { ShizukuBridge.service?.sampleVideo(cols, rows) } catch (_: Throwable) { null }
            if (px == null || px.size != cols * rows) {
                if (++failed >= 10) {
                    status = "luce neutra (colori non leggibili)"
                    neutral()
                    return
                }
            } else {
                failed = 0
                if (px.all { it and 0xFFFFFF == 0 }) {
                    // nero assoluto fin dall'inizio: video protetto
                    if (!seen && ++dark == 40) neutral()
                    if (seen) soften(px)
                } else {
                    seen = true
                    status = "luce dal video"
                    soften(px)
                }
            }
            try { Thread.sleep(120) } catch (_: InterruptedException) { return }
        }
    }

    private fun neutral() = synchronized(target) {
        for (i in 0 until cols * rows) { target[i * 3] = 0.10f; target[i * 3 + 1] = 0.13f; target[i * 3 + 2] = 0.22f }
        if (status == "luce dal video") status = "luce neutra"
        fresh = true
    }

    /** Colori sfumati: ogni punto prende i vicini e un po' della media, così anche le bande nere dei film fanno luce. */
    private fun soften(px: IntArray) {
        fun c(i: Int, k: Int): Float {
            val v = (px[i] shr (16 - 8 * k) and 0xFF) / 255f
            return v * v
        }
        if (real) return synchronized(target) {
            // ai riflessi serve l'immagine com'è
            for (i in px.indices) for (k in 0..2) target[i * 3 + k] = c(i, k)
            fresh = true
        }
        val avg = FloatArray(3) { k -> (px.indices.sumOf { c(it, k).toDouble() } / px.size).toFloat() }
        synchronized(target) {
            for (y in 0 until rows) for (x in 0 until cols) for (k in 0..2) {
                var s = 0f
                var n = 0f
                for (dy in -2..2) for (dx in -2..2) {
                    val xx = x + dx
                    val yy = y + dy
                    if (xx !in 0 until cols || yy !in 0 until rows) continue
                    val w = 1f / (1 + dx * dx + dy * dy)
                    s += w * c(yy * cols + xx, k); n += w
                }
                target[(y * cols + x) * 3 + k] = 0.6f * s / n + 0.4f * avg[k]
            }
            fresh = true
        }
    }

    // ------------------------------------------------------------------ disegno

    private var dpy: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var ctx: EGLContext = EGL14.EGL_NO_CONTEXT
    private var win: EGLSurface = EGL14.EGL_NO_SURFACE

    // in fondo ai campi: i thread li usano subito
    init {
        draw.start()
        if (!plain) sample.start()
    }

    private fun loop() {
        try {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY)
            open()
            pacer.surfaceChanged()
            if (real) return lounge()
            if (plain) return black()
            val p = GlUtil.program(VS, FS)
            GLES30.glUseProgram(p)
            fun u(n: String) = GLES30.glGetUniformLocation(p, n)
            val uHead = u("uHead"); val uEye = u("uEye"); val uTan = u("uTan"); val uHalf = u("uHalf"); val uMode = u("uMode")
            val tex = IntArray(1)
            GLES30.glGenTextures(1, tex, 0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
            for ((k, v) in listOf(
                GLES30.GL_TEXTURE_MIN_FILTER to GLES30.GL_LINEAR, GLES30.GL_TEXTURE_MAG_FILTER to GLES30.GL_LINEAR,
                GLES30.GL_TEXTURE_WRAP_S to GLES30.GL_CLAMP_TO_EDGE, GLES30.GL_TEXTURE_WRAP_T to GLES30.GL_CLAMP_TO_EDGE,
            )) GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, k, v)
            GLES30.glViewport(0, 0, bw, bh)
            val head = FloatArray(9)
            val eye = FloatArray(3)
            val goal = FloatArray(target.size)
            val shown = FloatArray(target.size)
            val bytes = ByteBuffer.allocateDirect(cols * rows * 4)
            var last = System.nanoTime()
            while (running) {
                CinemaSpatial.frame(pacer.begin(), head, eye)
                val now = System.nanoTime()
                val k = 1f - exp(-(now - last) / 0.18e9).toFloat()
                last = now
                if (fresh) synchronized(target) { target.copyInto(goal); fresh = false }
                bytes.clear()
                for (i in 0 until cols * rows) {
                    for (c in 0..2) {
                        val j = i * 3 + c
                        shown[j] += k * (goal[j] - shown[j])
                        bytes.put((kotlin.math.sqrt(shown[j]) * 255f + 0.5f).toInt().coerceIn(0, 255).toByte())
                    }
                    bytes.put(-1)
                }
                bytes.position(0)
                GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, cols, rows, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, bytes)

                val tx = tan(Math.toRadians(Prefs.hfovDeg / 2.0)).toFloat()
                val half = SpatialRenderer.DISTANCE * tan(Math.toRadians(Prefs.cinemaDeg / 2.0)).toFloat()
                GLES30.glUniformMatrix3fv(uHead, 1, true, head, 0) // per righe
                GLES30.glUniform3f(uEye, eye[0], eye[1], eye[2])
                GLES30.glUniform2f(uTan, tx, tx * height / width)
                GLES30.glUniform2f(uHalf, half, half * height / width)
                GLES30.glUniform1i(uMode, Prefs.ambient)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
                if (!together()) break
            }
        } catch (t: Throwable) {
            status = "errore: ${t.message}"
            Log.w("RayNeoDesk", "ambiente", t)
        } finally {
            close()
        }
    }

    /** La stanza 3D: il video, sopra, sta esattamente dove qui c'è lo schermo. */
    private fun lounge() {
        val scene = RoomScene(Prefs.app!!)
        val boost = FrameBoost(Prefs.app!!, hz)
        try {
            val head = FloatArray(9); val eye = FloatArray(3)
            val view = FloatArray(16); val proj = FloatArray(16); val mvp = FloatArray(16)
            val shown = FloatArray(target.size); val goal = FloatArray(target.size)
            val bytes = ByteBuffer.allocateDirect(cols * rows * 4)
            val aspect = width.toFloat() / height
            var last = System.nanoTime()
            while (running) {
                CinemaSpatial.frame(pacer.begin(), head, eye)
                boost.begin()
                val now = System.nanoTime()
                val k = 1f - exp(-(now - last) / 0.09e9).toFloat()
                last = now
                if (fresh) synchronized(target) { target.copyInto(goal); fresh = false }
                bytes.clear()
                for (y in rows - 1 downTo 0) for (x in 0 until cols) { // per la scheda grafica la prima riga è in basso
                    for (c in 0..2) {
                        val j = (y * cols + x) * 3 + c
                        shown[j] += k * (goal[j] - shown[j])
                        bytes.put((kotlin.math.sqrt(shown[j]) * 255f + 0.5f).toInt().coerceIn(0, 255).toByte())
                    }
                    bytes.put(-1)
                }
                bytes.position(0)
                scene.watch(bytes, cols, rows)
                if (scene.begin(bw, bh)) {
                    com.rayneodex.math.Mat3.toView(head, view, eye)
                    val tall = Math.toDegrees(2 * kotlin.math.atan(tan(Math.toRadians(Prefs.hfovDeg / 2.0)) / aspect)).toFloat()
                    android.opengl.Matrix.perspectiveM(proj, 0, tall, aspect, 0.05f, 50f)
                    android.opengl.Matrix.multiplyMM(mvp, 0, proj, 0, view, 0)
                    GLES30.glViewport(0, 0, bw, bh)
                    scene.videoFirst(mvp, Prefs.cinemaDeg, aspect)
                    scene.room(mvp, eye, Prefs.cinemaDeg, aspect, 0f)
                    scene.things(mvp)
                    com.rayneodex.hands.HandInput.roaming()?.let { if (it[3] == 0f) scene.dot(mvp, it) }
                    scene.end()
                } else {
                    GLES30.glClearColor(0f, 0f, 0f, 1f)
                    GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
                }
                boost.end(true)
                if (!together()) break
            }
        } finally { scene.stop(); boost.close() }
    }

    private fun black() {
        val head = FloatArray(9)
        val eye = FloatArray(3)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        while (running) {
            CinemaSpatial.frame(pacer.begin(), head, eye)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            if (!together()) break
        }
    }

    /** Stanza e video nello stesso fotogramma: si aspetta che la stanza sia disegnata davvero, poi partono uno dietro l'altra. */
    private fun together(): Boolean {
        GLES30.glFinish()
        CinemaSpatial.send()
        return EGL14.eglSwapBuffers(dpy, win)
    }

    private fun open() {
        dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val ver = IntArray(2)
        check(EGL14.eglInitialize(dpy, ver, 0, ver, 1)) { "eglInitialize" }
        val cfg = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        val want = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, 0x40, EGL14.EGL_NONE, // OpenGL ES 3
        )
        check(EGL14.eglChooseConfig(dpy, want, 0, cfg, 0, 1, n, 0) && n[0] > 0) { "eglChooseConfig" }
        ctx = EGL14.eglCreateContext(dpy, cfg[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        win = EGL14.eglCreateWindowSurface(dpy, cfg[0], surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(dpy, win, win, ctx)) { "eglMakeCurrent" }
    }

    /** Senza eglTerminate: il display EGL è lo stesso del renderer 3DoF. */
    private fun close() {
        if (dpy == EGL14.EGL_NO_DISPLAY) return
        EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (win != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, win)
        if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dpy, ctx)
        EGL14.eglReleaseThread()
    }

    companion object {
        val LABELS = listOf("spento", "luce", "sala con riflesso", "stelle", "salotto 3D")
        @Volatile var status = "spento"
            private set

        private const val VS = """#version 300 es
out vec2 vN;
void main() {
    vec2 p = vec2(gl_VertexID == 1 ? 3.0 : -1.0, gl_VertexID == 2 ? 3.0 : -1.0);
    vN = p;
    gl_Position = vec4(p, 0.0, 1.0);
}"""

        private const val FS = """#version 300 es
precision highp float;
uniform mat3 uHead;
uniform vec3 uEye;
uniform vec2 uTan;
uniform vec2 uHalf;
uniform int uMode;
uniform sampler2D uTexture;
in vec2 vN;
out vec4 fragColor;
const float D = 2.0;
const float FLOOR = -0.62;

float hash(vec3 p) { p = fract(p * 0.3183099 + 0.1); p *= 17.0; return fract(p.x * p.y * p.z * (p.x + p.y + p.z)); }

vec3 light(vec2 p) {
    vec2 uv = clamp(p / uHalf, -1.0, 1.0) * 0.5 + 0.5;
    vec3 c = texture(uTexture, vec2(uv.x, 1.0 - uv.y)).rgb;
    return c * c;
}

// luce sulla parete dello schermo, nel punto p
vec3 glow(vec2 p) {
    float d = length(max(abs(p) - uHalf, 0.0));
    return light(p) * (0.40 * exp(-d * 5.0) + 0.12 * exp(-d * 1.4));
}

void main() {
    vec3 dir = uHead * vec3(vN * uTan, -1.0);
    vec3 col = vec3(0.0);
    float tw = dir.z < -1e-3 ? (-D - uEye.z) / dir.z : 1e6;
    float tf = dir.y < -1e-3 ? (FLOOR - uEye.y) / dir.y : 1e6;
    if (uMode == 2 && tf < tw) {
        vec3 f = uEye + dir * tf;
        float t = (-D - f.z) / min(dir.z, -1e-3);
        vec3 r = f + vec3(dir.x, -dir.y, dir.z) * t;
        float d = length(max(abs(r.xy) - uHalf, 0.0));
        float fade = exp(-max(t * length(dir), 0.0) * 0.35);
        col = light(r.xy) * (0.22 * exp(-d * 3.0) + 0.05 * exp(-d * 0.8)) * fade + vec3(0.0012, 0.0014, 0.002);
    } else if (tw < 1e5) {
        vec2 p = (uEye + dir * tw).xy;
        col = glow(p);
        if (uMode == 2) col += vec3(0.0010, 0.0012, 0.0018);
    }
    if (uMode == 3) {
        vec3 q = normalize(dir) * 90.0;
        vec3 cell = floor(q);
        float h = hash(cell);
        if (h > 0.985) {
            float r = length(q - cell - 0.5);
            col += vec3(0.75, 0.85, 1.0) * smoothstep(0.32, 0.0, r) * (h - 0.985) * 30.0;
        }
    }
    vec3 s = sqrt(col);
    // un po' di rumore, altrimenti nel buio si vedono le bande
    s += (hash(vec3(gl_FragCoord.xy, 1.7)) - 0.5) / 255.0;
    fragColor = vec4(s, 1.0);
}"""
    }
}
