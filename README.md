# RayNeo Desk — DeX in 3DoF sui RayNeo Air 4 Pro

App Android (senza root) che porta il desktop **Samsung DeX** sugli occhiali **RayNeo Air 4 Pro** come uno schermo
fermo nello spazio (3DoF), con il **Galaxy S26 Plus** come mouse e tastiera.

## Come funziona
1. Tramite **Shizuku** (utente shell, niente root) l'app crea uno schermo virtuale 1920×1080 "trusted":
   Samsung ci avvia DeX (home + barra in basso).
2. Lo schermo virtuale finisce in una texture OpenGL, disegnata sugli occhiali come pannello piatto o curvo che resta
   fermo quando giri la testa (sensori degli occhiali letti via USB HID).
3. La tastiera di sistema compare sullo schermo del telefono quando clicchi un campo di testo nel desktop.

Provato a mano il 2026-12-18 su S26 Plus (Android 17) con scrcpy: DeX parte sullo schermo virtuale, la tastiera compare
sul telefono e il testo arriva nell'app; le finestre libere funzionano ma Samsung non disegna la barra del titolo
(spostamento e ridimensionamento li farà l'app).

## Stato
- **Fase 1 (questa)**: driver IMU degli occhiali + fusione sensori, servizio Shizuku (schermo virtuale, tastiera sul
  telefono, mouse), renderer 3DoF sugli occhiali, anteprima sul telefono senza occhiali, touchpad provvisorio.
- Fase 2: barre del titolo e gestione finestre disegnate dall'app.
- Fase 3: mouse col giroscopio del telefono e schermo del telefono nero OLED.
- Fase 4: rifiniture (profili, più schermi, modalità "segui la testa").

## Installazione
1. Installa **Shizuku** sul telefono e avvialo con il debug wireless (Opzioni sviluppatore → Debug wireless).
2. Scarica l'APK dall'ultima build in *Actions* (artefatto `rayneo-desk-apk`) e installalo.
3. In Impostazioni → Dispositivi connessi → Samsung DeX, disattiva l'avvio automatico di DeX con gli occhiali.
4. Apri RayNeo Desk, concedi il permesso Shizuku, collega gli occhiali (concedi il permesso USB) e premi **Avvia**.
5. Tieni gli occhiali fermi 2 secondi per la calibrazione, guarda dritto e premi **Ricentra**.

Senza occhiali, **Avvia** mostra un'anteprima nel telefono mossa dai sensori del telefono.

### Se il 3DoF va al contrario
- Su/giù o inclinazione invertiti → **Assi A**
- Destra/sinistra invertiti → **Assi B**
- Lo schermo "scappa" o ruota da solo → **Giro inv.**

## Tornare al DeX normale
Premi **Ferma** o chiudi l'app: lo schermo virtuale sparisce e le app aperte tornano sul telefono. Per il DeX classico
sugli occhiali (senza 3DoF) riattiva l'avvio automatico di DeX o usa il pulsante DeX nelle impostazioni rapide.

## Crediti
Il protocollo USB dell'IMU dei RayNeo Air 4 Pro è documentato in
[william2535/ray-neo-fix](https://github.com/william2535/ray-neo-fix); il codice di questa repo è scritto da zero
(quella repo non ha licenza).
