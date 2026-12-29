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
import com.rayneodex.hands.HandInput
import com.rayneodex.hands.HandRecord
import com.rayneodex.hands.PinchDrill
import com.rayneodex.tr
import java.io.File

/**
 * Voce, suoni e orologio della prova dei pizzichi ([PinchDrill]). Le mani sono già accese. Lascia in Android/data/com.rayneodex/files il risultato
 * (prova-pizzichi.txt) e i punti della mano con quello che era stato chiesto in quel momento (prova-pizzichi.csv): mai immagini.
 */
class DrillCoach(context: Context, private val onDone: () -> Unit) : PinchDrill.Cues {
    private val dir = context.getExternalFilesDir(null)
    private val ui = Handler(Looper.getMainLooper())
    private val drill = PinchDrill(this)
    private val record = dir?.let { HandRecord(File(it, "prova-pizzichi.csv"), System.nanoTime() + 300_000_000_000L, drill::label) }
    private val tone = try { ToneGenerator(AudioManager.STREAM_MUSIC, 90) } catch (_: RuntimeException) { null }
    private var voice: TextToSpeech? = null
    private var ready = false
    private var alive = true
    private var begun = false

    private val clock = object : Runnable {
        override fun run() {
            if (!alive) return
            if (!HandInput.enabled) return stop()
            drill.tick(System.nanoTime())
            if (alive) ui.postDelayed(this, 15)
        }
    }

    init {
        voice = TextToSpeech(context.applicationContext) { status -> ui.post { ready = status == TextToSpeech.SUCCESS; begin() } }
        // senza sintesi vocale restano i suoni e il testo negli occhiali
        ui.postDelayed({ begin() }, 4_000)
    }

    private fun begin() {
        if (begun || !alive) return
        begun = true
        voice?.language = Languages.locale
        voice?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) = ended(id)
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) = ended(id)
        })
        HandInput.record = record
        HandInput.drill = drill
        drill.start(System.nanoTime())
        clock.run()
    }

    private fun ended(id: String?) {
        ui.post { if (id == "fine") close() else if (alive) drill.spoken(System.nanoTime()) }
    }

    override fun say(p: PinchDrill.Phase) {
        val text = when (p) {
            PinchDrill.Phase.RAISE -> tr("Prova dei pizzichi. Metti il telefono al suo posto e alza una mano davanti a te, con le dita rilassate.", "Pinch test. Put the phone in its place and raise one hand in front of you, fingers relaxed.")
            PinchDrill.Phase.TAP -> tr("A ogni suono, pizzica una volta e riapri subito.", "At every beep, pinch once and open again right away.")
            PinchDrill.Phase.MOVE -> tr("Ora muovi la mano come se spostassi il puntatore, senza pizzicare.", "Now move your hand as if you were moving the pointer, without pinching.")
            PinchDrill.Phase.HOLD -> tr("Al suono alto pizzica e tieni chiuso. Al suono basso riapri.", "At the high beep, pinch and keep it closed. At the low beep, open.")
            PinchDrill.Phase.DONE -> return
        }
        HoloDesk.note(text)
        speak(text, "passo")
    }

    private fun speak(text: String, id: String) {
        val said = ready && voice?.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS
        if (!said) ui.postDelayed({ ended(id) }, 5_000)
    }

    override fun lost() {
        val text = tr("Non vedo più la mano: rimettila davanti a te.", "I can't see your hand any more: put it back in front of you.")
        HoloDesk.note(text)
        speak(text, "attesa")
    }

    override fun beep(high: Boolean) {
        HoloDesk.note(null)
        tone?.startTone(if (high) ToneGenerator.TONE_DTMF_D else ToneGenerator.TONE_DTMF_1, 140)
    }

    override fun over(r: PinchDrill.Result) {
        last = r
        Log.i("RayNeoDesk", "prova dei pizzichi: ${r.text()}")
        val file = dir?.let { File(it, "prova-pizzichi.txt") }
        Thread { try { file?.appendText("${java.time.LocalDateTime.now().withNano(0)} ${r.text()}\n") } catch (_: Throwable) {} }.start()
        letGo()
        HoloDesk.note(words(r))
        speak(words(r), "fine")
        ui.postDelayed({ close() }, 15_000)
    }

    /** Le mani tornano a comandare il desktop. */
    private fun letGo() {
        alive = false
        if (HandInput.drill === drill) HandInput.drill = null
        record?.finish()
    }

    /** Interrotta: mani spente, desktop fermo, schermata chiusa. */
    fun stop() {
        if (!alive) return
        letGo()
        close()
    }

    private var closed = false

    private fun close() {
        if (closed) return
        closed = true
        HoloDesk.note(null)
        voice?.shutdown()
        voice = null
        tone?.release()
        onDone()
    }

    companion object {
        @Volatile var last: PinchDrill.Result? = null

        fun words(r: PinchDrill.Result?): String = when {
            r == null -> tr("Mai fatta", "Not done yet")
            !r.seen -> tr("Non ho mai visto la mano.", "I never saw your hand.")
            else -> tr("Pizzichi presi: %d su %d. Di troppo: %d. Tenuti fino in fondo: %d su %d.", "Pinches caught: %d of %d. Unwanted: %d. Held to the end: %d of %d.")
                .format(r.hit, r.taps, r.extra + r.moving, r.held, r.holds)
        }
    }
}
