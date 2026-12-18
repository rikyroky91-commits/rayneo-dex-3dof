package com.rayneodex;

import android.view.Surface;

// Servizio che gira nel processo di Shizuku (utente shell, uid 2000).
interface IDesktopService {
    // Codice di transazione richiesto da Shizuku per chiudere il servizio.
    void destroy() = 16777114;

    int createDesktop(in Surface surface, int width, int height, int dpi, String name) = 1;
    void setSurface(in Surface surface) = 2;
    void releaseDesktop() = 3;

    boolean injectMouse(int displayId, int action, float x, float y, int buttonState,
            int actionButton, float vScroll, float hScroll, long downTime) = 4;
    boolean injectKey(int displayId, int action, int keyCode, int metaState) = 5;

    String exec(String command) = 6;
    String setImePolicy(int displayId, int policy) = 7;
    int getUid() = 8;
    String lastError() = 9;
}
