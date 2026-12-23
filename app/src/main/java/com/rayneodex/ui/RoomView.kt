package com.rayneodex.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import com.rayneodex.R
import kotlin.math.roundToInt

/**
 * Il salotto della prima pagina: le stesse immagini della stanza 3D (tools/stanza), prese dal divano. I pulsanti stanno sopra
 * alla tv, alle pareti e al tavolino, in unità del disegno ([W] di larghezza). Le quattro immagini hanno la stessa inquadratura:
 * passando da una all'altra le luci si accendono, la stanza resta dov'è.
 */
@SuppressLint("ViewConstructor")
class RoomView(private val k: Kit) : ViewGroup(k.c) {
    private class Spot(l: Float, t: Float, w: Float, h: Float) { val r = RectF(l, t, l + w, t + h) }

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val shade = Paint()
    private val strip = Paint()
    private val at = Matrix()
    private val cache = object : LinkedHashMap<Int, Bitmap>(4, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, Bitmap>) = size > 2
    }
    private var from = 0
    private var to = 0
    private var mix = 1f
    private var anim: ValueAnimator? = null
    private var shown = 0f

    /** Solo la parte con la tv: sotto c'è il passo da fare. */
    var short = false
        set(v) { if (v != field) { field = v; requestLayout() } }

    /** Quanto è pronta la stanza negli occhiali, 0-1; negativo = niente da aspettare. La luce sotto al mobile si riempie. */
    var loading = -1f
        set(v) { if (v != field) { field = v; if (v < 0f) shown = 0f; invalidate() } }

    init { setWillNotDraw(false) }

    fun put(v: View, l: Float, t: Float, w: Float, h: Float) {
        v.tag = Spot(l, t, w, h)
        addView(v)
    }

    fun move(v: View, l: Float, t: Float, w: Float, h: Float) {
        val r = (v.tag as Spot).r
        if (r.left == l && r.top == t && r.width() == w && r.height() == h) return
        v.tag = Spot(l, t, w, h)
        requestLayout()
    }

    /** Cambia la luce. Accendendo tremola come una lampada che parte; [ms] = 0 subito. */
    fun light(image: Int, ms: Long) {
        if (image == to) return
        anim?.cancel()
        if (ms <= 0 || to == 0 || !isAttachedToWindow) { from = image; to = image; mix = 1f; invalidate(); return }
        from = to; to = image; mix = 0f
        val on = image == R.drawable.room_lit || image == R.drawable.room_lit_on
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms
            interpolator = LinearInterpolator()
            addUpdateListener { mix = if (on) flicker(it.animatedValue as Float) else (it.animatedValue as Float).let { p -> p * p * (3 - 2 * p) }; invalidate() }
            start()
        }
    }

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        val u = width / W
        for (i in 0 until childCount) getChildAt(i).let { v ->
            val r = (v.tag as Spot).r
            v.measure(MeasureSpec.makeMeasureSpec((r.width() * u).roundToInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec((r.height() * u).roundToInt(), MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(width, ((if (short) SHORT else H) * u).roundToInt())
    }

    override fun onLayout(c: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val u = width / W
        for (i in 0 until childCount) getChildAt(i).let { v ->
            val s = (v.tag as Spot).r
            v.layout((s.left * u).roundToInt(), (s.top * u).roundToInt(), (s.left * u).roundToInt() + v.measuredWidth, (s.top * u).roundToInt() + v.measuredHeight)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val u = w / W
        val b = Kit.BACK
        val clear = Color.argb(0, Color.red(b), Color.green(b), Color.blue(b))
        shade.shader = LinearGradient(0f, 0f, 0f, 1f, intArrayOf(b, Color.argb(215, 20, 11, 7), clear, clear, b), floatArrayOf(0f, 0.08f, 0.2f, 0.9f, 1f), Shader.TileMode.CLAMP)
            .apply { setLocalMatrix(Matrix().apply { setScale(1f, h.toFloat()) }) }
        strip.shader = LinearGradient(0f, STRIP * u - 14 * u, 0f, STRIP * u + 14 * u, intArrayOf(Color.argb(0, 255, 176, 77), Color.argb(220, 255, 206, 130), Color.argb(0, 255, 176, 77)), null, Shader.TileMode.CLAMP)
    }

    private fun bitmap(id: Int) = cache.getOrPut(id) {
        BitmapFactory.decodeResource(resources, id, BitmapFactory.Options().apply { inScaled = false; if (width in 1..720) inSampleSize = 2 })
    }

    private fun image(c: Canvas, id: Int, alpha: Float) {
        if (id == 0 || alpha <= 0f) return
        val b = bitmap(id)
        at.setScale(width.toFloat() / b.width, width.toFloat() / b.width)
        paint.alpha = (alpha * 255).roundToInt().coerceIn(0, 255)
        c.drawBitmap(b, at, paint)
    }

    override fun onDraw(c: Canvas) {
        if (mix < 1f) image(c, from, 1f)
        image(c, to, mix)
        if (loading >= 0f) {
            shown += (loading - shown) * 0.12f
            val half = width / 2f * shown
            val y = STRIP * width / W
            c.drawRect(width / 2f - half, y - 14 * width / W, width / 2f + half, y + 14 * width / W, strip)
            postInvalidateOnAnimation()
        }
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shade)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        anim?.end()
    }

    companion object {
        const val W = 390f
        const val H = 773f
        const val SHORT = 486f
        /** La striscia di luce sotto al mobile della tv. */
        private const val STRIP = 480f

        /** Una lampada che si accende: due colpi brevi, poi sale. */
        fun flicker(p: Float): Float = when {
            p < 0.08f -> p / 0.08f * 0.45f
            p < 0.16f -> 0.12f
            p < 0.22f -> 0.6f
            p < 0.3f -> 0.28f
            else -> ((p - 0.3f) / 0.7f).let { 0.28f + 0.72f * it * it * (3 - 2 * it) }
        }
    }
}
