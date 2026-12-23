package com.rayneodex.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import com.rayneodex.R
import com.rayneodex.tr
import java.net.URLEncoder

/**
 * Idee e problemi di chi usa l'app. L'app non ha un server e non manda niente da sola: prepara il testo e apre GitHub (pubblico)
 * o un messaggio Reddit (privato), dove è la persona a premere invio. Quello che parte è scritto per intero nella scheda.
 */
object Feedback {
    const val MAX = 1000
    private const val ISSUES = "https://github.com/rikyroky91-commits/rayneo-dex-3dof/issues/new"
    private const val REDDIT = "https://www.reddit.com/message/compose/"
    private const val REDDIT_USER = "Cucurullo91"
    /** Oltre circa 8000 caratteri i siti rifiutano l'indirizzo. */
    const val URL_MAX = 7000

    /** Bozza e scelte: restano aprendo un altro argomento della Guida o cambiando lingua. */
    var draft = ""
    var problem = false
    var details = true

    fun body(text: String, info: String?) = if (info == null) text.trim() else text.trim() + "\n\n---\n" + info

    /** Prima riga, accorciata: fa da titolo. */
    fun title(text: String, problem: Boolean): String {
        val line = text.trim().lineSequence().first().trim()
        return (if (problem) "[Problem] " else "[Idea] ") + if (line.length <= 60) line else line.take(59).trimEnd() + "…"
    }

    fun issue(text: String, problem: Boolean, info: String?) = link(ISSUES, listOf("title" to title(text, problem)), text, info, "body")

    fun reddit(text: String, problem: Boolean, info: String?) =
        link(REDDIT, listOf("to" to REDDIT_USER, "subject" to "Real Dex for Glasses: " + title(text, problem)), text, info, "message")

    /** Se l'indirizzo viene troppo lungo (alfabeti non latini) si accorcia il testo; intero è comunque negli appunti. */
    private fun link(base: String, first: List<Pair<String, String>>, text: String, info: String?, key: String): String {
        val head = base + "?" + first.joinToString("&") { (k, v) -> "$k=" + enc(v) } + "&$key="
        var t = text.trim()
        while (true) {
            val url = head + enc(body(t, info))
            if (url.length <= URL_MAX || t.isEmpty()) return url
            // mai a metà di un'emoji
            var n = (t.length * 9 / 10).coerceAtMost(t.length - 1)
            if (n > 0 && t[n - 1].isHighSurrogate()) n--
            t = t.take(n)
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun card(k: Kit, info: () -> String): View = k.card(18).apply {
        background = k.shape(Kit.CARD, 22, Kit.ACCENT_EDGE)
        addView(k.text(k.label(R.drawable.ic_chat, tr("Scrivimi", "Write to me"), Kit.ACCENT_TEXT, 24), 22f, bold = true))
        addView(k.text(tr("Un'idea, qualcosa che non va, un telefono o degli occhiali che hai provato: leggo tutto.", "An idea, something that does not work, a phone or glasses you have tried: I read everything."), 14.5f).apply { setPadding(0, k.dp(4), 0, k.dp(14)) })

        val kinds = k.row()
        val field = EditText(k.c)
        fun hint() {
            field.hint = if (problem) tr("Cosa stavi facendo? Cosa è successo?", "What were you doing? What happened?") else tr("Mi piacerebbe che…", "I would like it to…")
        }
        fun kindRow() {
            kinds.removeAllViews()
            for ((i, s) in listOf(k.label(R.drawable.ic_idea, tr("Idea", "Idea")), k.label(R.drawable.ic_problem, tr("Problema", "Problem"))).withIndex()) {
                val on = problem == (i == 1)
                kinds.addView(k.button(s, if (on) Kit.ACCENT else Kit.SOFT, 14.5f) { problem = i == 1; kindRow(); hint() }.apply { minHeight = k.dp(46); isSelected = on },
                    LinearLayout.LayoutParams(0, Kit.WRAP, 1f).apply { if (i > 0) marginStart = k.dp(8) })
            }
        }
        kindRow()
        addView(kinds, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP))

        val count = k.text("", 12f, Kit.MUTED).apply { gravity = Gravity.END; setPadding(0, k.dp(4), k.dp(4), k.dp(8)) }
        field.apply {
            background = k.shape(Kit.BACK, 14, Kit.LINE)
            setTextColor(Kit.TEXT)
            setHintTextColor(Kit.MUTED)
            textSize = 15.5f
            gravity = Gravity.TOP or Gravity.START
            minHeight = k.dp(120)
            setPadding(k.dp(14), k.dp(12), k.dp(14), k.dp(12))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(MAX))
            setText(draft)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { draft = s.toString(); count.text = "${draft.length}/$MAX" }
            })
        }
        hint()
        count.text = "${draft.length}/$MAX"
        addView(field, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { topMargin = k.dp(10) })
        addView(count, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP))

        val shownInfo = k.text(info(), 12.5f, Kit.MUTED)
        val row = k.row()
        fun infoRow() {
            row.removeAllViews()
            row.addView(k.column().apply {
                addView(k.text(tr("Aggiungi telefono e versione", "Add phone and version"), 14.5f, bold = true))
            }, LinearLayout.LayoutParams(0, Kit.WRAP, 1f))
            row.addView(k.switch(details))
            row.contentDescription = tr("Aggiungi telefono e versione", "Add phone and version") + ": " + if (details) tr("acceso", "on") else tr("spento", "off")
            shownInfo.visibility = if (details) View.VISIBLE else View.GONE
        }
        infoRow()
        addView(k.flat(row) { details = !details; infoRow() }.apply { minimumHeight = k.dp(48) }, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP))
        addView(shownInfo)

        fun send(make: (String, Boolean, String?) -> String) {
            if (draft.isBlank()) {
                Toast.makeText(k.c, tr("Prima scrivi qualcosa", "Write something first"), Toast.LENGTH_SHORT).show()
                field.requestFocus()
                return
            }
            val extra = if (details) info() else null
            k.c.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Real Dex for Glasses", body(draft, extra)))
            open(k.c, make(draft, problem, extra))
        }
        addView(k.button(tr("Continua su GitHub", "Continue on GitHub"), Kit.ACCENT) { send(::issue) }, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { topMargin = k.dp(14) })
        addView(k.button(tr("Messaggio privato su Reddit", "Private message on Reddit"), Kit.SOFT) { send(::reddit) }, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { topMargin = k.dp(8) })
        addView(k.text(tr("Si apre il sito con il testo già pronto e lo invii tu: serve un account. Su GitHub lo leggono tutti. Il testo resta anche negli appunti, se dovesse mancare.", "The site opens with your text ready and you send it: you need an account. On GitHub everyone can read it. The text is also on your clipboard in case it is missing."), 12.5f, Kit.MUTED).apply { setPadding(0, k.dp(12), 0, 0) })
    }

    private fun open(c: Context, url: String) {
        try {
            c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(c, tr("Nessun browser: il testo è negli appunti", "No browser: the text is on your clipboard"), Toast.LENGTH_LONG).show()
        }
    }
}
