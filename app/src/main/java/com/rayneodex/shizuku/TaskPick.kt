package com.rayneodex.shizuku

/**
 * La finestra di un'app dentro a un gruppo. Su DeX più finestre stanno sotto un unico «Desk»: spostando quello si
 * portavano via tutte, e l'app cercata si trovava solo se era la prima.
 */
internal object TaskPick {
    /** [names] = attività di base delle finestre ("pacchetto/attività"), [ids] i loro numeri. -1 se non c'è. */
    fun find(names: Array<String>?, ids: IntArray?, pkg: String): Int {
        if (names == null || ids == null) return -1
        // l'ultima è quella più in alto
        for (i in minOf(names.size, ids.size) - 1 downTo 0) if (names[i].startsWith("$pkg/")) return ids[i]
        return -1
    }
}
