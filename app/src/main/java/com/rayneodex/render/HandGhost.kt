package com.rayneodex.render

import android.opengl.GLES30
import com.rayneodex.Prefs
import com.rayneodex.hands.HandInput
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.exp

/**
 * Le mani disegnate negli occhiali, come sul Quest: sagoma trasparente col bordo chiaro, che chiude e piega le dita come quelle
 * vere. Pollice e indice stanno sul puntatore, così si vede dove si sta per pizzicare. Al posto vero no: col puntatore a mouse
 * la mano sta in basso, fuori dallo schermo, e attraverso gli occhiali si vede già quella vera. Tutto sul thread OpenGL.
 */
internal class HandGhost {
    class Ghost {
        var key = ""
        var shape: HandInput.Shape? = null
        val p = FloatArray(42)
        var alpha = 0f
        var pinch = 0f
    }

    /** La prima è quella del puntatore. */
    val ghosts = List(2) { Ghost() }
    private var program = 0
    private var uMvp = -1
    private var uP = -1
    private var uTint = -1
    private var uAlpha = -1
    private val buffer: FloatBuffer = ByteBuffer.allocateDirect(4 * 5 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    /** Una volta per fotogramma: fra un'immagine della camera e l'altra le dita scorrono. [k] = quanto avvicinarsi. */
    fun ease(dt: Float, k: Float) {
        val list = if (Prefs.showHands && HandInput.enabled && System.nanoTime() - HandInput.seenAt < 300_000_000L) HandInput.shapes else emptyList()
        for ((i, g) in ghosts.withIndex()) {
            val s = list.getOrNull(i)
            val fade = if (dt in 0f..0.2f) dt / 0.15f else 1f
            g.alpha = (g.alpha + if (s != null) fade else -fade).coerceIn(0f, 1f)
            if (s == null) continue
            val near = if (g.key == s.key && g.shape != null) k else 1f
            g.key = s.key
            g.shape = s
            for (j in 0 until 42) g.p[j] += near * (s.points[j] - g.p[j])
            g.pinch += ((if (s.pinched) 1f else 0f) - g.pinch) * (1f - exp(-dt.coerceIn(0f, 0.2f) / 0.05f))
        }
    }

    /** Centro ([x],[y],[z]) e verso destra ([rx],[rz]) del piano in cui sta il puntatore; [scale] = quanto vale un metro. */
    fun draw(g: Ghost, mvp: FloatArray, x: Float, y: Float, z: Float, rx: Float, rz: Float, scale: Float) {
        val s = g.shape ?: return
        if (g.alpha <= 0f) return
        if (program == 0) {
            program = GlUtil.program(VS, FS)
            uMvp = GLES30.glGetUniformLocation(program, "uMvp")
            uP = GLES30.glGetUniformLocation(program, "uP")
            uTint = GLES30.glGetUniformLocation(program, "uTint")
            uAlpha = GLES30.glGetUniformLocation(program, "uAlpha")
        }
        var x0 = 9f; var x1 = -9f; var y0 = 9f; var y1 = -9f
        for (i in 0 until 21) {
            x0 = minOf(x0, g.p[i * 2]); x1 = maxOf(x1, g.p[i * 2])
            y0 = minOf(y0, g.p[i * 2 + 1]); y1 = maxOf(y1, g.p[i * 2 + 1])
        }
        x0 -= EDGE; y0 -= EDGE; x1 += EDGE; y1 += EDGE
        buffer.position(0)
        for (i in 0 until 4) {
            val lx = if (i % 2 == 0) x0 else x1
            val ly = if (i < 2) y0 else y1
            buffer.put(x + rx * lx * scale); buffer.put(y + ly * scale); buffer.put(z + rz * lx * scale); buffer.put(lx); buffer.put(ly)
        }
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
        GLES30.glUniform2fv(uP, 21, g.p, 0)
        GLES30.glUniform1f(uAlpha, g.alpha)
        // chiara; azzurra pizzicando, verde scorrendo col polso, arancio mentre si tiene un gesto
        val to = if (s.scrolling) SCROLL else PINCH
        val a = if (s.scrolling) 1f else g.pinch
        val h = if (a > 0.5f) 0f else s.hold
        fun mix(i: Int) = (OPEN[i] + (to[i] - OPEN[i]) * a).let { it + (HOLD[i] - it) * h }
        GLES30.glUniform3f(uTint, mix(0), mix(1), mix(2))
        buffer.position(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 20, buffer)
        GLES30.glEnableVertexAttribArray(0)
        buffer.position(3)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 20, buffer)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    /** Il contesto OpenGL è nuovo. */
    fun forget() {
        program = 0
    }

    companion object {
        private const val EDGE = 0.022f
        private val OPEN = floatArrayOf(0.80f, 0.87f, 1f)
        private val PINCH = floatArrayOf(0.25f, 0.60f, 1f)
        private val SCROLL = floatArrayOf(0.30f, 0.92f, 0.60f)
        private val HOLD = floatArrayOf(1f, 0.70f, 0.25f)

        const val VS = """#version 300 es
uniform mat4 uMvp;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec2 aLocal;
out highp vec2 vLocal;
void main() {
    gl_Position = uMvp * vec4(aPos, 1.0);
    vLocal = aLocal;
}"""

        // Distanza dal contorno: un osso per volta, uniti morbidi. Misure in metri.
        const val FS = """#version 300 es
precision highp float;
uniform vec2 uP[21];
uniform vec3 uTint;
uniform float uAlpha;
in highp vec2 vLocal;
out vec4 fragColor;
const int N = 24;
const int A[24] = int[24](0,1,2,3, 0,5,6,7, 0,9,10,11, 0,13,14,15, 0,17,18,19, 5,9,13,1);
const int B[24] = int[24](1,2,3,4, 5,6,7,8, 9,10,11,12, 13,14,15,16, 17,18,19,20, 9,13,17,5);

float radius(int i) {
    if (i >= 20) return 0.0105;
    int k = i % 4;
    float thumb = i < 4 ? 0.0012 : (i >= 16 ? -0.0012 : 0.0);
    return (k == 0 ? 0.0125 : (k == 1 ? 0.0088 : (k == 2 ? 0.0078 : 0.0070))) + thumb;
}

void main() {
    float d = 1.0;
    for (int i = 0; i < N; i++) {
        vec2 a = uP[A[i]];
        vec2 ab = uP[B[i]] - a;
        vec2 ap = vLocal - a;
        float t = clamp(dot(ap, ab) / max(dot(ab, ab), 1e-8), 0.0, 1.0);
        float e = length(ap - ab * t) - radius(i);
        float h = max(0.004 - abs(d - e), 0.0) / 0.004;
        d = min(d, e) - h * h * 0.001;
    }
    float aa = max(fwidth(d), 1e-5);
    float inside = 1.0 - smoothstep(-aa, aa, d);
    float line = 1.0 - smoothstep(0.0011, 0.0011 + 2.0 * aa, abs(d + 0.0011));
    float glow = exp(d / 0.004);
    float alpha = max(inside * mix(0.20, 0.45, clamp(glow, 0.0, 1.0)), line * 0.9);
    if (alpha < 0.004) discard;
    fragColor = vec4(mix(uTint, vec3(1.0), line * 0.35), alpha * uAlpha);
}"""
    }
}
