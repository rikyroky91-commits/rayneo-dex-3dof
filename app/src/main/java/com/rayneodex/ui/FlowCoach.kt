package com.rayneodex.ui

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.rayneodex.Languages
import com.rayneodex.desktop.HoloDesk
import com.rayneodex.hands.FlowEye
import com.rayneodex.hands.FlowLab
import com.rayneodex.hands.FlowTape
import com.rayneodex.hands.HandInput
import com.rayneodex.hands.HandTracker
import com.rayneodex.tr
import java.io.File

/**
 * Prova del movimento della mano, a voce: ferma, piano, veloce, pizzichi. Registra ([FlowTape]) e poi confronta sul telefono ([FlowLab]). Le mani sono già accese; intanto sul desktop
 * non arriva niente. Non cambia come si muove il puntatore: dice solo se col flusso ottico andrebbe meglio.
 */
class FlowCoach(private val context: Context, private val onDone: () -> Unit) {
    private class Step(val phase: FlowLab.Phase, val seconds: Int, val text: String)

    private val ui = Handler(Looper.getMainLooper())
    private val tone = try { ToneGenerator(AudioManager.STREAM_MUSIC, 90) } catch (_: RuntimeException) { null }
    private var voice: TextToSpeech? = null
    private var ready = false
    private var begun = false
    private var alive = true
    private var tape: FlowTape? = null
    /** Cosa fare quando la voce ha finito. */
    private var after: (() -> Unit)? = null
    private var said = 0

    private val steps = listOf(
        Step(FlowLab.Phase.STILL, 5, tr("Dopo il suono tieni la mano ferma, con le dita rilassate.", "After the beep, keep your hand still, fingers relaxed.")),
        Step(FlowLab.Phase.SLOW, 8, tr("Ora muovila piano, come se andassi da un'icona all'altra.", "Now move it slowly, as if going from one icon to another.")),
        Step(FlowLab.Phase.FAST, 5, tr("Ora in fretta, da una parte all'altra.", "Now quickly, from side to side.")),
        Step(FlowLab.Phase.PINCH, 6, tr("Ora mano ferma e pizzica più volte.", "Now keep your hand still and pinch a few times.")),
    )

    init {
        HandInput.pause(true)
        voice = TextToSpeech(context.applicationContext) { s -> ui.post { ready = s == TextToSpeech.SUCCESS; begin() } }
        ui.postDelayed({ begin() }, 4_000)
    }

    private fun begin() {
        if (begun || !alive) return
        begun = true
        voice?.language = Languages.locale
        voice?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) = spoken(id)
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) = spoken(id)
        })
        if (images(context).parentFile!!.usableSpace < ROOM) return finish(tr("Serve almeno 1 GB libero sul telefono.", "You need at least 1 GB free on the phone."))
        say(tr("Metti il telefono al suo posto e alza una mano davanti a te.", "Put the phone in its place and raise one hand in front of you.")) { waitHand(System.nanoTime(), 0L) }
    }

    private fun say(text: String, then: () -> Unit) {
        val id = "${++said}"
        after = then
        HoloDesk.note(text)
        val ok = ready && voice?.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS
        // senza voce, o se si pianta, si va avanti lo stesso
        ui.postDelayed({ spoken(id) }, if (ok) 15_000 else 5_000)
    }

    private fun spoken(id: String?) {
        ui.post {
            if (id != "$said") return@post
            val f = after ?: return@post
            after = null
            f()
        }
    }

    /** Si comincia quando la mano si vede da un secondo. */
    private fun waitHand(from: Long, since: Long) {
        if (!alive) return
        if (!HandInput.enabled) return stop()
        val now = System.nanoTime()
        val seen = if (!HandInput.inView()) 0L else if (since == 0L) now else since
        if (seen != 0L && now - seen > 1_000_000_000L) {
            tape = FlowTape(images(context)).also { HandTracker.tape = it }
            return next(0)
        }
        if (now - from > 25_000_000_000L) return finish(tr("Non ho mai visto la mano.", "I never saw your hand."))
        ui.postDelayed({ waitHand(from, seen) }, 100)
    }

    private fun next(i: Int) {
        if (!alive) return
        if (!HandInput.enabled) return stop()
        val s = steps.getOrNull(i) ?: return count()
        say(s.text) {
            if (!alive) return@say
            tone?.startTone(ToneGenerator.TONE_DTMF_D, 140)
            // il tempo di cominciare a muoversi
            ui.postDelayed({ if (alive) tape?.phase = s.phase.ordinal }, 700)
            ui.postDelayed({
                tape?.phase = -1
                if (alive) { tone?.startTone(ToneGenerator.TONE_DTMF_1, 140); next(i + 1) }
            }, 700 + s.seconds * 1000L)
        }
    }

    private fun count() {
        val t = tape ?: return
        HandTracker.tape = null
        tape = null
        HandInput.pause(false)
        say(tr("Fatto, abbassa pure la mano. Faccio i conti.", "Done, you can lower your hand. Working it out.")) {}
        analyse(context, t) { ui.post { if (alive) finish(it) } }
    }

    private fun finish(text: String) {
        say(text) { close() }
    }

    /** Interrotta: mani spente, desktop fermo, schermata chiusa. */
    fun stop() {
        if (!alive) return
        alive = false
        close()
    }

    private var closed = false

    private fun close() {
        if (closed) return
        closed = true
        alive = false
        after = null
        HandTracker.tape = null
        // a metà non serve a niente: si cancella
        tape?.let { t -> val f = images(context); Thread { t.close(); f.delete() }.start() }
        tape = null
        HandInput.pause(false)
        HoloDesk.note(null)
        voice?.shutdown()
        voice = null
        tone?.release()
        onDone()
    }

    companion object {
        private const val ROOM = 1_000_000_000L
        @Volatile private var busy = false
        @Volatile private var last: String? = null

        /** Memoria privata dell'app, fuori dalle copie di sicurezza. */
        fun images(c: Context) = File(c.noBackupFilesDir, "prova-flusso.bin")
        private fun report(c: Context) = File(c.getExternalFilesDir(null) ?: c.filesDir, "prova-flusso.txt")

        fun words(c: Context): String {
            if (busy) return tr("Sto facendo i conti…", "Working it out…")
            val text = last ?: (try { report(c).takeIf { it.exists() }?.readText() } catch (_: java.io.IOException) { null } ?: tr("Mai fatta", "Not done yet")).also { last = it }
            val f = images(c)
            return if (f.exists()) text + "\n" + tr("Immagini sul telefono: %d MB", "Pictures on the phone: %d MB").format(f.length() / 1_000_000) else text
        }

        /** Rifà i conti sull'ultima registrazione: serve quando una versione nuova dell'app li fa meglio. */
        fun again(c: Context, done: (String) -> Unit) {
            if (!images(c).exists()) return done(tr("Non c'è nessuna registrazione.", "There is no recording."))
            analyse(c, null, done)
        }

        /** Vero = c'era qualcosa da cancellare. I numeri restano. */
        fun forget(c: Context) = !busy && images(c).delete()

        private fun analyse(c: Context, tape: FlowTape?, done: (String) -> Unit) {
            if (busy) return
            busy = true
            val app = c.applicationContext
            Thread({
                val said = try {
                    tape?.close()
                    tape?.failed?.let { throw java.io.IOException(it) }
                    val csv = File(report(app).parentFile, "prova-flusso.csv")
                    val r = csv.bufferedWriter().use { w -> FlowLab { x, y -> FlowEye(x, y) }.run(images(app)) { w.write(it); w.write("\n") } }
                    if (r == null) tr("La mano si è vista troppo poco: riprova tenendola davanti alla camera.", "Your hand was barely visible: try again, keeping it in front of the camera.") else {
                        val text = r.text() + (tape?.skipped?.get()?.takeIf { it > 0 }?.let { ", immagini saltate $it" } ?: "")
                        Log.i("RayNeoDesk", "prova del flusso: ${text.replace("\n", " | ")}")
                        report(app).writeText(text)
                        last = text
                        tr("Conti fatti: li trovi nelle Impostazioni, in Mani e camera.", "All worked out: you'll find the numbers in Settings, under Hands and camera.")
                    }
                } catch (t: Throwable) {
                    Log.w("RayNeoDesk", "prova del flusso", t)
                    tr("La prova non è riuscita: %s", "The test failed: %s").format(t.message ?: t.toString())
                }
                busy = false
                done(said)
            }, "conti-flusso").start()
        }
    }
}
