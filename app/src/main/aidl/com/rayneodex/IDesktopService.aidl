package com.rayneodex;

import android.graphics.Bitmap;
import android.view.SurfaceControl;
import com.rayneodex.IKeyListener;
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
    // Con un rettangolo vuoto le misure non cambiano (a schermo intero sono quelle dello schermo).
    boolean setTaskMode(int taskId, int mode, int left, int top, int right, int bottom) = 12;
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
    // Copia dello strato 3DoF sopra a tutto sul display degli occhiali (-1 = toglila). "ok" o l'errore.
    String coverDisplay(int displayId, in SurfaceControl content) = 23;
    // Pulsanti disegnati sopra a tutto (anche alla barra di DeX): xy = x0, y0, x1, y1... (vuoto = toglili).
    // Le immagini le disegna l'app: nel processo shell i caratteri non ci sono.
    String showButtons(int displayId, in int[] xy, in Bitmap[] images) = 24;
    // Legge i tasti volume senza bloccarli (null = smetti). "ok" o l'errore.
    String listenVolumeKeys(IKeyListener listener) = 25;
    // Riporta il fuoco sul telefono, tranne con la tastiera aperta. "ok", "scrittura" o l'errore.
    String focusPhone(int taskId) = 26;
    // Cinema in 3DoF: copia del display sopra a se stesso (-1 = toglila), poi a ogni fotogramma dove metterla
    // (m = a, b, c, d, tx, ty in pixel). "ok" o l'errore.
    String spatialDisplay(int displayId, int width, int height) = 27;
    oneway void moveSpatial(boolean show, in float[] m) = 28;
    // Stanza attorno al video del Cinema: strato dell'app sotto alla copia, ingrandito da bw x bh a tutto il display.
    String setRoom(in SurfaceControl room, int bw, int bh) = 29;
    // Colori del video ridotto a cols x rows punti (ARGB); vuoto se non si può.
    int[] sampleVideo(int cols, int rows) = 30;
    // Dita vere sullo schermo (mani): azione di MotionEvent con l'indice del dito, identificativi, x0, y0, x1, y1...
    boolean injectTouch(int displayId, int action, in int[] ids, in float[] xy, long downTime) = 31;
    // Holo Desk nel Cinema: immagine sopra al video, con un puntino (dot = x, y nell'immagine; -1 = nascosto).
    // null = toglilo. "ok" o l'errore.
    String showPanel(int displayId, int x, int y, in Bitmap image) = 32;
    oneway void movePanelDot(float x, float y) = 33;
    // Mira assistita: l, t, r, b di ogni icona o pulsante su quel display (-1 = smetti e scollegati).
    int[] clickTargets(int displayId) = 34;
    // Barre delle finestre quando Android nasconde quelle dell'app: per ogni id x, y, larghezza, altezza e l'immagine
    // (null = quella di prima). Chi non è in elenco sparisce. "ok" o l'errore.
    String showBars(int displayId, in int[] ids, in int[] rects, in Bitmap[] images) = 35;
    // App aperta dal desktop ma finita sul telefono, davanti alla finestra ownTask: la porta su quel display.
    // Il numero della sua finestra, 0 se non ce n'era, -1 se non è riuscito.
    int bringFromPhone(int ownTask, int displayId) = 36;
}
