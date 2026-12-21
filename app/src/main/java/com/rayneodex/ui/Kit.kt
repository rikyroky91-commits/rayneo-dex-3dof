package com.rayneodex.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

/** I mattoni dell'interfaccia: stessi colori, misure e pulsanti dappertutto. */
class Kit(val c: Context) {
    fun dp(v: Int) = (v * c.resources.displayMetrics.density).toInt()

    fun shape(color: Int, radius: Int, stroke: Int = 0): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (stroke != 0) setStroke(dp(1), stroke)
    }

    private fun pressable(color: Int, radius: Int, stroke: Int = 0): Drawable =
        RippleDrawable(ColorStateList.valueOf(Color.argb(60, 255, 255, 255)), shape(color, radius, stroke), null)

    fun text(s: CharSequence, size: Float, color: Int = TEXT, bold: Boolean = false) = TextView(c).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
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

    fun title(s: String) = text(s, 13f, ACCENT_TEXT, true).apply { setPadding(dp(4), dp(24), 0, dp(8)) }

    fun button(s: String, color: Int = ACCENT, size: Float = 16f, action: () -> Unit) = text(s, size, Color.WHITE, true).apply {
        gravity = Gravity.CENTER
        background = pressable(color, 16)
        minHeight = dp(52)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        isClickable = true
        isFocusable = true
        setOnClickListener { action() }
    }

    /** Riquadro grande: simbolo, nome, spiegazione in una riga. */
    fun tile(icon: String, name: String, help: String, color: Int = CARD, action: () -> Unit) = column(14).apply {
        background = pressable(color, 20)
        isClickable = true
        isFocusable = true
        contentDescription = "$name. $help"
        addView(text(icon, 26f))
        addView(text(name, 17f, Color.WHITE, true).apply { setPadding(0, dp(6), 0, dp(2)) })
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
        setBackgroundColor(Color.rgb(48, 52, 68))
        layoutParams = LinearLayout.LayoutParams(MATCH, dp(1)).apply { topMargin = dp(12); bottomMargin = dp(12) }
    }

    /** Elementi affiancati, tutti larghi uguale. */
    fun side(vararg views: View, space: Int = 10) = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        for ((i, v) in views.withIndex()) addView(v, LinearLayout.LayoutParams(0, MATCH, 1f).apply { if (i > 0) marginStart = dp(space) })
    }

    /** Interruttore disegnato qui: quello di sistema cambia aspetto da telefono a telefono. */
    fun switch(on: Boolean) = FrameLayout(c).apply {
        background = shape(if (on) ACCENT else Color.rgb(74, 80, 100), 15)
        layoutParams = LinearLayout.LayoutParams(dp(52), dp(30)).apply { marginStart = dp(14) }
        addView(View(c).apply { background = shape(Color.WHITE, 12) }, FrameLayout.LayoutParams(dp(24), dp(24)).apply {
            gravity = (if (on) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL
            marginStart = dp(3); marginEnd = dp(3)
        })
    }

    fun slider(value: Float, change: (Float, Boolean) -> Unit) = SeekBar(c).apply {
        max = 1000
        progress = (value * 1000).toInt()
        progressTintList = ColorStateList.valueOf(ACCENT)
        thumbTintList = ColorStateList.valueOf(Color.WHITE)
        progressBackgroundTintList = ColorStateList.valueOf(Color.rgb(90, 96, 118))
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
        val BACK = Color.rgb(11, 13, 20)
        val CARD = Color.rgb(25, 28, 40)
        val SOFT = Color.rgb(42, 47, 65)
        val ACCENT = Color.rgb(47, 107, 255)
        val ACCENT_TEXT = Color.rgb(136, 176, 255)
        val CINEMA = Color.rgb(126, 62, 200)
        val STOP = Color.rgb(176, 52, 52)
        val TEXT = Color.rgb(236, 239, 247)
        val MUTED = Color.rgb(166, 174, 196)
        val GOOD = Color.rgb(76, 195, 110)
        val WARN = Color.rgb(255, 184, 46)
        val HOT = Color.rgb(240, 88, 74)
        val OFF = Color.rgb(112, 118, 138)
    }
}
