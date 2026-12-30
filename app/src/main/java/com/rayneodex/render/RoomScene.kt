package com.rayneodex.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.SoundPool
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import android.util.Log
import com.rayneodex.Prefs
import com.rayneodex.hands.HandInput
import com.rayneodex.vr.RoomIntro
import com.rayneodex.vr.RoomMesh
import com.rayneodex.vr.Toys
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.tan

/**
 * La stanza attorno agli schermi (assets/stanza, creata da tools/stanza): luce già calcolata sul PC, riflessi e colori dello
 * schermo in diretta. La usano il desktop ([SpatialRenderer]) e il Cinema ([AmbientRoom]), ognuno col suo contesto OpenGL.
 * Tutto sul thread OpenGL di chi la crea; si disegna su un'immagine a parte con i bordi lisci (4 campioni) e profondità a 24 bit.
 */
class RoomScene(context: Context, /** Entra ed esce piano, solo sul desktop; nel Cinema (null) resta tutto subito. */ private val intro: RoomIntro? = null) {
    private class Files(val bin: ByteBuffer, val mesh: RoomMesh, val order: java.nio.ShortBuffer, val images: List<Bitmap>, val vert: String, val frag: String)

    private val app = context.applicationContext
    @Volatile private var files: Files? = null
    @Volatile private var failed = false
    private var stage = 0
    private var mesh: RoomMesh? = null
    private var toys: Toys? = null
    private var program = 0
    private val places = HashMap<String, Int>()
    private var vao = 0
    private val textures = IntArray(NAMES.size)
    private var lamp = 0f
    private var last = 0L

    private var fbo = 0
    private var bufW = 0
    private var bufH = 0
    private val buffers = IntArray(2)
    /** Formato dell'immagine: dev'essere identico a quello della finestra, o la copia con i bordi lisci viene rifiutata. */
    private var format = 0
    private var tries = 0

    private var image = 0
    private var imageW = SMALL_W
    private var imageFbo = 0
    private var zones = 0
    private var zonesFbo = 0
    private var shrink = 0
    private var average = 0
    private var frame = 0
    private val corners = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)).position(0) }

    private var sounds: SoundPool? = null
    private val soundIds = IntArray(6)

    private val scaled = FloatArray(16)
    private val pose = FloatArray(16)
    private val things = FloatArray(24)
    private val near = FloatArray(4)

    /** Pronta da mostrare; prima si resta sul nero. */
    val ready get() = stage > NAMES.size + 1

    /** Quanto manca, da mostrare a chi aspetta: 1 = pronta (o non arriverà). */
    val loaded: Float get() = if (failed || ready) 1f else if (files == null) 0.12f else 0.35f + 0.65f * stage / (NAMES.size + 2)

    init {
        if (intro != null) progress = 0f
        Thread({
            try {
                fun bytes(n: String) = app.assets.open("stanza/$n").use { it.readBytes() }
                val raw = bytes("stanza.bin")
                val bin = ByteBuffer.allocateDirect(raw.size).order(ByteOrder.LITTLE_ENDIAN).put(raw)
                val o = BitmapFactory.Options().apply { inScaled = false }
                val images = NAMES.map { n -> bytes("${n.second}.webp").let { BitmapFactory.decodeByteArray(it, 0, it.size, o) } }
                val m = RoomMesh.read(bin)
                val order = ByteBuffer.allocateDirect(m.indices * 2).order(ByteOrder.nativeOrder()).asShortBuffer().apply { put(m.nearFirst(bin)).position(0) }
                files = Files(bin, m, order, images, String(bytes("stanza.vert")), String(bytes("stanza.frag")))
            } catch (t: Throwable) {
                failed = true
                Log.w("RayNeoDesk", "stanza 3D non caricata", t)
            }
        }, "stanza").start()
        try {
            sounds = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build().also { p ->
                for (i in 0..5) soundIds[i] = app.assets.openFd("stanza/suono$i.wav").use { p.load(it, 1) }
            }
        } catch (t: Throwable) { Log.w("RayNeoDesk", "suoni della stanza", t) }
    }

    /** Un pezzo per fotogramma, così caricando non si perdono immagini. */
    private fun load() {
        val f = files ?: return
        when (stage) {
            0 -> {
                program = GlUtil.program(f.vert, f.frag)
                average = GlUtil.program(FLAT_VS, AVERAGE_FS)
                mesh = f.mesh
            }
            1 -> {
                val ids = IntArray(3)
                GLES30.glGenVertexArrays(1, ids, 0); vao = ids[0]
                GLES30.glBindVertexArray(vao)
                GLES30.glGenBuffers(2, ids, 1)
                val m = f.mesh
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[1])
                f.bin.position(m.data)
                GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, m.vertices * RoomMesh.STRIDE, f.bin, GLES30.GL_STATIC_DRAW)
                GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ids[2])
                GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, m.indices * 2, f.order, GLES30.GL_STATIC_DRAW)
                GLES30.glVertexAttribPointer(0, 4, GLES30.GL_SHORT, false, RoomMesh.STRIDE, 0)
                GLES30.glVertexAttribPointer(1, 3, GLES30.GL_BYTE, true, RoomMesh.STRIDE, 8)
                GLES30.glVertexAttribPointer(2, 2, GLES30.GL_UNSIGNED_SHORT, true, RoomMesh.STRIDE, 12)
                GLES30.glVertexAttribPointer(3, 2, GLES30.GL_SHORT, false, RoomMesh.STRIDE, 16)
                for (i in 0..3) GLES30.glEnableVertexAttribArray(i)
                GLES30.glBindVertexArray(0)
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
                toys = Toys(m.solids, m.shapes).also { t ->
                    t.onHit = { what, force -> sounds?.play(soundIds[what], if (what == Toys.BASKET) 0.5f else 0.15f + 0.6f * force, if (what == Toys.BASKET) 0.5f else 0.15f + 0.6f * force, 1, 0, 0.92f + 0.16f * Math.random().toFloat()) }
                    HandInput.toys = t
                }
            }
            in 2..NAMES.size + 1 -> {
                val i = stage - 2
                upload(i, f.images[i])
                f.images[i].recycle()
            }
        }
        stage++
        if (ready) { files = null; Log.i("RayNeoDesk", "stanza 3D pronta") }
    }

    private fun upload(i: Int, b: Bitmap) {
        val id = IntArray(1)
        GLES30.glGenTextures(1, id, 0)
        textures[i] = id[0]
        val layers = NAMES[i].second == "superfici"
        val mips = i > 1
        val target = if (layers) GLES30.GL_TEXTURE_2D_ARRAY else GLES30.GL_TEXTURE_2D
        GLES30.glBindTexture(target, id[0])
        if (layers) {
            val px = ByteBuffer.allocateDirect(b.width * b.height * 4)
            b.copyPixelsToBuffer(px)
            px.position(0)
            GLES30.glTexImage3D(target, 0, GLES30.GL_RGBA8, b.width, b.width, b.height / b.width, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, px)
            if (GLES30.glGetString(GLES30.GL_EXTENSIONS)?.contains("texture_filter_anisotropic") == true) GLES30.glTexParameterf(target, 0x84FE, 8f)
        } else GLUtils.texImage2D(target, 0, b, 0)
        if (mips) GLES30.glGenerateMipmap(target)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MIN_FILTER, if (mips) GLES30.GL_LINEAR_MIPMAP_LINEAR else GLES30.GL_LINEAR)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        // «attorno» fa il giro completo
        val wrap = if (layers || NAMES[i].second == "attorno") GLES30.GL_REPEAT else GLES30.GL_CLAMP_TO_EDGE
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_S, wrap)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_T, if (layers) GLES30.GL_REPEAT else GLES30.GL_CLAMP_TO_EDGE)
    }

    private fun u(n: String) = places.getOrPut(n) { GLES30.glGetUniformLocation(program, n) }

    // ------------------------------------------------------------------ cosa c'è sullo schermo

    private fun target(w: Int, h: Int, mips: Boolean): Pair<Int, Int> {
        val t = IntArray(1)
        val f = IntArray(1)
        GLES30.glGenTextures(1, t, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t[0])
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, if (mips) GLES30.GL_LINEAR_MIPMAP_LINEAR else GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glGenFramebuffers(1, f, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, f[0])
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, t[0], 0)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        return t[0] to f[0]
    }

    private fun quad() {
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, corners)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
    }

    /** Lo schermo del desktop, in piccolo: un fotogramma sì e uno no basta. */
    fun watch(texture: Int, matrix: FloatArray) {
        if (!ready || frame++ % 2 != 0) return
        if (image == 0) { val (t, f) = target(SMALL_W, SMALL_H, true); image = t; imageFbo = f; imageW = SMALL_W }
        if (shrink == 0) shrink = GlUtil.program(FLAT_VS, SHRINK_FS)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, imageFbo)
        GLES30.glViewport(0, 0, SMALL_W, SMALL_H)
        GLES30.glUseProgram(shrink)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(shrink, "uTex"), 1, false, matrix, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        quad()
        spread()
    }

    /** I colori del video del Cinema, letti dal servizio: per righe dall'alto, già in ordine RGBA. */
    fun watch(px: ByteBuffer, w: Int, h: Int) {
        if (!ready) return
        if (image == 0) { image = target(w, h, true).first; imageW = w }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, image)
        GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, px)
        spread()
    }

    private fun spread() {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, image)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        if (zones == 0) { val (t, f) = target(3, 1, false); zones = t; zonesFbo = f }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, zonesFbo)
        GLES30.glViewport(0, 0, 3, 1)
        GLES30.glUseProgram(average)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(average, "uLod"), if (imageW > 100) 4f else 2f)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, image)
        quad()
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    // ------------------------------------------------------------------ disegno

    /** Da qui a [end] si disegna, schermi compresi, sull'immagine con i bordi lisci. Falso = stanza non ancora pronta. */
    fun begin(w: Int, h: Int): Boolean {
        if (intro != null) progress = loaded
        if (failed) return false
        if (!ready) { load(); return false }
        if (w != bufW || h != bufH) {
            if (format == 0) {
                val a = IntArray(1)
                GLES30.glGetIntegerv(GLES30.GL_ALPHA_BITS, a, 0)
                format = if (a[0] > 0) GLES30.GL_RGBA8 else GLES30.GL_RGB8
            }
            if (fbo == 0) { val i = IntArray(1); GLES30.glGenFramebuffers(1, i, 0); fbo = i[0]; GLES30.glGenRenderbuffers(2, buffers, 0) }
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
            for ((i, kind) in listOf(format to GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_DEPTH24_STENCIL8 to GLES30.GL_DEPTH_STENCIL_ATTACHMENT).withIndex()) {
                GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, buffers[i])
                GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, 4, kind.first, w, h)
                GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, kind.second, GLES30.GL_RENDERBUFFER, buffers[i])
            }
            val s = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
            if (s != GLES30.GL_FRAMEBUFFER_COMPLETE) {
                Log.w("RayNeoDesk", "stanza 3D: immagine non valida ($s)")
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
                failed = true
                return false
            }
            bufW = w; bufH = h
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT or GLES30.GL_STENCIL_BUFFER_BIT)
        val now = System.nanoTime()
        val dt = ((now - last) / 1e9f).coerceIn(0f, 0.1f)
        last = now
        lamp += (LAMPS[Prefs.roomLight.coerceIn(0, 2)] - lamp) * (1 - exp(-dt / 0.5f))
        toys?.step(dt)
        return true
    }

    fun end() {
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, fbo)
        GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, 0)
        if (tries < 3) while (GLES30.glGetError() != GLES30.GL_NO_ERROR) Unit
        GLES30.glBlitFramebuffer(0, 0, bufW, bufH, 0, 0, bufW, bufH, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_NEAREST)
        if (tries < 3) {
            val e = GLES30.glGetError()
            if (e == GLES30.GL_NO_ERROR) tries = 3 else {
                Log.w("RayNeoDesk", "stanza 3D: copia rifiutata ($e, formato $format)")
                format = if (format == GLES30.GL_RGBA8) GLES30.GL_RGB8 else GLES30.GL_RGBA8
                bufW = 0
                if (++tries == 3) failed = true
            }
        }
        GLES30.glInvalidateFramebuffer(GLES30.GL_READ_FRAMEBUFFER, 2, intArrayOf(GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_DEPTH_STENCIL_ATTACHMENT), 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    /**
     * Da chiamare prima di [room], per ogni occhio: gli schermi che si disegnano adesso segnano i loro punti, e lì dietro la stanza non si
     * calcola. Guardando lo schermo centrale è metà dell'immagine.
     */
    fun screensFirst() {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_ALWAYS)
        GLES30.glEnable(GLES30.GL_STENCIL_TEST)
        GLES30.glStencilFunc(GLES30.GL_ALWAYS, 1, 0xFF)
        GLES30.glStencilOp(GLES30.GL_KEEP, GLES30.GL_KEEP, GLES30.GL_REPLACE)
    }

    /** Tra [screensFirst] e [room]: vero = si disegna solo dove non c'è già uno schermo. */
    fun frame(on: Boolean) = GLES30.glStencilFunc(if (on) GLES30.GL_NOTEQUAL else GLES30.GL_ALWAYS, 1, 0xFF)

    private var hole = 0

    /**
     * Lo stesso per il Cinema, dove il video è uno strato sopra: nero dove di sicuro lo copre. Più stretto del video, perché quello è piatto e
     * girando la testa i suoi bordi si scostano di qualche decina di punti da quelli della stanza.
     */
    fun videoFirst(mvp: FloatArray, deg: Float, aspect: Float) {
        screensFirst()
        if (hole == 0) hole = GlUtil.program(STRIP_VS, HOLE_FS)
        val hw = 2f * tan(Math.toRadians(deg.coerceAtMost(120f) / 2.0)).toFloat() * HOLE
        GLES30.glUseProgram(hole)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(hole, "uMvp"), 1, false, mvp, 0)
        GLES30.glUniform4f(GLES30.glGetUniformLocation(hole, "uAt"), hw, 0f, hw / aspect, 1f)
        quad()
    }

    /** Dopo [screensFirst] o [videoFirst]. [mvp] ed [eye] nelle unità degli schermi (a 2 unità dagli occhi); [deg] = larghezza dello schermo in gradi. */
    fun room(mvp: FloatArray, eye: FloatArray, deg: Float, aspect: Float, gamut: FloatArray?) {
        val m = mesh ?: return
        val hw = -Toys.SCREEN * tan(Math.toRadians(deg.coerceAtMost(120f) / 2.0)).toFloat()
        val hh = hw / aspect
        toys?.eye(eye[0] * Toys.UNIT, eye[1] * Toys.UNIT, eye[2] * Toys.UNIT)
        toys?.screen(hw, hh)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LESS)
        GLES30.glStencilFunc(GLES30.GL_EQUAL, 0, 0xFF)
        GLES30.glStencilOp(GLES30.GL_KEEP, GLES30.GL_KEEP, GLES30.GL_KEEP)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        use(mvp)
        GLES30.glUniform4fv(u("uMat"), m.materials.size / 4, m.materials, 0)
        for (i in NAMES.indices) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + i)
            GLES30.glBindTexture(if (NAMES[i].second == "superfici") GLES30.GL_TEXTURE_2D_ARRAY else GLES30.GL_TEXTURE_2D, textures[i])
            GLES30.glUniform1i(u(NAMES[i].first), i)
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + NAMES.size)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, image)
        GLES30.glUniform1i(u("uImage"), NAMES.size)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + NAMES.size + 1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, zones)
        GLES30.glUniform1i(u("uZones"), NAMES.size + 1)
        GLES30.glUniform1f(u("uImageW"), imageW.toFloat())
        GLES30.glUniform3f(u("uEye"), eye[0] * Toys.UNIT, eye[1] * Toys.UNIT, eye[2] * Toys.UNIT)
        GLES30.glUniform4f(u("uRect"), 0f, Toys.SCREEN, hw, hh)
        GLES30.glUniform4fv(u("uBlock"), 6, BLOCKS, 0)
        val light = lamp * (intro?.lamps ?: 1f)
        GLES30.glUniform1f(u("uLamp"), light)
        // al buio l'occhio si abitua: la stessa luce dello schermo sembra di più
        GLES30.glUniform1f(u("uBright"), 3f - light)
        GLES30.glUniform1f(u("uTime"), (System.nanoTime() / 1_000_000L % 3_600_000L) / 1000f)
        GLES30.glUniform1f(u("uWide"), if (gamut == null) 0f else 1f)
        if (gamut != null) GLES30.glUniformMatrix3fv(u("uGamut"), 1, false, gamut, 0)
        GLES30.glUniform2f(u("uTone"), com.rayneodex.Prefs.colorSat * 0.2f, com.rayneodex.Prefs.colorWarm * 0.08f)
        toys?.shadows(things, near)
        GLES30.glUniform4fv(u("uThing"), 6, things, 0)
        GLES30.glUniform4fv(u("uNear"), 1, near, 0)
        Matrix.setIdentityM(pose, 0)
        part(0, 0f)
        done()
        // gli schermi non si nascondono mai dietro ai mobili, ma la loro profondità resta: un oggetto lanciato ci passa davanti o dietro
        GLES30.glDepthFunc(GLES30.GL_ALWAYS)
        intro?.let { if (it.veil > 0f) veil(it.veil) }
        GLES30.glDisable(GLES30.GL_STENCIL_TEST)
    }

    private var plain = 0
    private var glow = 0

    /** Nero sopra alla stanza, attorno agli schermi, senza toccarne la profondità. */
    private fun veil(a: Float) {
        if (plain == 0) plain = GlUtil.program(FLAT_VS, VEIL_FS)
        GLES30.glUseProgram(plain)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(plain, "uAlpha"), a)
        GLES30.glDepthMask(false)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFuncSeparate(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA, GLES30.GL_ZERO, GLES30.GL_ONE)
        quad()
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDepthMask(true)
    }

    /** La striscia di luce sotto allo schermo centrale che si riempie mentre la stanza si carica, e sfuma quando affiora. */
    fun strip(mvp: FloatArray, aspect: Float) {
        val i = intro ?: return
        if (i.veil <= 0f || !i.loading) return
        if (glow == 0) glow = GlUtil.program(STRIP_VS, STRIP_FS)
        val hw = 2f * tan(Math.toRadians(i.deg.coerceAtMost(120f) / 2.0)).toFloat()
        GLES30.glUseProgram(glow)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(glow, "uMvp"), 1, false, mvp, 0)
        GLES30.glUniform4f(GLES30.glGetUniformLocation(glow, "uAt"), hw * i.line, -hw / aspect - 0.075f, 0.045f, i.veil)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFuncSeparate(GLES30.GL_ONE, GLES30.GL_ONE, GLES30.GL_ZERO, GLES30.GL_ONE)
        quad()
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    /** Gli oggetti, dopo gli schermi. */
    fun things(mvp: FloatArray) {
        if ((intro?.veil ?: 0f) > 0.5f) return
        val list = toys?.toys ?: return
        GLES30.glDepthFunc(GLES30.GL_LESS)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        use(mvp)
        for (o in list) {
            for (c in 0..2) { for (r in 0..2) pose[c * 4 + r] = o.rot[r * 3 + c]; pose[c * 4 + 3] = 0f; pose[12 + c] = o.pos[c] }
            pose[15] = 1f
            part(o.index + 1, o.glow)
        }
        done()
        GLES30.glDepthFunc(GLES30.GL_ALWAYS)
    }

    private var dots = 0

    /** Il puntatore in giro per la stanza (Cinema: lì le mani disegnate non ci sono). */
    fun dot(mvp: FloatArray, at: FloatArray) {
        if (dots == 0) dots = GlUtil.program(DOT_VS, DOT_FS)
        val d = at[2] / Toys.UNIT
        Matrix.setRotateM(pose, 0, -at[0], 0f, 1f, 0f)
        Matrix.rotateM(pose, 0, at[1], 1f, 0f, 0f)
        Matrix.multiplyMM(scaled, 0, mvp, 0, pose, 0)
        GLES30.glUseProgram(dots)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(dots, "uMvp"), 1, false, scaled, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(dots, "uDist"), d)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        quad()
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun use(mvp: FloatArray) {
        GLES30.glUseProgram(program)
        GLES30.glBindVertexArray(vao)
        Matrix.scaleM(scaled, 0, mvp, 0, 1 / Toys.UNIT, 1 / Toys.UNIT, 1 / Toys.UNIT)
        GLES30.glUniformMatrix4fv(u("uMvp"), 1, false, scaled, 0)
    }

    private fun part(group: Int, glow: Float) {
        val g = mesh!!.groups[group]
        GLES30.glUniform1f(u("uUnit"), if (group == 0) 1f / 4000 else 1f / 200_000)
        GLES30.glUniform1f(u("uObject"), if (group == 0) 0f else 1f)
        GLES30.glUniform1f(u("uGlow"), glow)
        GLES30.glUniformMatrix4fv(u("uPose"), 1, false, pose, 0)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, g[1], GLES30.GL_UNSIGNED_SHORT, g[0] * 2)
    }

    /** Chi disegna dopo usa array in memoria e la prima unità. */
    private fun done() {
        GLES30.glBindVertexArray(0)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    /** Anche fuori dal thread OpenGL: le texture spariscono col contesto. */
    fun stop() {
        if (intro != null) progress = 1f
        if (HandInput.toys === toys) HandInput.toys = null
        sounds?.release()
        sounds = null
    }

    /** Stanza spenta ma contesto ancora vivo: si restituisce la memoria. Sul thread OpenGL. */
    fun free() {
        stop()
        GLES30.glDeleteTextures(textures.size, textures, 0)
        GLES30.glDeleteTextures(2, intArrayOf(image, zones), 0)
        GLES30.glDeleteFramebuffers(3, intArrayOf(fbo, imageFbo, zonesFbo), 0)
        GLES30.glDeleteRenderbuffers(2, buffers, 0)
        GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
        for (p in intArrayOf(program, shrink, average, dots, plain, glow, hole)) if (p != 0) GLES30.glDeleteProgram(p)
    }

    companion object {
        /** Quanto è pronta la stanza del desktop: la prima pagina ci accende la sua luce. */
        @Volatile var progress = 1f
            private set

        private const val SMALL_W = 256
        private const val SMALL_H = 144
        private val LAMPS = floatArrayOf(0.05f, 0.35f, 1f)
        /** Nome nello shader e file; dai terzi in poi servono le mipmap. */
        private val NAMES = listOf("uLuce" to "luce", "uSchermo" to "schermo", "uAttorno" to "attorno", "uFuori" to "fuori", "uOggetti" to "oggetti", "uTrame" to "superfici")
        /** Tavolino, mobile e penisola del divano: fermano i riflessi dello schermo (minimo, massimo). */
        private val BLOCKS = listOf(floatArrayOf(0f, .405f, -1.3f, 1.35f, .045f, .66f), floatArrayOf(0f, .36f, -3.63f, 3.1f, .27f, .42f), floatArrayOf(.95f, .26f, -.74f, .9f, .37f, .76f))
            .flatMap { (x, y, z, w, h, d) -> listOf(x - w / 2, y - 1.15f - h / 2, z - d / 2, 0f, x + w / 2, y - 1.15f + h / 2, z + d / 2, 0f) }.toFloatArray()
        private operator fun FloatArray.component6() = this[5]

        private const val FLAT_VS = """#version 300 es
layout(location = 0) in vec2 aPos;
out vec2 vUv;
void main() { vUv = aPos; gl_Position = vec4(aPos * 2.0 - 1.0, 0.0, 1.0); }"""

        private const val VEIL_FS = """#version 300 es
precision mediump float;
uniform float uAlpha;
out vec4 fragColor;
void main() { fragColor = vec4(0.0, 0.0, 0.0, uAlpha); }"""

        /** uAt: metà larghezza, altezza, metà spessore, forza. A 2 unità dagli occhi come gli schermi. */
        private const val STRIP_VS = """#version 300 es
uniform mat4 uMvp;
uniform vec4 uAt;
layout(location = 0) in vec2 aPos;
out vec2 vUv;
void main() { vUv = aPos * 2.0 - 1.0; gl_Position = uMvp * vec4(vUv.x * uAt.x, uAt.y + vUv.y * uAt.z, -2.0, 1.0); }"""

        private const val STRIP_FS = """#version 300 es
precision highp float; // come nel vertex: uAt è in tutti e due
uniform vec4 uAt;
in vec2 vUv;
out vec4 fragColor;
void main() {
    float d = abs(vUv.y), g = pow(1.0 - d, 3.0) * 0.55 + smoothstep(0.16, 0.04, d);
    fragColor = vec4(vec3(1.0, 0.66, 0.30) * g * uAt.w * (1.0 - smoothstep(0.9, 1.0, abs(vUv.x))), 1.0);
}"""

        /** Quanta parte del video è di sicuro coperta, vedi [videoFirst]. */
        private const val HOLE = 0.9f
        private const val HOLE_FS = """#version 300 es
precision mediump float;
out vec4 fragColor;
void main() { fragColor = vec4(0.0, 0.0, 0.0, 1.0); }"""

        private const val DOT_VS = """#version 300 es
uniform mat4 uMvp;
uniform float uDist;
layout(location = 0) in vec2 aPos;
out vec2 vUv;
void main() { vUv = aPos * 2.0 - 1.0; gl_Position = uMvp * vec4(vUv * uDist * 0.0055, -uDist, 1.0); }"""

        private const val DOT_FS = """#version 300 es
precision mediump float;
in vec2 vUv;
out vec4 fragColor;
void main() { float d = length(vUv); if (d > 1.0) discard; fragColor = vec4(vec3(d < 0.62 ? 1.0 : 0.05), 0.95); }"""

        private const val SHRINK_FS = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
uniform samplerExternalOES uTexture;
uniform mat4 uTex;
in vec2 vUv;
out vec4 fragColor;
void main() {
    vec2 uv = (uTex * vec4(vUv, 0.0, 1.0)).xy, dx = dFdx(uv) * 0.25, dy = dFdy(uv) * 0.25;
    fragColor = vec4(0.25 * (texture(uTexture, uv + dx + dy) + texture(uTexture, uv - dx - dy) + texture(uTexture, uv + dx - dy) + texture(uTexture, uv - dx + dy)).rgb, 1.0);
}"""

        private const val AVERAGE_FS = """#version 300 es
precision highp float;
uniform sampler2D uTexture;
uniform float uLod;
in vec2 vUv;
out vec4 fragColor;
void main() {
    float left = floor(gl_FragCoord.x) / 3.0;
    vec3 sum = vec3(0.0);
    for (int y = 0; y < 6; y++) for (int x = 0; x < 4; x++) sum += pow(textureLod(uTexture, vec2(left + (float(x) + 0.5) / 12.0, (float(y) + 0.5) / 6.0), uLod).rgb, vec3(2.2));
    fragColor = vec4(sqrt(sum / 24.0), 1.0);
}"""
    }
}
