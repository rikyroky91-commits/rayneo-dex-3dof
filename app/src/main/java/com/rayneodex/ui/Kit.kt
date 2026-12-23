package com.rayneodex.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ReplacementSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.rayneodex.R

/** I mattoni dell'interfaccia: stessi colori, misure e pulsanti dappertutto. */
class Kit(val c: Context) {
    fun dp(v: Int) = (v * c.resources.displayMetrics.density).toInt()

    private val regular = c.resources.getFont(R.font.familjen)
    private val heavy = c.resources.getFont(R.font.familjen_bold)

    /** Angoli quasi vivi, come mobili e schermi della stanza; un filo di luce attorno a quello che si tocca. */
    fun shape(color: Int, radius: Int, stroke: Int = 0): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(if (radius >= 10) 4 else radius).toFloat()
        val edge = if (stroke != 0 || radius < 10) stroke else when (color) { ACCENT -> ACCENT_EDGE; SOFT -> LINE; STOP -> STOP_EDGE; else -> 0 }
        if (edge != 0) setStroke(dp(1), edge)
    }

    fun icon(res: Int, size: Int, color: Int = TEXT) = ImageView(c).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color)
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Testo con un disegno davanti, da mettere in un pulsante. */
    fun label(res: Int, s: String, color: Int = TEXT, size: Int = 21): CharSequence = SpannableString("i   $s").apply {
        val d = c.getDrawable(res)!!.mutate()
        d.setTint(color)
        d.setBounds(0, 0, dp(size), dp(size))
        setSpan(Middle(d), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** Al centro delle lettere maiuscole: quello di Android sta al centro della riga, più in alto. */
    private class Middle(private val d: Drawable) : ReplacementSpan() {
        override fun getSize(p: Paint, t: CharSequence?, s: Int, e: Int, m: Paint.FontMetricsInt?) = d.bounds.width()
        override fun draw(c: Canvas, t: CharSequence?, s: Int, e: Int, x: Float, top: Int, y: Int, bottom: Int, p: Paint) {
            val save = c.save()
            c.translate(x, y - p.textSize * 0.35f - d.bounds.height() / 2f)
            d.draw(c)
            c.restoreToCount(save)
        }
    }

    /** La foto riempie la larghezza e tiene al centro il punto [focus] della sua altezza. */
    private class Photo(c: Context, private val focus: Float) : ImageView(c) {
        init { scaleType = ScaleType.MATRIX; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }

        override fun setFrame(l: Int, t: Int, r: Int, b: Int): Boolean {
            val d = drawable ?: return super.setFrame(l, t, r, b)
            val s = maxOf((r - l).toFloat() / d.intrinsicWidth, (b - t).toFloat() / d.intrinsicHeight)
            val h = d.intrinsicHeight * s
            imageMatrix = Matrix().apply {
                setScale(s, s)
                postTranslate((r - l - d.intrinsicWidth * s) / 2, ((b - t) / 2f - h * focus).coerceIn(b - t - h, 0f))
            }
            return super.setFrame(l, t, r, b)
        }
    }

    /** Un angolo del salotto in cima alla pagina, col titolo che ci sta sopra. */
    fun scene(image: Int, title: String, height: Int, focus: Float = 0.5f) = FrameLayout(c).apply {
        addView(Photo(c, focus).apply { setImageResource(image) }, FrameLayout.LayoutParams(MATCH, dp(height)))
        addView(View(c).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.argb(130, 20, 11, 7), Color.argb(40, 20, 11, 7), BACK))
        }, FrameLayout.LayoutParams(MATCH, dp(height)))
        addView(text(title, 34f, TEXT, true).apply { letterSpacing = -0.015f; setPadding(dp(20), 0, dp(20), dp(12)) },
            FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        layoutParams = LinearLayout.LayoutParams(MATCH, dp(height))
    }

    private fun pressable(color: Int, radius: Int, stroke: Int = 0): Drawable =
        RippleDrawable(ColorStateList.valueOf(Color.argb(60, 255, 217, 160)), shape(color, radius, stroke), null)

    fun text(s: CharSequence, size: Float, color: Int = TEXT, bold: Boolean = false) = TextView(c).apply {
        text = s
        textSize = size
        setTextColor(color)
        typeface = if (bold) heavy else regular
        setLineSpacing(0f, 1.12f)
    }

    fun column(pad: Int = 0) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(pad), dp(pad), dp(pad), dp(pad))
    }

    fun row() = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun card(pad: Int = 16) = column(pad).apply { background = shape(CARD, 20) }

    fun title(s: String) = text(s, 20f, TEXT, true).apply { setPadding(dp(4), dp(26), 0, dp(10)) }

    fun button(s: CharSequence, color: Int = ACCENT, size: Float = 16f, action: () -> Unit) = text(s, size, TEXT, true).apply {
        gravity = Gravity.CENTER
        background = pressable(color, 16)
        minHeight = dp(52)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        isClickable = true
        isFocusable = true
        setOnClickListener { action() }
    }

    /** Riquadro grande: simbolo, nome, spiegazione in una riga. */
    fun tile(icon: Int, name: String, help: String, color: Int = CARD, action: () -> Unit) = column(14).apply {
        background = pressable(color, 20)
        isClickable = true
        isFocusable = true
        contentDescription = "$name. $help"
        addView(icon(icon, 30, ACCENT_TEXT))
        addView(text(name, 17f, TEXT, true).apply { setPadding(0, dp(6), 0, dp(2)) })
        addView(text(help, 13f, MUTED))
        setOnClickListener { action() }
    }

    fun clickable(v: View, action: () -> Unit) = v.apply {
        background = pressable(CARD, 20)
        isClickable = true
        isFocusable = true
        setOnClickListener { action() }
    }

    fun flat(v: View, action: () -> Unit) = v.apply {
        background = RippleDrawable(ColorStateList.valueOf(Color.argb(40, 255, 255, 255)), null, shape(Color.WHITE, 12))
        isClickable = true
        isFocusable = true
        setOnClickListener { action() }
    }

    fun gap(h: Int) = View(c).apply { layoutParams = LinearLayout.LayoutParams(1, dp(h)) }
    fun line() = View(c).apply {
        setBackgroundColor(LINE)
        layoutParams = LinearLayout.LayoutParams(MATCH, dp(1)).apply { topMargin = dp(12); bottomMargin = dp(12) }
    }

    /** Elementi affiancati, tutti larghi uguale. */
    fun side(vararg views: View, space: Int = 10) = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        for ((i, v) in views.withIndex()) addView(v, LinearLayout.LayoutParams(0, MATCH, 1f).apply { if (i > 0) marginStart = dp(space) })
    }

    /** Interruttore disegnato qui: quello di sistema cambia aspetto da telefono a telefono. */
    fun switch(on: Boolean) = FrameLayout(c).apply {
        background = pill(if (on) SWITCH_ON else Color.rgb(74, 62, 55), 15)
        layoutParams = LinearLayout.LayoutParams(dp(52), dp(30)).apply { marginStart = dp(14) }
        addView(View(c).apply { background = pill(if (on) TEXT else Color.rgb(205, 190, 175), 12) }, FrameLayout.LayoutParams(dp(24), dp(24)).apply {
            gravity = (if (on) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL
            marginStart = dp(3); marginEnd = dp(3)
        })
    }

    private fun pill(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }

    fun slider(value: Float, change: (Float, Boolean) -> Unit) = SeekBar(c).apply {
        max = 1000
        progress = (value * 1000).toInt()
        progressTintList = ColorStateList.valueOf(GLOW)
        thumbTintList = ColorStateList.valueOf(TEXT)
        progressBackgroundTintList = ColorStateList.valueOf(Color.rgb(104, 86, 74))
        setPadding(dp(14), dp(10), dp(14), dp(10))
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { if (user) change(p / 1000f, false) }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) = change(s.progress / 1000f, true)
        })
    }

    companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        // i colori del salotto a luci basse: noce, rame scuro, luce delle lampade
        val BACK = Color.rgb(20, 11, 7)
        val CARD = Color.rgb(33, 23, 18)
        val SOFT = Color.rgb(44, 37, 37)
        val LINE = Color.rgb(82, 63, 52)
        val ACCENT = Color.rgb(112, 56, 20)
        val ACCENT_EDGE = Color.rgb(196, 130, 70)
        val ACCENT_TEXT = Color.rgb(255, 200, 130)
        val GLOW = Color.rgb(255, 176, 77)
        val SWITCH_ON = Color.rgb(176, 96, 36)
        val CINEMA = Color.rgb(86, 34, 52)
        val STOP = Color.rgb(96, 28, 22)
        val STOP_EDGE = Color.rgb(190, 92, 74)
        val TEXT = Color.rgb(255, 241, 220)
        val MUTED = Color.rgb(207, 184, 162)
        val GOOD = Color.rgb(122, 200, 112)
        val WARN = Color.rgb(255, 184, 46)
        val HOT = Color.rgb(255, 112, 88)
        val OFF = Color.rgb(140, 120, 106)
    }
}
