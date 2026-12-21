package com.rayneodex;

/** Tasti volume letti dal servizio, qualunque schermo abbia il fuoco. */
oneway interface IKeyListener {
    void onVolumeKey(boolean up, boolean down);
}
