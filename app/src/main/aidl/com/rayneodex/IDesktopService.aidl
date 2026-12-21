package com.rayneodex;

import android.view.Surface;

// Servizio che gira nel processo di Shizuku (utente shell, uid 2000).
interface IDesktopService {
    // Codice di transazione richiesto da Shizuku per chiudere il servizio.
    void destroy() = 16777114;

    int createDesktop(in Surface surface, int width, int height, int dpi, String name) = 1;
    void setSurface(int displayId, in Surface surface) = 2;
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
    // Modalità cinema: porta l'app (pacchetto) sul display indicato, a tutto schermo. "ok <taskId>" o l'errore.
    String moveAppToDisplay(String pkg, int displayId) = 17;
    // Avvia un'attività su un display senza passare da sh -c (sicuro con $ e caratteri speciali).
    String launchComponent(int displayId, String component, int windowingMode) = 18;
    // Pizzico con due dita attorno a (x, y); half = metà distanza tra le dita. phase: 0 giù, 1 muovi, 2 su.
    boolean injectPinch(int displayId, int phase, float x, float y, float half, long downTime) = 19;
    // Freccia del mouse sopra a tutto (anche barra e menu di DeX) su quel display; -1 = toglila. "ok" o l'errore.
    String showPointer(int displayId) = 20;
    // Più schermi: chiude un solo schermo virtuale; sposta una finestra su un altro schermo ("ok" o l'errore).
    void releaseScreen(int displayId) = 21;
    String moveTask(int taskId, int displayId) = 22;
}
