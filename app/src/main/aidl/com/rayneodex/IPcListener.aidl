package com.rayneodex;

/** Mouse e tastiera veri, letti dal servizio. */
oneway interface IPcListener {
    /** Movimento in passi del mouse e scatti di rotella (anche frazioni). */
    void onMouse(float dx, float dy, float wheel, float hWheel);
    /** 0 = sinistro, 1 = destro, 2 = centrale, 3 = indietro, 4 = avanti, 5 e 6 = altri due. */
    void onButton(int button, boolean down);
    /** Scorciatoia: posto in PcAct. */
    void onAct(int act);
}
