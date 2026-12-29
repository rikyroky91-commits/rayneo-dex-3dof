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
 * vere. Stilizzate apposta ([HandShape]): seguendo i 21 punti alla lettera venivano ossute, e all'utente non piacevano. Pollice e indice stanno sul puntatore, così si vede dove si sta per pizzicare. Al posto vero no: col puntatore a mouse
 * la mano sta in basso, fuori dallo schermo, e attraverso gli occhiali si vede già quella vera. Tutto sul thread OpenGL.
 */
internal class HandGhost {
    class Ghost {
        var key = ""
        var shape: HandInput.Shape? = null
        val p = FloatArray(42)
        val glide = com.rayneodex.hands.Glide(42)
        var alpha = 0f
        var pinch = 0f
    }

    /** La prima è quella del puntatore. */
    val ghosts = List(2) { Ghost() }
    private var program = 0
    private var uMvp = -1
    private var uF = -1
    private var uPalm = -1
    private var uAxis = -1
    private val form = HandShape()
    private var uTint = -1
    private var uAlpha = -1
    private val buffer: FloatBuffer = ByteBuffer.allocateDirect(4 * 5 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    /** Una volta per fotogramma: fra un'immagine della camera e l'altra le dita scorrono. */
    fun ease(now: Long, dt: Float) {
        val list = if (Prefs.showHands && HandInput.enabled && System.nanoTime() - HandInput.seenAt < 300_000_000L) HandInput.shapes else emptyList()
        for ((i, g) in ghosts.withIndex()) {
            val s = list.getOrNull(i)
            val fade = if (dt in 0f..0.2f) dt / 0.15f else 1f
            g.alpha = (g.alpha + if (s != null) fade else -fade).coerceIn(0f, 1f)
            if (s == null) continue
            if (g.key != s.key) g.glide.reset()
            g.key = s.key
            g.shape = s
            g.glide.push(s.t, s.born, s.points)
            if (!g.glide.at(now, g.p)) s.points.copyInto(g.p)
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
            uF = GLES30.glGetUniformLocation(program, "uF")
            uPalm = GLES30.glGetUniformLocation(program, "uPalm")
            uAxis = GLES30.glGetUniformLocation(program, "uAxis")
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
        form.set(g.p)
        GLES30.glUniform3fv(uF, 40, form.fingers, 0)
        GLES30.glUniform2fv(uPalm, 8, form.palm, 0)
        GLES30.glUniform4fv(uAxis, 1, form.axis, 0)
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
        private const val EDGE = 0.028f
        private val OPEN = floatArrayOf(0.62f, 0.76f, 1f)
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

        // Un contorno solo per tutta la mano: palmo arrotondato, dita affusolate che si uniscono morbide. Misure in metri.
        const val FS = """#version 300 es
precision highp float;
uniform vec3 uF[40]; // 5 dita, 8 punti ciascuno: x, y, raggio
uniform vec2 uPalm[8];
uniform vec4 uAxis; // polso, e verso le nocche diviso per la lunghezza al quadrato
uniform vec3 uTint;
uniform float uAlpha;
in highp vec2 vLocal;
out vec4 fragColor;

float join(float a, float b, float k) {
    float h = max(k - abs(a - b), 0.0) / k;
    return min(a, b) - h * h * k * 0.25;
}

float palm(vec2 p) {
    float d = dot(p - uPalm[0], p - uPalm[0]);
    float s = 1.0;
    for (int i = 0, j = 7; i < 8; j = i, i++) {
        vec2 e = uPalm[j] - uPalm[i];
        vec2 w = p - uPalm[i];
        vec2 b = w - e * clamp(dot(w, e) / max(dot(e, e), 1e-9), 0.0, 1.0);
        d = min(d, dot(b, b));
        bvec3 c = bvec3(p.y >= uPalm[i].y, p.y < uPalm[j].y, e.x * w.y > e.y * w.x);
        if (all(c) || all(not(c))) s = -s;
    }
    return s * sqrt(d) - 0.0085;
}

void main() {
    float base = palm(vLocal);
    float d = base;
    float inner = 0.0;
    float aa = max(fwidth(vLocal.x) + fwidth(vLocal.y), 1e-5) * 0.7;
    for (int f = 0; f < 5; f++) {
        float e = 1.0;
        float along = 0.0;
        for (int i = 0; i < 7; i++) {
            vec3 a = uF[f * 8 + i];
            vec3 b = uF[f * 8 + i + 1];
            vec2 ab = b.xy - a.xy;
            vec2 ap = vLocal - a.xy;
            float t = clamp(dot(ap, ab) / max(dot(ab, ab), 1e-9), 0.0, 1.0);
            float q = length(ap - ab * t) - mix(a.z, b.z, t);
            if (q < e) { e = q; along = float(i) + t; }
        }
        // dito piegato davanti al palmo: il suo bordo si vede, ma più leggero
        inner = max(inner, (1.0 - smoothstep(0.0004, 0.0004 + 1.6 * aa, abs(e + 0.0006))) * smoothstep(2.6, 4.6, along) * smoothstep(0.0, 0.004, -base));
        d = min(d, join(base, e, 0.014));
    }
    float body = 1.0 - smoothstep(-aa, aa, d);
    float line = 1.0 - smoothstep(0.00045, 0.00045 + 1.6 * aa, abs(d + 0.0006));
    float rim = exp(min(d, 0.0) / 0.0045);
    float halo = exp(-max(d, 0.0) / 0.0022) * (1.0 - body) * 0.22;
    float up = dot(vLocal - uAxis.xy, uAxis.zw);
    float cuff = smoothstep(-0.12, 0.42, up); // il polso sfuma nel niente
    float alpha = max(max(body * mix(0.10, 0.42, rim), halo), max(line * 0.95, inner * body * 0.42)) * cuff * uAlpha;
    if (alpha < 0.004) discard;
    fragColor = vec4(mix(uTint, vec3(1.0), max(line, inner * 0.6) * 0.55), alpha);
}"""
    }
}
