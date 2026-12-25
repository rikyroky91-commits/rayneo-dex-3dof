package com.rayneodex.desktop

/** Win + frecce: dove va la finestra, secondo dov'è adesso. Stesse regole di Windows 11. */
object SnapKeys {
    enum class At { FREE, MAX, LEFT, RIGHT, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

    sealed interface Step
    data class Snap(val at: At) : Step
    /** Alla misura di prima. */
    data object Restore : Step
    data object Minimize : Step
    data object Stay : Step
    /** Oltre il bordo: sullo schermo accanto se c'è (agganciata dal lato opposto), altrimenti [other]. */
    data class Beyond(val dCol: Int, val there: At, val other: Step) : Step

    /** 0 = sinistra, 1 = destra, 2 = su, 3 = giù. */
    fun next(now: At, way: Int): Step = when (way) {
        0 -> when (now) {
            At.FREE, At.MAX -> Snap(At.LEFT)
            At.LEFT -> Beyond(-1, At.RIGHT, Snap(At.RIGHT))
            At.RIGHT -> Restore
            At.TOP_LEFT -> Beyond(-1, At.TOP_RIGHT, Snap(At.TOP_RIGHT))
            At.TOP_RIGHT -> Snap(At.TOP_LEFT)
            At.BOTTOM_LEFT -> Beyond(-1, At.BOTTOM_RIGHT, Snap(At.BOTTOM_RIGHT))
            At.BOTTOM_RIGHT -> Snap(At.BOTTOM_LEFT)
        }
        1 -> when (now) {
            At.FREE, At.MAX -> Snap(At.RIGHT)
            At.RIGHT -> Beyond(1, At.LEFT, Snap(At.LEFT))
            At.LEFT -> Restore
            At.TOP_RIGHT -> Beyond(1, At.TOP_LEFT, Snap(At.TOP_LEFT))
            At.TOP_LEFT -> Snap(At.TOP_RIGHT)
            At.BOTTOM_RIGHT -> Beyond(1, At.BOTTOM_LEFT, Snap(At.BOTTOM_LEFT))
            At.BOTTOM_LEFT -> Snap(At.BOTTOM_RIGHT)
        }
        2 -> when (now) {
            At.MAX -> Stay
            At.LEFT -> Snap(At.TOP_LEFT)
            At.RIGHT -> Snap(At.TOP_RIGHT)
            At.BOTTOM_LEFT -> Snap(At.LEFT)
            At.BOTTOM_RIGHT -> Snap(At.RIGHT)
            At.FREE, At.TOP_LEFT, At.TOP_RIGHT -> Snap(At.MAX)
        }
        else -> when (now) {
            At.MAX -> Restore
            At.LEFT -> Snap(At.BOTTOM_LEFT)
            At.RIGHT -> Snap(At.BOTTOM_RIGHT)
            At.TOP_LEFT -> Snap(At.LEFT)
            At.TOP_RIGHT -> Snap(At.RIGHT)
            At.FREE, At.BOTTOM_LEFT, At.BOTTOM_RIGHT -> Minimize
        }
    }
}
