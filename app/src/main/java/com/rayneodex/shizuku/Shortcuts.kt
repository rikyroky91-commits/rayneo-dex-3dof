package com.rayneodex.shizuku

/** Cosa può chiedere la tastiera vera all'app. Viaggia come numero: i nuovi vanno in fondo. */
enum class PcAct {
    SNAP_LEFT, SNAP_RIGHT, SNAP_UP, SNAP_DOWN,
    /** Finestra sullo schermo accanto. */
    MOVE_LEFT, MOVE_RIGHT, MOVE_UP, MOVE_DOWN,
    /** Puntatore e tastiera sullo schermo accanto. */
    GO_LEFT, GO_RIGHT, GO_UP, GO_DOWN,
    SWITCH_NEXT, SWITCH_PREV, SWITCH_DONE, SWITCH_CANCEL,
    CLOSE, FULLSCREEN, DESKTOP, RECENTS, FILES, NEARER, FARTHER, RECENTER, MENU,
    /** Dai tasti in più di un mouse o di un anello. */
    BACK, LOUDER, QUIETER, PLAY,
}

/**
 * Le scorciatoie di Windows su una tastiera vera. Riceve i tasti in codici Linux; quelli che non sono scorciatoie passano a
 * [key], le scorciatoie diventano [act] e all'app davanti non arrivano. Il tasto Win da solo passa quando si rilascia: apre il
 * menu delle app, come Start.
 */
class Shortcuts(private val key: (Int, Boolean) -> Unit, private val act: (PcAct) -> Unit) {
    /** Un gioco davanti: le combinazioni con Alt sono sue (servono al PC in cloud), quelle con Win restano nostre. */
    @Volatile var game = false

    private val held = HashSet<Int>()
    /** Tasti usati da una scorciatoia: il loro rilascio non deve arrivare all'app. */
    private val eaten = HashSet<Int>()
    /** Win giù ma non ancora passato: 0 = no, altrimenti quale dei due. */
    private var win = 0
    private var winUsed = false
    private var switching = false

    private fun ctrl() = CTRL in held || CTRL_R in held
    private fun shift() = SHIFT in held || SHIFT_R in held
    private fun winDown() = WIN in held || WIN_R in held

    fun on(code: Int, down: Boolean) {
        if (down) { if (!held.add(code)) return } else if (!held.remove(code)) return
        if (code == WIN || code == WIN_R) return win(code, down)
        if (!down) {
            if (switching && code == ALT) {
                switching = false
                act(PcAct.SWITCH_DONE)
            }
            if (!eaten.remove(code)) key(code, false)
            return
        }
        val a = if (winDown()) withWin(code) else if (ALT in held) withAlt(code) else null
        if (a != null) {
            eaten += code
            if (winDown()) winUsed = true
            act(a)
            return
        }
        if (win != 0 && code !in MODIFIERS) {
            // combinazione che non è nostra: l'app vede anche Win
            key(win, true)
            win = 0
            winUsed = true
        }
        key(code, true)
    }

    private fun win(code: Int, down: Boolean) {
        if (down) {
            win = code
            winUsed = false
            return
        }
        if (win == code) {
            if (!winUsed) {
                key(code, true)
                key(code, false)
            }
            win = 0
        } else if (win == 0) key(code, false)
    }

    private fun withAlt(code: Int): PcAct? {
        if (switching && code == ESC) {
            switching = false
            return PcAct.SWITCH_CANCEL
        }
        if (game) return null
        return when (code) {
            TAB -> {
                switching = true
                if (shift()) PcAct.SWITCH_PREV else PcAct.SWITCH_NEXT
            }
            F4 -> PcAct.CLOSE
            ENTER -> PcAct.FULLSCREEN
            else -> null
        }
    }

    private fun withWin(code: Int): PcAct? {
        val way = when (code) { LEFT -> 0; RIGHT -> 1; UP -> 2; DOWN -> 3; else -> -1 }
        if (way >= 0) return PcAct.entries[(if (ctrl()) PcAct.GO_LEFT else if (shift()) PcAct.MOVE_LEFT else PcAct.SNAP_LEFT).ordinal + way]
        return when (code) {
            TAB -> PcAct.RECENTS
            D, M -> PcAct.DESKTOP
            E -> PcAct.FILES
            R, HOME -> PcAct.RECENTER
            H -> PcAct.MENU
            // il + e il - di tastiera italiana, americana e tastierino
            13, 27, 78 -> PcAct.NEARER
            12, 53, 74 -> PcAct.FARTHER
            else -> null
        }
    }

    /** Stato dei modificatori come lo vogliono gli eventi del mouse: Ctrl + rotella ingrandisce, Maiusc + clic seleziona. */
    val meta: Int
        get() {
            var m = 0
            if (SHIFT in held) m = m or 0x1 or 0x40
            if (SHIFT_R in held) m = m or 0x1 or 0x80
            if (ALT in held) m = m or 0x2 or 0x10
            if (ALT_R in held) m = m or 0x2 or 0x20
            if (CTRL in held) m = m or 0x1000 or 0x2000
            if (CTRL_R in held) m = m or 0x1000 or 0x4000
            return m
        }

    companion object {
        private const val ESC = 1
        private const val TAB = 15
        private const val E = 18
        private const val R = 19
        private const val ENTER = 28
        private const val CTRL = 29
        private const val D = 32
        private const val H = 35
        private const val SHIFT = 42
        private const val M = 50
        private const val SHIFT_R = 54
        private const val ALT = 56
        private const val F4 = 62
        private const val CTRL_R = 97
        private const val ALT_R = 100
        private const val HOME = 102
        private const val UP = 103
        private const val LEFT = 105
        private const val RIGHT = 106
        private const val DOWN = 108
        private const val WIN = 125
        private const val WIN_R = 126
        private val MODIFIERS = setOf(CTRL, CTRL_R, SHIFT, SHIFT_R, ALT, ALT_R)
    }
}
