package com.rayneodex.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.view.Surface
import com.rayneodex.Prefs
import com.rayneodex.desktop.Cinema
import com.rayneodex.desktop.Cursor
import com.rayneodex.desktop.DesktopSession
import com.rayneodex.desktop.DesktopWindows
import com.rayneodex.desktop.GameLook
import com.rayneodex.desktop.HoloDesk
import com.rayneodex.desktop.PcControl
import com.rayneodex.desktop.Place
import com.rayneodex.hands.HandInput
import com.rayneodex.math.Mat3
import com.rayneodex.pose.EyePosition
import com.rayneodex.pose.PoseHub
import com.rayneodex.vr.RoomIntro
import com.rayneodex.vr.Toys
import com.rayneodex.vr.WebXr
import com.rayneodex.vr.XrLog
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
class SpatialRenderer(private val context: Context) : GLSurfaceView.Renderer {
    private var uPanelDepth = -1
    private var uPanelPop = -1
    private var uPanelSoft = -1
    private var uPanelDim = -1
    private var uPanelVivid = -1
    private var uPanelWide = -1
    private var uPanelTone = -1
    private var capture: DepthCapture? = null
    private var engine: DepthEngine? = null
    private var estimatedAt = 0L
    private var turn = 0
    private val surfaceLock = Any()

    private var panelProgram = 0
    private var cursorProgram = 0
    private var uPanelMvp = -1
    private var uPanelTex = -1
    private var uPanelTexture = -1
    private var uPanelTexels = -1
    private var uCursorMvp = -1

    /** Uno schermo virtuale disegnato nello spazio. */
    private class Panel(val screen: DesktopSession.Screen, val texture: Int) {
        val width = DesktopSession.px(DesktopSession.WIDTH)
        val height = DesktopSession.px(DesktopSession.HEIGHT)
        @Volatile var frameAvailable = false
        /** Ora dell'immagine, e una nuova da guardare per i siti XR. */
        var at = 0L
        var fresh = false
        val texMatrix = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
        val surfaceTexture = SurfaceTexture(texture).apply {
            setDefaultBufferSize(width, height)
            setOnFrameAvailableListener { frameAvailable = true }
        }
        val surface = Surface(surfaceTexture)
        /** Mappa di profondità, 0 = non ancora. */
        var depth = 0
        /** Immagine cambiata dall'ultima stima. */
        var changed = true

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
    private var pop = 0f
    /** Sul desktop la profondità è dolce: vedi [DepthMap.soften]. */
    private var soft = true
    private var uCursorGrab = -1
    private var uPanelGamut = -1
    /** Sul telefono, nell'anteprima, i colori sono già giusti. */
    private val gamut get() = if (refreshHz > 0f) HdrVeil.gamut else null
    private var room: RoomScene? = null
    private var meter: FrameMeter? = null
    private val gameStats = GameStats()
    private var gameStatsDisplay = -1
    private val intro = RoomIntro()
    private var introAt = 0L

    /** Frequenza degli occhiali; 0 = anteprima sul telefono, senza disegno ritardato. */
    @Volatile var refreshHz = 0f
    /** Il ritmo vero del momento, vedi [RateWatch]. */
    @Volatile var readHz: (() -> Float)? = null
    private var pacer: FramePacer? = null

    private var mesh: FloatBuffer? = null
    private var meshVertices = 0
    private var meshCurved = false
    private var meshPanelDeg = -1f
    private var panelWidth = 1f
    private var panelHeight = 1f
    private val targetBuffer: FloatBuffer =
        ByteBuffer.allocateDirect(4 * 5 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val cursorBuffer: FloatBuffer =
        ByteBuffer.allocateDirect(4 * 5 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        panelProgram = GlUtil.program(PANEL_VS, PANEL_FS)
        cursorProgram = GlUtil.program(CURSOR_VS, CURSOR_FS)
        stampProgram = 0
        targetProgram = 0 // contesto nuovo: quello di prima non vale più
        uPanelMvp = GLES30.glGetUniformLocation(panelProgram, "uMvp")
        uPanelTex = GLES30.glGetUniformLocation(panelProgram, "uTex")
        uPanelTexture = GLES30.glGetUniformLocation(panelProgram, "uTexture")
        uPanelTexels = GLES30.glGetUniformLocation(panelProgram, "uTexels")
        uPanelCrop = GLES30.glGetUniformLocation(panelProgram, "uCrop")
        uCursorGrab = GLES30.glGetUniformLocation(cursorProgram, "uGrab")
        holoProgram = 0
        holoTexture = 0
        hands.forget()
        // le reti delle mani hanno tanti thread: il disegno deve venire prima di loro
        if (refreshHz > 0f) try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY) } catch (_: Throwable) {}
        holoImage = null
        uCursorMvp = GLES30.glGetUniformLocation(cursorProgram, "uMvp")

        uPanelDepth = GLES30.glGetUniformLocation(panelProgram, "uDepth")
        uPanelDim = GLES30.glGetUniformLocation(panelProgram, "uDim")
        uPanelPop = GLES30.glGetUniformLocation(panelProgram, "uPop")
        uPanelSoft = GLES30.glGetUniformLocation(panelProgram, "uSoft")
        uPanelVivid = GLES30.glGetUniformLocation(panelProgram, "uVivid")
        uPanelWide = GLES30.glGetUniformLocation(panelProgram, "uWide")
        uPanelGamut = GLES30.glGetUniformLocation(panelProgram, "uGamut")
        uPanelTone = GLES30.glGetUniformLocation(panelProgram, "uTone")
        room?.stop()
        room = null
        meter = null
        capture = null // i vecchi oggetti OpenGL sono spariti col contesto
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
                if (p.depth != 0) GLES30.glDeleteTextures(1, intArrayOf(p.depth), 0)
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
        pacer = if (hz > 0f) FramePacer(readHz ?: { hz }).also { it.surfaceChanged() } else null
        stereo = Stereo.isSideBySide(width, height)
        val eyeWidth = if (stereo) width / 2 else width
        aspect = if (height > 0) eyeWidth.toFloat() / height else 16f / 9f
    }

    override fun onDrawFrame(gl: GL10?) {
        syncPanels()
        // si aspetta qui: anche le immagini dei desktop saranno le più recenti
        val present = pacer?.begin() ?: 0L
        val list: List<Panel>
        val inPlaceId = if (Cinema.inPlace) Cinema.displayId else -1
        val gameDisplayId = when {
            inPlaceId >= 0 -> inPlaceId
            PcControl.gaming || GameLook.active -> DesktopSession.active.displayId
            else -> -1
        }
        val frameTickNs = System.nanoTime()
        if (gameDisplayId != gameStatsDisplay) {
            gameStatsDisplay = gameDisplayId
            gameStats.reset()
        }
        synchronized(surfaceLock) {
            if (released) return
            list = panels
            for (p in list) {
                // In modalità gioco aggiorniamo solo la texture dello schermo del gioco, lasciando fermi gli altri 4 display.
                if (gameDisplayId >= 0 && p.screen.displayId != gameDisplayId) continue
                if (!p.frameAvailable) continue
                p.frameAvailable = false
                p.changed = true
                try {
                    p.surfaceTexture.updateTexImage()
                    p.surfaceTexture.getTransformMatrix(p.texMatrix)
                    p.at = p.surfaceTexture.timestamp
                    p.fresh = true
                    if (gameDisplayId >= 0 && p.screen.displayId == gameDisplayId) {
                        gameStats.onFrame(frameTickNs)
                    }
                } catch (_: Throwable) {
                }
            }
        }
        if (gameDisplayId >= 0) gameStats.pollAndLog(context, frameTickNs)

        if (inPlaceId < 0) estimateDepth(list)
        // entrando si resta sul nero finché la stanza è pronta, uscendo la si tiene finché è sfumata ([RoomIntro])
        val xr = WebXr.view
        val site = if (xr == null) null else list.firstOrNull { it.screen.displayId == xr.displayId }
        val wantRoom = Prefs.vrRoom && refreshHz > 0f && site == null && inPlaceId < 0
        if (wantRoom && room == null) room = RoomScene(context, intro)
        val tick = System.nanoTime()
        intro.step(wantRoom, room?.loaded ?: 1f, Prefs.panelDeg, ((tick - introAt) / 1e9f).coerceIn(0f, 0.1f))
        introAt = tick
        val scene = room?.takeIf { intro.visible }
        if (scene == null) { room?.let { it.free(); room = null }; meter?.free(); meter = null }
        list.firstOrNull { it.screen === DesktopSession.active }?.let { scene?.watch(it.texture, it.texMatrix) }
        val inside = scene?.begin(viewWidth, viewHeight) == true
        if (inside) (meter ?: FrameMeter().also { meter = it }).begin()

        if (!inside) {
            GLES30.glClearColor(0f, 0f, 0f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        }

        ensureMesh()

        val hfov = Math.toRadians(Prefs.hfovDeg.toDouble())
        val vfovDeg = Math.toDegrees(2.0 * atan(tan(hfov / 2.0) / aspect)).toFloat()
        Matrix.perspectiveM(proj, 0, vfovDeg, aspect, 0.05f, 50f)
        // computeHead aggiunge Prefs.predictionMs: coi tempi veri quel valore resta solo come ritocco attorno a 35
        val now = if (present != 0L) present - MEASURED_AHEAD_NS else System.nanoTime()
        if (PoseHub.computeHead(now, head)) {
            EyePosition.compute(head, now, eye)
            Mat3.toView(head, view, eye)
        } else {
            Matrix.setIdentityM(view, 0)
            eye.fill(0f)
        }
        HandInput.onHead()
        com.rayneodex.hands.HeadPointer.onFrame(head)
        easeCursor(now)
        easeRoam(now)
        if (site != null && xr != null) {
            if (inside) { scene?.end(); meter?.end() }
            return drawSite(site, xr)
        }
        if (!stereo) {
            GLES30.glViewport(0, 0, viewWidth, viewHeight)
            Matrix.multiplyMM(mvp, 0, proj, 0, view, 0)
            drawScreens(list, 0, if (inside) scene else null)
            if (inside) { scene?.end(); meter?.end() }
            return
        }
        for (side in 0..1) {
            GLES30.glViewport(side * viewWidth / 2, 0, viewWidth / 2, viewHeight)
            view.copyInto(eyeView)
            proj.copyInto(eyeProj)
            Stereo.shift(eyeProj, eyeView, side, if (inside) Toys.UNIT else 1f)
            Matrix.multiplyMM(mvp, 0, eyeProj, 0, eyeView, 0)
            drawScreens(list, side, if (inside) scene else null)
        }
        if (inside) { scene?.end(); meter?.end() }
    }

    // ------------------------------------------------------------------ siti XR

    private val drawnHead = FloatArray(9)
    private val siteBuffer: FloatBuffer = ByteBuffer.allocateDirect(4 * 5 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private var stampProgram = 0
    private val stampTarget = IntArray(2)
    private val stampPixel: ByteBuffer = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
    private var stampTurn = 0

    /** L'immagine della pagina, stesa dove si guardava quando l'ha disegnata: girando la testa resta ferma nello spazio anche se arriva in ritardo. */
    private fun drawSite(p: Panel, v: WebXr.View) {
        if (p.fresh) {
            p.fresh = false
            if (!WebXr.log.settled || ++stampTurn % 15 == 0) readStamp(p, v)
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, viewWidth, viewHeight)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        if (!WebXr.log.pick(p.at, drawnHead)) head.copyInto(drawnHead)
        // solo la rotazione: di quanto si sposta ogni cosa muovendosi lo sa solo la pagina
        Matrix.setIdentityM(model, 0)
        for (c in 0..2) for (r in 0..2) model[c * 4 + r] = drawnHead[r * 3 + c]
        quad(siteBuffer, 0f, 0f, -1f, WebXr.tx, WebXr.ty)
        siteBuffer.position(0)
        for (i in 0 until 4) { siteBuffer.put(i * 5 + 3, (CURSOR_CORNERS[i * 2] + 1) / 2); siteBuffer.put(i * 5 + 4, (CURSOR_CORNERS[i * 2 + 1] + 1) / 2) }
        val sides = if (stereo) 2 else 1
        for (side in 0 until sides) {
            GLES30.glViewport(side * viewWidth / 2, 0, viewWidth / sides, viewHeight)
            view.copyInto(eyeView)
            proj.copyInto(eyeProj)
            if (stereo) Stereo.shift(eyeProj, eyeView, side)
            Matrix.multiplyMM(mvp, 0, eyeProj, 0, eyeView, 0)
            val still = view.copyOf().also { it[12] = 0f; it[13] = 0f; it[14] = 0f }
            Matrix.multiplyMM(panelMvp, 0, still, 0, model, 0)
            Matrix.multiplyMM(panelMvp, 0, eyeProj, 0, panelMvp.copyOf(), 0)
            val w = v.w / v.eyes
            crop[0] = v.u + w * (if (v.eyes == 2) side else 0); crop[1] = v.v; crop[2] = w; crop[3] = v.h
            pop = 0f
            soft = false
            drawPanel(p, false, siteBuffer, 4)
            drawHolo()
        }
    }

    /** Il numero scritto dalla pagina nell'angolo in basso a sinistra. */
    private fun readStamp(p: Panel, v: WebXr.View) {
        if (stampProgram == 0) {
            stampProgram = GlUtil.program(STAMP_VS, STAMP_FS)
            GLES30.glGenFramebuffers(1, stampTarget, 0)
            GLES30.glGenTextures(1, stampTarget, 1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, stampTarget[1])
            GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA8, 1, 1)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, stampTarget[0])
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, stampTarget[1], 0)
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, stampTarget[0])
        GLES30.glViewport(0, 0, 1, 1)
        GLES30.glUseProgram(stampProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p.texture)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(stampProgram, "uTexture"), 0)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(stampProgram, "uTex"), 1, false, p.texMatrix, 0)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(stampProgram, "uAt"), v.u + 6f / p.width, v.v + 6f / p.height)
        GLES30.glDrawArrays(GLES30.GL_POINTS, 0, 1)
        stampPixel.position(0)
        GLES30.glReadPixels(0, 0, 1, 1, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, stampPixel)
        val bits = XrLog.bits(stampPixel.get(0).toInt() and 255, stampPixel.get(1).toInt() and 255, stampPixel.get(2).toInt() and 255)
        if (bits >= 0) WebXr.log.seen(bits, p.at)
    }

    private fun wantsDepth(p: Panel): Boolean {
        if (!stereo || Prefs.depth3d == 0) return false
        val alone = DesktopWindows.isFullscreen(p.screen.displayId)
        // un video già in 3D non va convertito
        return if (alone) Prefs.video3d == Stereo.FLAT else Prefs.depthWhere == 0
    }

    /** Una stima alla volta: quasi sempre lo schermo che si sta usando, ogni tanto uno degli altri. */
    private fun estimateDepth(list: List<Panel>) {
        if (!stereo || Prefs.depth3d == 0 || WebXr.view != null) {
            engine?.stop()
            engine = null
            return
        }
        val e = engine ?: DepthEngine(context).also { engine = it }
        val c = capture ?: DepthCapture().also { capture = it }
        e.take()?.let { r -> list.firstOrNull { it === r.key }?.let { it.depth = DepthCapture.upload(it.depth, r.map, r.soft) } }
        c.poll()?.let { (key, px) -> e.submit(key, px) }
        val now = System.nanoTime()
        if (e.busy || c.pending || now - estimatedAt < e.intervalNs()) return
        val alone = DesktopWindows.isFullscreen(DesktopSession.active.displayId)
        val ready = list.filter { it.changed && wantsDepth(it) && (!alone || it.screen === DesktopSession.active) }
        if (ready.isEmpty()) return
        turn++
        val main = ready.firstOrNull { it.screen === DesktopSession.active }
        val p = if (main != null && turn % 4 != 0) main else ready[turn / 4 % ready.size]
        p.changed = false
        estimatedAt = now
        c.start(p, p.texture, p.texMatrix)
    }

    private fun drawScreens(list: List<Panel>, side: Int, scene: RoomScene?) {
        scene?.screensFirst()
        // gli schermi stanno attorno a quello centrale, ognuno rivolto verso gli occhi
        val stepX = Place.stepX(intro.deg)
        val stepY = Place.stepY(intro.deg, Prefs.curved, DesktopSession.WIDTH.toFloat() / DesktopSession.HEIGHT)
        val active = DesktopSession.active
        val inPlaceId = if (Cinema.inPlace) Cinema.displayId else -1
        val focusScreen = if (inPlaceId >= 0) list.firstOrNull { it.screen.displayId == inPlaceId }?.screen ?: active else active
        val alone = inPlaceId >= 0 || DesktopWindows.isFullscreen(active.displayId)
        fun turnTo(p: Panel) {
            // In «Cinema sul posto» o fullscreen singolo lo schermo del gioco viene portato al centro (0°, 0°),
            // così anche se il gioco era su uno schermo laterale (es. sinistra) ricentrando resta davanti agli occhi.
            if (alone && p.screen === focusScreen) {
                Matrix.setIdentityM(model, 0)
            } else {
                val place = p.screen.place
                Matrix.setRotateM(model, 0, -place.col * stepX, 0f, 1f, 0f)
                if (place.row != 0) Matrix.rotateM(model, 0, place.row * stepY, 1f, 0f, 0f)
            }
            Matrix.multiplyMM(panelMvp, 0, mvp, 0, model, 0)
        }
        for (p in list) {
            if (alone && p.screen !== focusScreen) continue
            turnTo(p)
            // un video 3D ha due immagini in una: ogni occhio vede la sua (senza 3D negli occhiali, solo la sinistra)
            Stereo.crop(if (alone) Prefs.video3d else Stereo.FLAT, side, crop)
            pop = if (p.depth != 0 && wantsDepth(p)) DepthMap.STRENGTH[Prefs.depth3d] * (if (side == 0) 0.5f else -0.5f) else 0f
            soft = !alone
            drawPanel(p)
            if (scene != null) {
                // la cornice: lo stesso schermo, nero, appena più grande e più indietro; si calcola solo il bordo che sporge
                Matrix.scaleM(panelMvp, 0, 1.0165f, 1.024f, 1.004f)
                pop = 0f
                scene.frame(true)
                drawPanel(p, true)
                scene.frame(false)
            }
        }
        scene?.room(mvp, eye, intro.deg, DesktopSession.WIDTH.toFloat() / DesktopSession.HEIGHT, gamut)
        // mani e puntatore dopo la stanza: possono sporgere dal bordo dello schermo
        for (p in list) {
            if (alone && p.screen !== focusScreen) continue
            turnTo(p)
            val hand = roam == null
            if (hand && !HoloDesk.takes && !HoloDesk.blocking) for ((i, g) in hands.ghosts.withIndex()) {
                val at = g.shape?.at
                if (i == 0 && p.screen === active) drawHand(g, easedX, easedY) else if (i > 0 && at?.screen === p.screen) drawHand(g, at.x, at.y)
            }
            if (hand && p.screen === active && !Cursor.hidden && !HoloDesk.takes && !HoloDesk.blocking) drawTarget()
            if (hand && p.screen === active && !Cursor.hidden && !HoloDesk.takes && !HoloDesk.blocking) drawCursor(easedX, easedY, grip)
            HandInput.second?.let { if (it.screen === p.screen && !HoloDesk.takes && !HoloDesk.blocking) drawCursor(it.x, it.y, if (it.pinched) 1f else 0f) }
        }
        if (scene != null) {
            scene.things(mvp)
            roam?.let { drawRoaming(it) }
        }
        room?.strip(mvp, DesktopSession.WIDTH.toFloat() / DesktopSession.HEIGHT)
        drawHolo()
    }

    /** Mano o puntatore fuori dagli schermi, in giro per la stanza: destra, alto (gradi), distanza (metri), 1 = tiene qualcosa. */
    private fun drawRoaming(r: FloatArray) {
        val d = r[2] / Toys.UNIT
        // direzione e distanza contano dagli occhi
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, eye[0], eye[1], eye[2])
        Matrix.rotateM(model, 0, -r[0], 0f, 1f, 0f)
        Matrix.rotateM(model, 0, r[1], 1f, 0f, 0f)
        Matrix.multiplyMM(panelMvp, 0, mvp, 0, model, 0)
        if (Prefs.showHands) hands.draw(hands.ghosts[0], panelMvp, 0f, if (r[3] > 0f) -0.02f else 0f, -d, 1f, 0f, HAND_SCALE * d / DISTANCE)
        if (r[3] > 0f) return
        quad(cursorBuffer, 0f, 0f, -d + 0.01f, d * 0.0049f, d * 0.0049f)
        drawDot(0f)
    }

    /** Ricostruisce la geometria se cambiano dimensione o curvatura. */
    private fun ensureMesh() {
        val curved = Prefs.curved
        val deg = intro.deg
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

    private fun drawPanel(p: Panel, frame: Boolean = false, shape: FloatBuffer? = mesh, points: Int = meshVertices) {
        val fb = shape ?: return
        GLES30.glUseProgram(panelProgram)
        GLES30.glUniformMatrix4fv(uPanelMvp, 1, false, panelMvp, 0)
        GLES30.glUniformMatrix4fv(uPanelTex, 1, false, p.texMatrix, 0)
        GLES30.glUniform4f(uPanelCrop, crop[0], crop[1], crop[2], crop[3])
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p.texture)
        GLES30.glUniform1i(uPanelTexture, 0)
        GLES30.glUniform1i(uPanelDepth, 1)
        GLES30.glUniform1f(uPanelPop, pop)
        GLES30.glUniform1f(uPanelSoft, if (soft) 1f else 0f)
        GLES30.glUniform1f(uPanelVivid, if (Prefs.colors == Prefs.COLORS_VIVID) 1f else 0f)
        val g = gamut
        GLES30.glUniform1f(uPanelWide, if (g == null) 0f else 1f)
        if (g != null) GLES30.glUniformMatrix3fv(uPanelGamut, 1, false, g, 0)
        GLES30.glUniform2f(uPanelTone, Prefs.colorSat * 0.2f, Prefs.colorWarm * 0.08f)
        GLES30.glUniform1f(uPanelDim, if (frame) 0f else if (HoloDesk.blocking) 0.5f else if (HoloDesk.modal && !HoloDesk.keyboard) 0.5f else 1f)
        if (pop != 0f) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, p.depth)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        }
        GLES30.glUniform2f(uPanelTexels, p.width.toFloat(), p.height.toFloat())
        fb.position(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 20, fb)
        GLES30.glEnableVertexAttribArray(0)
        fb.position(3)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 20, fb)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, points)
    }

    private var holoProgram = 0
    private var holoTexture = 0
    private var holoImage: Bitmap? = null
    private val holoBuffer: FloatBuffer = ByteBuffer.allocateDirect(4 * 5 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    /** L'Holo Desk, davanti a tutto; il suo puntatore sta nel suo piano. */
    private fun drawHolo() {
        if (!HoloDesk.shown) return
        val frame = HoloDesk.frame ?: return
        val image = frame.image
        if (holoProgram == 0) holoProgram = GlUtil.program(CURSOR_VS, HOLO_FS)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        if (holoTexture == 0 || holoImage !== image) {
            if (holoTexture == 0) {
                val id = IntArray(1)
                GLES30.glGenTextures(1, id, 0)
                holoTexture = id[0]
            }
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, holoTexture)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, image, 0)
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            holoImage = image
        }
        Matrix.setIdentityM(model, 0)
        HoloDesk.from.let { Matrix.translateM(model, 0, it[0], it[1], it[2]) }
        Matrix.rotateM(model, 0, -HoloDesk.yaw, 0f, 1f, 0f)
        if (frame.tilt != 0f) Matrix.rotateM(model, 0, frame.tilt, 1f, 0f, 0f)
        Matrix.multiplyMM(panelMvp, 0, mvp, 0, model, 0)
        val fade = HoloDesk.fade
        val hw = HoloDesk.DIST * tan(Math.toRadians(frame.deg / 2.0)).toFloat() * (0.93f + 0.07f * fade)
        val hh = hw * image.height / image.width
        quad(holoBuffer, 0f, 0f, -HoloDesk.DIST, hw, hh)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA) // le immagini di Android sono premoltiplicate
        GLES30.glUseProgram(holoProgram)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(holoProgram, "uMvp"), 1, false, panelMvp, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, holoTexture)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(holoProgram, "uTexture"), 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(holoProgram, "uFade"), fade)
        strip(holoBuffer)
        GLES30.glDisable(GLES30.GL_BLEND)
        if (!HoloDesk.takes) return
        val s = HoloDesk.DIST * 0.0049f
        val x = (HoloDesk.x / image.width * 2 - 1) * hw
        val y = (1 - HoloDesk.y / image.height * 2) * hh
        hands.draw(hands.ghosts[0], panelMvp, x, y, -HoloDesk.DIST + 0.005f, 1f, 0f, HAND_SCALE * HoloDesk.DIST / DISTANCE)
        quad(cursorBuffer, x, y, -HoloDesk.DIST + 0.01f, s, s)
        drawDot(0f)
    }

    private fun quad(b: FloatBuffer, x: Float, y: Float, z: Float, hw: Float, hh: Float) {
        b.position(0)
        for (i in 0 until 4) {
            val lx = CURSOR_CORNERS[i * 2]
            val ly = CURSOR_CORNERS[i * 2 + 1]
            b.put(x + lx * hw); b.put(y + ly * hh); b.put(z); b.put(lx); b.put(ly)
        }
    }

    private fun strip(b: FloatBuffer) {
        b.position(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 20, b)
        GLES30.glEnableVertexAttribArray(0)
        b.position(3)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 20, b)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun drawDot(grab: Float) {
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glUseProgram(cursorProgram)
        GLES30.glUniformMatrix4fv(uCursorMvp, 1, false, panelMvp, 0)
        GLES30.glUniform1f(uCursorGrab, grab)
        strip(cursorBuffer)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private var easedX = 0f
    private var easedY = 0f
    private var easedAt = 0L
    private val smooth = FloatArray(2)
    /** Il cerchio si stringe con le dita e diventa blu quando il pizzico vale. */
    private var grip = 0f
    private var easedOn: Any? = null

    /** Le mani arrivano meno spesso dei fotogrammi: fra una e l'altra il puntatore scorre invece di saltare. */
    private fun easeCursor(now: Long) {
        val dt = (now - easedAt) / 1e9f
        easedAt = now
        // portato dalla testa si muove già a ogni fotogramma: si ammorbidisce solo l'arrivo sulle icone
        val led = HandInput.headLed
        val k = if (!HandInput.enabled || easedOn !== DesktopSession.active || dt !in 0f..0.2f) 1f else 1f - kotlin.math.exp(-dt / (if (led && !HandInput.grabbing) 0.02f else HandInput.gapS.coerceIn(0.012f, 0.05f)))
        easedOn = DesktopSession.active
        grip += ((if (HandInput.enabled) HandInput.strength else 0f) - grip) * (if (dt in 0f..0.2f) 1f - kotlin.math.exp(-dt / 0.03f) else 1f)
        val t = if (HandInput.enabled) HandInput.target else null
        if (t != null && (lit?.same(t) != true)) { lit = t; glow = minOf(glow, 0.35f) }
        glow += ((if (t != null) 1f else 0f) - glow) * (if (dt in 0f..0.2f) 1f - kotlin.math.exp(-dt / 0.06f) else 1f)
        hands.ease(now, dt)
        if (HandInput.enabled) HandInput.drew()
        // con la mira a mano si passa per le letture vere, all'ora in cui sono state scattate
        if (k < 1f && !led && HandInput.trail.at(now, smooth)) { easedX = smooth[0]; easedY = smooth[1]; return }
        easedX += k * (Cursor.x - easedX)
        easedY += k * (Cursor.y - easedY)
    }

    // il riquadro che si sta per premere, e quanto è acceso
    private var lit: com.rayneodex.desktop.SnapTargets.Box? = null
    private var glow = 0f
    private var targetProgram = 0
    private var uTargetMvp = -1
    private var uTargetHalf = -1
    private var uTargetGlow = -1

    /** Bordo luminoso attorno al pulsante agganciato: si sa cosa si sta per cliccare prima di pizzicare. Le righe larghissime no. */
    private fun drawTarget() {
        val b = lit ?: return
        if (glow < 0.03f || b.r - b.l > 500f || DesktopSession.displayId < 0) return
        if (targetProgram == 0) {
            targetProgram = GlUtil.program(CURSOR_VS, TARGET_FS)
            uTargetMvp = GLES30.glGetUniformLocation(targetProgram, "uMvp")
            uTargetHalf = GLES30.glGetUniformLocation(targetProgram, "uHalf")
            uTargetGlow = GLES30.glGetUniformLocation(targetProgram, "uGlow")
        }
        val pad = 7f - 4f * grip // stringendo le dita si stringe anche lui
        targetBuffer.position(0)
        for (i in 0 until 4) {
            val lx = CURSOR_CORNERS[i * 2]
            val ly = CURSOR_CORNERS[i * 2 + 1]
            locate(if (lx < 0) b.l - pad else b.r + pad, if (ly < 0) b.b + pad else b.t - pad)
            targetBuffer.put(cx); targetBuffer.put(cy); targetBuffer.put(cz); targetBuffer.put(lx); targetBuffer.put(ly)
        }
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glUseProgram(targetProgram)
        GLES30.glUniformMatrix4fv(uTargetMvp, 1, false, panelMvp, 0)
        GLES30.glUniform2f(uTargetHalf, (b.r - b.l) / 2 + pad, (b.b - b.t) / 2 + pad)
        GLES30.glUniform2f(uTargetGlow, glow, grip)
        strip(targetBuffer)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private var roam: FloatArray? = null
    private var roamAt = 0L

    private fun easeRoam(now: Long) {
        val to = HandInput.roaming()
        val from = roam
        val dt = (now - roamAt) / 1e9f
        roamAt = now
        roam = if (to == null || from == null || dt !in 0f..0.2f) to
            else { val k = 1f - kotlin.math.exp(-dt / HandInput.gapS.coerceIn(0.012f, 0.05f)); FloatArray(4) { i -> if (i == 3) to[3] else from[i] + (to[i] - from[i]) * k } }
    }

    private val hands = HandGhost()
    // punto dello schermo nello spazio, e verso destra lì
    private var cx = 0f
    private var cy = 0f
    private var cz = 0f
    private var rx = 1f
    private var rz = 0f

    private fun locate(atX: Float, atY: Float) {
        val w = Cursor.width.coerceAtLeast(1f)
        val h = Cursor.height.coerceAtLeast(1f)
        val u = (atX / w).coerceIn(0f, 1f)
        val vTop = (atY / h).coerceIn(0f, 1f)
        cy = panelHeight / 2f - vTop * panelHeight
        if (Prefs.curved) {
            val theta = Math.toRadians(intro.deg.toDouble()).toFloat()
            val a = (u - 0.5f) * theta
            val r = DISTANCE - 0.01f
            cx = r * sin(a); cz = -r * cos(a)
            rx = cos(a); rz = sin(a)
        } else {
            cx = (u - 0.5f) * panelWidth; cz = -DISTANCE + 0.01f
            rx = 1f; rz = 0f
        }
    }

    private fun drawHand(g: HandGhost.Ghost, x: Float, y: Float) {
        if (DesktopSession.displayId < 0) return
        locate(x, y)
        hands.draw(g, panelMvp, cx, cy, cz, rx, rz, HAND_SCALE)
    }

    private fun drawCursor(atX: Float, atY: Float, grab: Float) {
        if (DesktopSession.displayId < 0) return
        locate(atX, atY)
        val s = panelWidth * 0.007f
        cursorBuffer.position(0)
        for (i in 0 until 4) {
            val lx = CURSOR_CORNERS[i * 2]
            val ly = CURSOR_CORNERS[i * 2 + 1]
            cursorBuffer.put(cx + rx * lx * s)
            cursorBuffer.put(cy + ly * s)
            cursorBuffer.put(cz + rz * lx * s)
            cursorBuffer.put(lx)
            cursorBuffer.put(ly)
        }
        drawDot(grab)
    }

    /** Idempotente e sicuro rispetto al thread OpenGL. */
    fun release() {
        synchronized(surfaceLock) {
            released = true
            engine?.stop()
            engine = null
            room?.stop()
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
        /** Una mano di 18 cm occupa circa 8 gradi: si leggono le dita senza coprire la finestra. */
        private const val HAND_SCALE = 1.5f
        internal const val MEASURED_AHEAD_NS = 35_000_000L
        /** Gli occhiali sono in 3D (3840x1080). */
        @Volatile var stereo = false
            private set
        private val CURSOR_CORNERS = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)

        private const val PANEL_VS = """#version 300 es
uniform mat4 uMvp;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec2 aUv;
out vec2 vUv;
void main() {
    gl_Position = uMvp * vec4(aPos, 1.0);
    vUv = aUv;
}"""

        private const val PANEL_FS = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
uniform samplerExternalOES uTexture;
uniform vec2 uTexels; // misure dell'immagine
uniform mat4 uTex;
uniform vec4 uCrop;
uniform highp sampler2D uDepth;
uniform float uPop;
uniform float uSoft; // 1 = profondità dolce, sul desktop
uniform float uDim; // dietro all'Holo Desk gli schermi si abbassano
uniform float uVivid;
uniform float uWide;
uniform mat3 uGamut; // dai colori del telefono a quelli del pannello, in luce lineare: grigi e bianco non cambiano ([Gamut])
uniform vec2 uTone; // ritocco a occhio: saturazione, tinta calda
in vec2 vUv;
out vec4 fragColor;

// 3D dal 2D: di quanto si sposta il punto p per questo occhio. Il piano dello schermo passa a 0.55: il più della scena
// sta appena dietro, come da una finestra, e solo il primo piano viene avanti. Ai lati si annulla, per non bucare il bordo.
float pop(vec2 p) {
    float edge = mix(0.04, 0.2, uSoft);
    float side = smoothstep(0.0, edge, p.x) * (1.0 - smoothstep(1.0 - edge, 1.0, p.x));
    vec2 d = texture(uDepth, vec2(p.x, 1.0 - p.y)).rg;
    return (mix(d.r, d.g, uSoft) - 0.55) * abs(uPop) * 2.0 * side;
}

// il punto dell'immagine che cade in p: si cerca dal più vicino al più lontano, così il primo piano copre lo sfondo
vec2 source(vec2 p) {
    float dir = sign(uPop);
    float top = 0.45 * abs(uPop) * 2.0;
    float stepSize = abs(uPop) * 2.0 / 8.0;
    float t = top;
    float before = top;
    float gap = 0.0;
    for (int i = 0; i <= 8; i++) {
        float d = pop(vec2(p.x - dir * t, p.y));
        if (d >= t) {
            float over = d - t;
            t = i == 0 ? t : mix(t, before, over / max(over + gap, 1e-6));
            break;
        }
        gap = t - d;
        before = t;
        t -= stepSize;
    }
    return vec2(clamp(p.x - dir * t, 0.0, 1.0), p.y);
}

// colori vivaci: più contrasto a metà scala e più saturazione dove ce n'è poca; grigi, bianco e nero restano tali
vec3 tone(vec3 c) {
    if (uTone == vec2(0.0)) return c;
    float grey = dot(c, vec3(0.2126, 0.7152, 0.0722));
    vec3 w = vec3(1.0 + uTone.y, 1.0, 1.0 - uTone.y);
    return clamp(mix(vec3(grey), c, 1.0 + uTone.x), 0.0, 1.0) * w / max(w.r, w.b);
}

vec4 tint(vec4 c) {
    c.rgb = tone(c.rgb);
    if (uWide > 0.0) {
        vec3 own = pow(uGamut * pow(clamp(c.rgb, 0.0, 1.0), vec3(2.2)), vec3(1.0 / 2.2));
        return vec4(uDim * own, uDim * c.a);
    }
    if (uVivid == 0.0) return uDim * c;
    vec3 v = mix(c.rgb, c.rgb * c.rgb * (3.0 - 2.0 * c.rgb), 0.35 * uVivid);
    float hi = max(v.r, max(v.g, v.b));
    float sat = hi - min(v.r, min(v.g, v.b));
    float grey = dot(v, vec3(0.2126, 0.7152, 0.0722));
    v = mix(vec3(grey), v, 1.0 + uVivid * 0.4 * (1.0 - 0.6 * sat));
    return vec4(uDim * clamp(v, 0.0, 1.0), uDim * c.a);
}

// Ingrandita o a misura: filtro bicubico (Catmull-Rom) in cinque letture. Quello di serie è una media di quattro punti, e siccome la testa
// non sta mai ferma il testo passava di continuo da nitido a sfocato.
vec4 sharp(vec2 uv) {
    vec2 p = uv * uTexels;
    vec2 c = floor(p - 0.5) + 0.5;
    vec2 f = p - c;
    vec2 w0 = f * (-0.5 + f * (1.0 - 0.5 * f));
    vec2 w1 = 1.0 + f * f * (-2.5 + 1.5 * f);
    vec2 w2 = f * (0.5 + f * (2.0 - 1.5 * f));
    vec2 w3 = f * f * (-0.5 + 0.5 * f);
    vec2 w = w1 + w2;
    vec2 t0 = (c - 1.0) / uTexels;
    vec2 t = (c + w2 / w) / uTexels;
    vec2 t3 = (c + 2.0) / uTexels;
    float a0 = w.x * w0.y, a1 = w0.x * w.y, a2 = w.x * w.y, a3 = w3.x * w.y, a4 = w.x * w3.y;
    vec4 s = a0 * texture(uTexture, vec2(t.x, t0.y)) + a1 * texture(uTexture, vec2(t0.x, t.y)) + a2 * texture(uTexture, t)
        + a3 * texture(uTexture, vec2(t3.x, t.y)) + a4 * texture(uTexture, vec2(t.x, t3.y));
    return clamp(s / (a0 + a1 + a2 + a3 + a4), 0.0, 1.0);
}

void main() {
    vec2 a = uPop == 0.0 ? vUv : source(vUv);
    vec2 uv = (uTex * vec4(uCrop.xy + a * uCrop.zw, 0.0, 1.0)).xy;
    vec2 flat2 = (uTex * vec4(uCrop.xy + vUv * uCrop.zw, 0.0, 1.0)).xy; // senza gli strappi del 3D
    vec2 dx = dFdx(flat2);
    vec2 dy = dFdy(flat2);
    // quanti punti dell'immagine cadono in un pixel degli occhiali
    float per = max(length(dx * uTexels), length(dy * uTexels));
    float many = smoothstep(1.4, 1.7, per); // il 2K a grandezza normale ne ha 1,36: resta tutto al filtro nitido
    vec4 c = vec4(0.0);
    if (many < 1.0) c += (1.0 - many) * sharp(uv);
    // immagine rimpicciolita (4K, o schermo lontano): più punti per pixel, altrimenti il testo sfarfalla (niente mipmap su queste texture)
    dx *= 0.7 + 0.3 * smoothstep(2.2, 3.2, per); // più vicini di un pixel finché basta: meno sfocato
    dy *= 0.7 + 0.3 * smoothstep(2.2, 3.2, per);
    if (many > 0.0) c += many * 0.25 * (texture(uTexture, uv + 0.125 * dx + 0.375 * dy) + texture(uTexture, uv - 0.125 * dx - 0.375 * dy)
        + texture(uTexture, uv + 0.375 * dx - 0.125 * dy) + texture(uTexture, uv - 0.375 * dx + 0.125 * dy));
    fragColor = tint(c);
}"""

        private const val HOLO_FS = """#version 300 es
precision mediump float;
uniform sampler2D uTexture;
uniform float uFade;
in vec2 vLocal;
out vec4 fragColor;
void main() { fragColor = texture(uTexture, vec2(vLocal.x, -vLocal.y) * 0.5 + 0.5) * uFade; }"""

        private const val CURSOR_VS = """#version 300 es
uniform mat4 uMvp;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec2 aLocal;
out vec2 vLocal;
void main() {
    gl_Position = uMvp * vec4(aPos, 1.0);
    vLocal = aLocal;
}"""

        private const val STAMP_VS = """#version 300 es
void main() { gl_Position = vec4(0.0, 0.0, 0.0, 1.0); gl_PointSize = 1.0; }"""

        private const val STAMP_FS = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
uniform samplerExternalOES uTexture;
uniform mat4 uTex;
uniform vec2 uAt;
out vec4 fragColor;
void main() { fragColor = texture(uTexture, (uTex * vec4(uAt, 0.0, 1.0)).xy); }"""

        private const val TARGET_FS = """#version 300 es
precision highp float;
uniform vec2 uHalf; // metà riquadro, in pixel dello schermo
uniform vec2 uGlow; // quanto è acceso, quanto sono chiuse le dita
in vec2 vLocal;
out vec4 fragColor;
void main() {
    float r = min(16.0, min(uHalf.x, uHalf.y));
    vec2 q = abs(vLocal * uHalf) - uHalf + r;
    float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r; // 0 sul bordo, negativo dentro
    float shape = 1.0 - smoothstep(-1.0, 0.0, d);
    float line = smoothstep(-4.5, -3.0, d) * shape;
    vec3 c = mix(vec3(1.0), vec3(0.18, 0.55, 1.0), smoothstep(0.5, 1.0, uGlow.y));
    fragColor = vec4(c, uGlow.x * max(line * 0.9, shape * (0.10 + 0.22 * uGlow.y)));
}"""

        private const val CURSOR_FS = """#version 300 es
precision mediump float;
uniform float uGrab; // dita che si chiudono: più piccolo; dito appoggiato: blu
in vec2 vLocal;
out vec4 fragColor;
void main() {
    float d = length(vLocal) * (1.0 + 0.45 * uGrab);
    if (d > 1.0) discard;
    vec3 c = d < 0.62 ? mix(vec3(1.0), vec3(0.18, 0.55, 1.0), smoothstep(0.88, 1.0, uGrab)) : vec3(0.05, 0.05, 0.05);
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
