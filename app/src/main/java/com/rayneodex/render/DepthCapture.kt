package com.rayneodex.render

import android.opengl.GLES11Ext
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Rimpicciolisce uno schermo a 256x256 sulla scheda grafica e lo legge senza fermare il disegno. Solo sul thread OpenGL. */
internal class DepthCapture {
    private val program = GlUtil.program(VS, FS)
    private val uTex = GLES30.glGetUniformLocation(program, "uTex")
    private val fbo = IntArray(1)
    private val tex = IntArray(1)
    private val pbo = IntArray(1)
    private val quad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)).position(0) }
    private var fence = 0L
    private var key: Any? = null

    init {
        GLES30.glGenTextures(1, tex, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA8, S, S)
        GLES30.glGenFramebuffers(1, fbo, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[0])
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tex[0], 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glGenBuffers(1, pbo, 0)
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, pbo[0])
        GLES30.glBufferData(GLES30.GL_PIXEL_PACK_BUFFER, S * S * 4, null, GLES30.GL_STREAM_READ)
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0)
    }

    val pending get() = fence != 0L

    fun start(of: Any, texture: Int, matrix: FloatArray) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[0])
        GLES30.glViewport(0, 0, S, S)
        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uTex, 1, false, matrix, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, quad)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, pbo[0])
        GLES30.glReadPixels(0, 0, S, S, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, 0)
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        fence = GLES30.glFenceSync(GLES30.GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
        key = of
    }

    /** I punti, se la scheda grafica ha finito: per righe dall'alto. */
    fun poll(): Pair<Any, ByteArray>? {
        val k = key ?: return null
        if (fence == 0L) return null
        val r = GLES30.glClientWaitSync(fence, 0, 0)
        if (r != GLES30.GL_ALREADY_SIGNALED && r != GLES30.GL_CONDITION_SATISFIED) return null
        GLES30.glDeleteSync(fence)
        fence = 0L
        key = null
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, pbo[0])
        val b = GLES30.glMapBufferRange(GLES30.GL_PIXEL_PACK_BUFFER, 0, S * S * 4, GLES30.GL_MAP_READ_BIT) as? ByteBuffer
        val out = b?.let { ByteArray(S * S * 4).also { a -> it.get(a) } }
        GLES30.glUnmapBuffer(GLES30.GL_PIXEL_PACK_BUFFER)
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0)
        return out?.let { k to it }
    }

    companion object {
        private const val S = DepthEngine.SIZE

        /** Texture della mappa per uno schermo; 0..255, prima riga = alto. Rosso = netta (video e giochi), verde = dolce (desktop). */
        fun upload(texture: Int, sharp: ByteArray, soft: ByteArray): Int {
            val both = ByteBuffer.allocateDirect(S * S * 2)
            for (i in 0 until S * S) both.put(sharp[i]).put(soft[i])
            both.position(0)
            var t = texture
            if (t == 0) {
                val id = IntArray(1)
                GLES30.glGenTextures(1, id, 0)
                t = id[0]
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t)
                GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RG8, S, S)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            }
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, S, S, GLES30.GL_RG, GLES30.GL_UNSIGNED_BYTE, both)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
            return t
        }

        private const val VS = """#version 300 es
layout(location = 0) in vec2 aPos;
uniform mat4 uTex;
out vec2 vUv;
void main() {
    gl_Position = vec4(aPos * 2.0 - 1.0, 0.0, 1.0);
    vUv = (uTex * vec4(aPos.x, 1.0 - aPos.y, 0.0, 1.0)).xy; // la prima riga letta è quella in alto
}"""

        private const val FS = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
uniform samplerExternalOES uTexture;
in vec2 vUv;
out vec4 fragColor;
void main() {
    vec2 dx = dFdx(vUv) * 0.25;
    vec2 dy = dFdy(vUv) * 0.25;
    fragColor = 0.25 * (texture(uTexture, vUv + dx + dy) + texture(uTexture, vUv - dx - dy)
        + texture(uTexture, vUv + dx - dy) + texture(uTexture, vUv - dx + dy));
}"""
    }
}
