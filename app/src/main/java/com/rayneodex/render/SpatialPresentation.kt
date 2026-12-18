package com.rayneodex.render

import android.app.Presentation
import android.content.Context
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.Display
import android.view.WindowManager

/** Finestra a tutto schermo sul display degli occhiali con il renderer 3DoF. */
class SpatialPresentation(
    outer: Context,
    display: Display,
    private val renderer: SpatialRenderer,
) : Presentation(outer, display) {

    private var glView: GLSurfaceView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Frequenza di aggiornamento più alta disponibile a parità di risoluzione.
        val current = display.mode
        val best = display.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            .maxByOrNull { it.refreshRate }
        if (best != null) {
            window?.attributes = window?.attributes?.apply { preferredDisplayModeId = best.modeId }
        }
        val view = GLSurfaceView(context).apply {
            setEGLContextClientVersion(3)
            preserveEGLContextOnPause = true
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
        glView = view
        setContentView(view)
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
