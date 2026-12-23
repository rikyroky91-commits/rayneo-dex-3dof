package com.rayneodex.ui

import kotlin.math.abs
import kotlin.math.hypot

/** Gli esercizi del tutorial, nell'ordine in cui servono. */
enum class Lesson { MOVE, CLICK, DRAG, SCROLL, RIGHT, RECENTER, SCREENS, MENU }

/**
 * La scrivania finta del tutorial: solo conti, in uno schermo da [W]x[H]. Non manda niente al desktop vero. I gesti arrivano da
 * [TourPad], che li riconosce con gli stessi tempi di [PadView].
 */
class TourGame(val lesson: Lesson) {
    var x = 0f
        private set
    var y = 0f
        private set
    var done = false
        private set
    /** Tasto giù; nella lezione del trascinamento, con la scheda presa. */
    var pressed = false
        private set
    var grabbed = false
        private set
    var cardX = CARD_X
        private set
    var cardY = CARD_Y
        private set
    /** Pagina scorsa, da 0 a [SCROLL_END]. */
    var scrolled = 0f
        private set
    /** Grandezza dello schermo rispetto al normale. */
    var zoom = 1f
        private set
    /** Un tentativo andato a vuoto: la schermata dà un aiuto in più. */
    var misses = 0
        private set

    init {
        when (lesson) {
            Lesson.RIGHT -> { x = CX; y = CY }
            else -> { x = 260f; y = 700f }
        }
    }

    fun move(dx: Float, dy: Float) {
        x = (x + dx).coerceIn(0f, W - 1f)
        y = (y + dy).coerceIn(0f, H - 1f)
        if (grabbed) {
            cardX = (cardX + dx).coerceIn(CARD_W / 2, W - CARD_W / 2)
            cardY = (cardY + dy).coerceIn(CARD_H / 2, H - CARD_H / 2)
        }
        if (lesson == Lesson.MOVE && hypot(x - DOT_X, y - DOT_Y) < DOT_R) done = true
    }

    fun press() {
        pressed = true
        if (lesson == Lesson.DRAG && !done && abs(x - cardX) < CARD_W / 2 && abs(y - cardY) < CARD_H / 2) grabbed = true
    }

    fun release() {
        if (!pressed) return
        pressed = false
        when (lesson) {
            Lesson.CLICK -> if (onButton()) done = true else misses++
            Lesson.DRAG -> if (grabbed && abs(cardX - ZONE_X) < ZONE_W / 2 && abs(cardY - ZONE_Y) < ZONE_H / 2) {
                done = true
                cardX = ZONE_X; cardY = ZONE_Y
            } else {
                // lasciata fuori, o mai presa: torna al suo posto e si riprova
                misses++
                if (grabbed) { cardX = CARD_X; cardY = CARD_Y }
            }
            else -> Unit
        }
        grabbed = false
    }

    fun click() {
        press()
        release()
    }

    fun rightClick() {
        if (lesson == Lesson.RIGHT) done = true
    }

    /** Dita verso l'alto = la pagina va avanti, come col touchpad vero. */
    fun scroll(fingers: Float) {
        if (lesson != Lesson.SCROLL) return
        scrolled = (scrolled - fingers).coerceIn(0f, SCROLL_END)
        if (scrolled >= SCROLL_END) done = true
    }

    fun hold() {
        if (lesson == Lesson.RECENTER) done = true
    }

    fun zoomBy(factor: Float) {
        if (lesson != Lesson.SCREENS) return
        zoom = (zoom * factor).coerceIn(0.6f, ZOOM_END + 0.15f)
        if (zoom >= ZOOM_END) done = true
    }

    fun menu() {
        if (lesson == Lesson.MENU) done = true
    }

    fun onButton() = abs(x - CX) < BUTTON_W / 2 && abs(y - CY) < BUTTON_H / 2

    companion object {
        const val W = 1600f
        const val H = 900f
        const val CX = W / 2
        const val CY = 420f
        const val DOT_X = 1180f
        const val DOT_Y = 280f
        const val DOT_R = 95f
        const val BUTTON_W = 420f
        const val BUTTON_H = 190f
        const val CARD_X = 420f
        const val CARD_Y = 400f
        const val CARD_W = 330f
        const val CARD_H = 210f
        const val ZONE_X = 1170f
        const val ZONE_Y = 400f
        const val ZONE_W = 470f
        const val ZONE_H = 380f
        const val SCROLL_END = 900f
        const val ZOOM_END = 1.35f
    }
}
