package com.rayneodex;

/** Joypad vero, letto dal servizio. */
oneway interface IPadListener {
    /** Pulsante: posto in PadKey. */
    void onKey(int key, boolean down);
    /** Levette, da -1 a 1, giù e destra positivi. Solo mentre i tasti sono trattenuti. */
    void onSticks(float lx, float ly, float rx, float ry);
}
