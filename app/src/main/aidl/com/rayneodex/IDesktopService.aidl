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

    // Gestione finestre (Samsung non disegna la barra del titolo sul display virtuale).
    // Una riga per task, dall'alto in basso: taskId|mode|activityType|visibile|l,t,r,b|pacchetto
    String listWindows(int displayId) = 10;
    boolean resizeTask(int taskId, int left, int top, int right, int bottom) = 11;
    boolean setTaskWindowingMode(int taskId, int mode) = 12;
    boolean focusTask(int taskId) = 13;
    boolean removeTask(int taskId) = 14;
    String setDisplayWindowingMode(int displayId, int mode) = 15;
    // Riduci a icona (API Samsung MultiWindowManager.minimizeTaskById). "ok" oppure l'errore.
    String minimizeTask(int taskId) = 16;
    // HDR sperimentale: tipi HDR dichiarati dal display (2 = HDR10, 3 = HLG, 4 = HDR10+); vuoto = come prima.
    String overrideHdrTypes(int displayId, in int[] types) = 17;
}
