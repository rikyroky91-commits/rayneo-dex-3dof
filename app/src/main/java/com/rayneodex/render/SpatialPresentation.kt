package com.rayneodex.render

import android.app.Presentation
import android.content.Context
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.Display
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceControl
import android.view.SurfaceHolder
import android.view.WindowManager
import com.rayneodex.desktop.Gamepad

/** Finestra a tutto schermo sul display degli occhiali con il renderer 3DoF. */
class SpatialPresentation(
    outer: Context,
    display: Display,
    private val renderer: SpatialRenderer,
) : Presentation(outer, display) {

    private var glView: GLSurfaceView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setCancelable(false) // «Indietro» (anche il tasto B di un joypad) chiuderebbe il 3DoF
        // Non usare FLAG_NOT_FOCUSABLE: su One UI 8.5 lascia il display degli occhiali in NO_WINDOW e
        // InputDispatcher scarta tutti gli eventi del joypad. I tasti arrivati qui sono girati da Gamepad.forwardKey.
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Frequenza di aggiornamento più alta disponibile a parità di risoluzione.
        val current = display.mode
        val best = display.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            .maxByOrNull { it.refreshRate }
        if (best != null) {
            window?.attributes = window?.attributes?.apply { preferredDisplayModeId = best.modeId }
        }
        // letta qui: dentro ad apply «display» sarebbe quello della vista, null finché non è a schermo
        val hz = (best ?: current).refreshRate
        val screen = display
        val view = GLSurfaceView(context).apply {
            setEGLContextClientVersion(3)
            preserveEGLContextOnPause = true
            renderer.refreshHz = hz
            renderer.readHz = { screen.refreshRate }
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
        glView = view
        val id = display.displayId
        view.holder.addCallback(object : SurfaceHolder.Callback {
            private var sc: SurfaceControl? = null
            override fun surfaceCreated(holder: SurfaceHolder) {
                sc = view.surfaceControl.also { GlassesCover.show(id, it); HdrVeil.attach(it) }
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                sc?.let { HdrVeil.detach(it); GlassesCover.hide(it) }
                sc = null
            }
        })
        setContentView(view)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!Gamepad.isFrom(event)) return super.dispatchKeyEvent(event)
        Gamepad.forwardKey(event)
        Gamepad.onStray?.invoke()
        return true
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (!Gamepad.isFrom(event)) return super.dispatchGenericMotionEvent(event)
        Gamepad.onStray?.invoke()
        return true
    }

    override fun onStop() {
        val v = glView
        glView = null
        v?.queueEvent { renderer.release() }
        v?.onPause()
        renderer.release()
        super.onStop()
    }
}
