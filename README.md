# RayNeo Desk — DeX in 3DoF sui RayNeo Air 4 Pro

App Android (senza root) che porta il vero desktop **Samsung DeX** sugli occhiali **RayNeo Air 4 Pro** come uno schermo
fermo nello spazio (**3DoF**), usando lo smartphone come **mouse aereo / touchpad** a schermo nero OLED e come **tastiera**
solo quando serve scrivere.

## Funzionalità principali
1. **Vero Samsung DeX in 3DoF**: tramite **Shizuku** (utente shell, nessun root) l'app crea un display virtuale 1920×1080
   "trusted" su cui Samsung avvia DeX (home + barra delle applicazioni). Il display virtuale viene renderizzato direttamente
   in GPU (OpenGL ES 3.0, zero copie) sugli occhiali come pannello piatto o curvo, con supporto a **Segui la testa**
   (*Smooth Follow*) e **Blocca rollio**.
2. **Gestione finestre stile Windows**: barre del titolo e bordi/angoli su tutti i lati disegnati sul desktop virtuale per
   spostare, ridimensionare (anche i bordi condivisi tra finestre affiancate), ridurre a icona, massimizzare, agganciare ai
   bordi/angoli (metà e quarti con riempimento automatico) e affiancare tutte le finestre (**Affianca**).
3. **Mouse aereo & Touchpad su schermo nero OLED**:
   - Giroscopio del telefono compensato con la gravità (funziona tenuto piatto o dritto), filtro One Euro, zona morta e
     accelerazione del puntatore; il cursore si muove solo con la "frizione" (pollice appoggiato o Volume −).
   - Clic opzionali: **colpetto sul retro** del telefono e **secondo dito** con pollice appoggiato.
   - Con gli occhiali collegati lo schermo del telefono diventa **nero puro OLED (`#000000`)** a luminosità e refresh rate
     minimi per risparmiare batteria.
   - **Tieni 2 dita ferme** sullo schermo nero per ricentrare istantaneamente 3DoF e cursore senza uscire dal pad.
4. **Tastiera a schermo automatica**: grazie a `DISPLAY_IME_POLICY_FALLBACK_DISPLAY`, cliccando un campo di testo su DeX
   la tastiera di sistema compare sul telefono; lo schermo si illumina automaticamente, mette in pausa il mouse aereo (niente
   falsi clic) e mostra una barra con tasti rapidi (`Esc`, `Tab`, frecce, Copia/Incolla). Appena chiudi la tastiera torna
   subito nero OLED.
5. **Modalità Cinema · video HDR**: apre le app video (YouTube, Netflix, Prime Video, Disney+, VLC, ecc.) direttamente sul
   display fisico degli occhiali per avere **HDR e protezione anticopia (DRM) reali**, trasformando il telefono in un
   telecomando scuro con mouse aereo, cursore a scomparsa automatica e comandi di riproduzione.

## Installazione e avvio
1. Installa **Shizuku** sul telefono e avvialo con il debug wireless (Opzioni sviluppatore → Debug wireless).
2. Scarica l'APK dall'ultima build in *Actions* (artefatto `rayneo-desk-apk`) e installalo.
3. Apri **RayNeo Desk**, concedi il permesso Shizuku, collega gli occhiali (concedi il permesso USB) e premi **Avvia desktop**.
4. Tieni gli occhiali fermi ~2 secondi per la calibrazione iniziale, guarda dritto e premi **Ricentra** (oppure tieni 2 dita
   ferme sullo schermo nero del mouse).

Senza occhiali, **Avvia desktop** mostra un'anteprima 3DoF sul telefono mossa dai sensori del telefono.

### Taratura assi 3DoF
- Su/giù o inclinazione invertiti → **Assi A**
- Destra/sinistra invertiti → **Assi B**
- Lo schermo ruota al contrario o "scappa" → **Giro inv.**

## Tornare al DeX normale
Premi **Ferma desktop** o chiudi l'app: lo schermo virtuale viene rilasciato e le app aperte tornano sul telefono.

## Crediti
Il protocollo USB HID dell'IMU dei RayNeo Air 4 Pro (`VID 0x1BBB`, `PID 0xAF50`) è documentato in
[william2535/ray-neo-fix](https://github.com/william2535/ray-neo-fix); il codice di questa repo è scritto interamente da zero.
