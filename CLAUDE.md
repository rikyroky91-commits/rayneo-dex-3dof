# Real Dex for Glasses (prima «RayNeo Desk») — istruzioni per Claude

Rispondi in italiano.

## Obiettivo
App Android senza root per Galaxy S26 Plus (SM-S947B, Android 17, One UI 8.5) + occhiali RayNeo Air 4 Pro:
il **vero Samsung DeX** su uno schermo virtuale, mostrato sugli occhiali in **3DoF**; il telefono fa da mouse
(giroscopio) e da tastiera; lo schermo del telefono resta nero OLED quando non serve la tastiera.

## Cose già verificate sul dispositivo (2026-12-18)
- Un display virtuale creato come utente shell con i flag di scrcpy (PUBLIC, PRESENTATION, OWN_CONTENT_ONLY,
  SUPPORTS_TOUCH, ROTATES_WITH_CONTENT, SHOULD_SHOW_SYSTEM_DECORATIONS, TRUSTED, OWN_DISPLAY_GROUP, ALWAYS_UNLOCKED,
  TOUCH_FEEDBACK_DISABLED, OWN_FOCUS) fa partire **DeX da solo** (`com.honeyspace.dexservice.SecondaryLauncher` +
  `DexTaskbarWindow`). Funziona anche creato da questa app via Shizuku.
- IME policy FALLBACK (1) sul display virtuale → la tastiera Samsung compare sul telefono e scrive nell'app del desktop.
- Il desktop resta attivo col telefono in standby; focus separato (OWN_FOCUS).
- Finestre freeform ok (`am start --display N --windowingMode 5`, `am task resize`), ma **Samsung non disegna la barra
  del titolo** sul display virtuale → la disegna l'app (fase 2, fatta e provata il 2026-12-18, vedi sotto).
- Fase 2 (gestione finestre come su Windows), provata sul telefono con `input mouse -d <display>` (2026-12-18):
  sposta, ridimensiona da tutti i bordi e angoli, massimizza/ripristina, chiudi, **riduci a icona**
  (`com.samsung.android.multiwindow.MultiWindowManager.minimizeTaskById` via Shizuku, ok), **aggancio ai bordi**
  (sinistra/destra = metà, angoli = quarti, in alto = massimizza; staccandola torna alla misura di prima),
  **riempimento automatico** dell'altra metà con la finestra successiva, **bordo in comune** tra finestre affiancate che
  si sposta insieme, pulsante **Affianca** (1 = max, 2 = metà, 3 = metà + quarti, 4 = quarti, poi griglia). Tutto ok.
  Come funziona: `DesktopWindows` legge le finestre ogni 400 ms (`IActivityTaskManager.getAllRootTaskInfosOnDisplay`
  via Shizuku, ripiego su dumpsys) e mette sopra ognuna finestre overlay dell'app (`TYPE_APPLICATION_OVERLAY` con
  `createWindowContext` sul display virtuale; permesso dato con `appops set ... SYSTEM_ALERT_WINDOW allow`): barra del
  titolo + 8 bordi/angoli invisibili (`ResizeEdgeView`). La finestra vera si muove al rilascio (`resizeTask`), durante
  si vede un contorno. L'aggancio si calcola anche con la posizione del rilascio (l'ultimo MOVE può fermarsi a 11 px dal
  bordo). Il display è in freeform (`IWindowManager.setWindowingMode`); le app che arrivano a tutto schermo o più grandi
  dello schermo (es. Impostazioni in verticale dal telefono) vengono riportate dentro o a cascata.
  **Limite**: finché le Impostazioni di Android sono visibili il sistema nasconde tutte le overlay delle app
  (`mPolicyVisibility=false`, protezione HIDE_NON_SYSTEM_OVERLAY_WINDOWS): niente barre in quel momento.
  App a schermo intero: striscia in alto → "In finestra"/"Chiudi" (non ancora provati).
- Fase 3 (2026-12-18): **mouse aereo** (`desktop/AirMouse.kt`): giroscopio a ~200 Hz, compensato con la gravità
  (destra/sinistra = rotazione attorno alla verticale, su/giù = attorno all'asse orizzontale perpendicolare a dove punta
  il lato alto o il dorso del telefono, quindi funziona tenuto piatto o dritto), One Euro (`math/OneEuro.kt`), zona morta
  0,7 °/s, accelerazione del puntatore, guadagno `Prefs.airGain` (30 px/°). Si muove solo con la "frizione": pollice
  appoggiato (si innesta dopo 90 ms) o Volume − tenuto. Superficie `ui/PadView.kt` a tutto schermo, nera, barre di sistema
  nascoste, luminosità 0,01 con gli occhiali (senza occhiali mostra l'anteprima in alto): tocco = clic nel punto in cui
  era il cursore, doppio tocco e tieni = trascina, 2 dita = rotella / clic destro, 3 dita o Indietro = esci;
  Volume − = clic (tenuto = trascina), Volume + = clic destro (il volume non cambia). Modalità Touchpad con la stessa
  superficie. Provato via adb: Volume + apre il menu di DeX, tocco = clic, touchpad muove il cursore, Indietro esce.
  **Non provato**: il movimento col giroscopio (serve muovere il telefono a mano), la sensibilità, lo schermo nero con
  gli occhiali. Nota: `adb shell input keyevent BACK` va al display con il focus (il desktop): usare `input -d 0`.
- Clic opzionali (2026-12-18, sezione Mouse): **colpetto sul retro** (accelerometro a ~400 Hz con passa-alto: picco
  verso lo schermo +Z = clic; i tocchi sullo schermo spingono in -Z e sono ignorati, come i picchi entro 200 ms da un
  tocco o da un tasto; il cursore torna dov'era 70 ms prima; livelli spento/leggero/medio/forte = 3,5/5,5/8 m/s²) e
  **secondo dito** (pollice giù da 200 ms + secondo dito = tasto sinistro giù, tenuto = trascina). Il sensore Samsung
  "Back Tap" esiste ma è riservato alle app Samsung; niente sensore di stretta sull'S26 Plus (il "pressure" è il barometro).
  **Non provati a mano.**
- HDR (2026-12-18): il telefono dichiara HDR10, HLG, HDR10+ (450 nit); il display virtuale **non dichiara HDR**
  (hdrCapabilities null), quindi le app sul desktop mandano solo SDR. Provato `DisplayManagerGlobal.overrideHdrTypes`
  via Shizuku: risponde senza errori ma `cmd display get-reported-hdr-types <id>` resta `[]` (vale solo per i display
  fisici). **Senza root l'HDR non passa dal desktop di DeX**: interruttore tolto. I dettagli tecnici mostrano l'HDR di
  telefono, desktop e occhiali. Unica strada possibile: un video riprodotto dall'app direttamente sul display degli
  occhiali con superficie 10 bit, se gli occhiali lo accettano (non fatto).
- **Modalità cinema** (2026-12-18, `desktop/Cinema.kt`, pulsante viola «Cinema · video HDR»): per l'HDR e la
  protezione anticopia (Netflix/Prime sul display virtuale darebbero nero) l'app video si apre **direttamente sul
  display fisico degli occhiali**, a tutto schermo, senza 3DoF. `am start --display <id> --windowingMode 1 -n '<comp>'`
  (componente **tra apici**: YouTube è `.app.honeycomb.Shell$HomeActivity` e `sh` mangiava il `$`) e poi
  `moveAppToDisplay` (Shizuku: `getAllRootTaskInfos` + `moveRootTaskToDisplay` + fullscreen) se l'app era già aperta
  altrove. La Presentation 3DoF si chiude durante il film. Telecomando: mouse aereo verso quel display, cursore
  disegnato in sovrimpressione (TYPE_APPLICATION_OVERLAY) che sparisce dopo 2,5 s, tasti −10 (DPAD_LEFT), ⏯
  (MEDIA_PLAY_PAUSE), +10 (DPAD_RIGHT), ↩ (BACK), Esci (pausa + torna); tasti volume = volume. Senza occhiali l'app si
  apre a tutto schermo sul desktop virtuale (per provare). Provato senza occhiali con YouTube: apertura (anche
  spostandolo dal telefono), ⏯, ±10, Esci con pausa: ok. **Da provare con gli occhiali**: che il display degli occhiali
  sia separato (non in mirroring), che YouTube offra la qualità HDR, il cursore in sovrimpressione.
- Errore corretto (2026-12-18): l'accelerometro a 2500 µs (colpetto sul retro) senza `HIGH_SAMPLING_RATE_SENSORS`
  faceva chiudere l'app all'apertura del mouse aereo (v0.1.16–0.1.22). Ora c'è il permesso e un ripiego a 200 Hz.
- Interfaccia rifatta (2026-12-18): pulsante Avvia/Ferma, stato a pallini colorati, anteprima 16:9, pulsanti grandi
  Mouse aereo / Touchpad, sezioni Desktop / Schermo virtuale / Mouse / Occhiali, dettagli tecnici a scomparsa.
- Anteprima sul telefono (senza occhiali): rendering 3D, touchpad, clic e apertura app su DeX funzionano.
- `force_desktop_mode_on_external_displays` **non serve**: rimesso a 0 (2026-12-18), DeX parte lo stesso sul display
  dell'app e le finestre freeform funzionano. Tenerlo a 0, perché forzerebbe il desktop sugli occhiali.
- One UI 8.5 non ha più l'interruttore "avvia DeX automaticamente" per USB-C; ci sono solo le impostazioni
  `external_display_*` (es. `external_display_type=0`). Cosa succede collegando gli occhiali è ancora da vedere.
- Lasciate attive: `enable_freeform_support=1`, `enable_non_resizable_multi_window=1`, `force_resizable_activities=1`.

- IMU con `UsbRequest` (2026-12-18): dopo un timeout di `requestWait` la richiesta resta in coda e un nuovo `queue()`
  lancia IllegalStateException → la lettura si bloccava per sempre (in modalità polling subito). Ora la richiesta
  in sospeso si riprende al giro dopo; in caso di errore si passa a `bulkTransfer`. Non provato con gli occhiali.

## Provato con gli occhiali (2026-12-21)
- USB 1BBB:AF50, una sola interfaccia HID (0), endpoint 0x01 OUT / 0x81 IN. Dopo un solo `66 01` l'IMU manda dati da
  sola a **~495 Hz**. I primi pacchetti possono tardare più di 35 ms: con un'attesa troppo corta si finiva in polling a
  25 Hz. Bias del giroscopio da fermi ~0,01 °/s, rumore 0,07 °/s. Segni degli assi giusti senza inversioni; la scala
  del giroscopio torna (errore 1,7° su rotazioni di 10-27°). Float a offset 28 = temperatura.
- Display «SmartGlasses» separato (non in mirroring), 1920×1080, HDR10 e HLG. Quel giorno il telefono offriva solo 60 Hz; **l'utente (2026-12-29): in HDR vanno a 60, in SDR a 120**. Mai dare per scontati i 60.
- Campo visivo: 46° è la **diagonale** (201" a 6 m) → 40,7° orizzontali (`Prefs.hfovDeg`). Disegno→schermo ~38 ms
  (`dumpsys SurfaceFlinger --latency`) → `predictionMs` 35.
- Errori trovati e corretti: apertura USB fallita al primo colpo senza riprovare → si usava di nascosto la posa del
  telefono (ora `keepAlive` riprova ogni secondo, e con gli occhiali la posa del telefono non si usa mai);
  `InvalidDisplayException` se la Presentation parte mentre c'è sopra una finestra di permesso (ora riprova);
  la parte integrale del filtro si caricava nei movimenti e faceva ruotare l'imbardata da fermi, 12 °/min (tolta);
  il bias si stima solo con occhiali davvero fermi (`StillCalibration`), non con la testa quasi ferma.
- **Schermo storto**: il ricentro copiava anche il rollio della testa (7° misurati). Ora `HeadPose.levelRef` tiene
  l'orizzonte secondo la gravità. Resta un limite: l'angolo del sensore si ricava dalla gravità nel momento del
  ricentro, quindi bisogna ricentrare **guardando dritto avanti**, non in basso verso il telefono.
- Ricentro: due dita ferme sulla superficie nera, notifica «Ricentra la visuale» (finché il desktop è acceso), icona
  «Ricentra» tra le app (`RecenterActivity`), e da solo nel primo minuto se lo schermo è fuori vista. Nella barra di DeX
  non si può disegnare: `DexTaskbarWindow` è NAVIGATION_BAR_PANEL, sopra a tutte le overlay delle app.
- `Temps`: superficie e processore da `dumpsys thermalservice` via Shizuku, batteria, occhiali (dall'IMU).
- **Buchi nei dati dell'IMU** (~0,7 s quando si apre la superficie del mouse): lasciavano un errore di 10° sul beccheggio.
  Dopo un buco (> 0,1 s) e prima di un ricentro il filtro si riassesta in fretta sulla gravità (`settle()`); sempre
  acceso darebbe scatti di 20-37 °/s.
- **Bias a occhiali indossati** (`WornBias`): se il sensore parte mentre gli occhiali si muovono può restare ~2-3 °/s di
  errore; si corregge con due finestre da 1 s che concordano e inclinazione ferma (2-9 s nelle registrazioni).
- **Freccia nel Cinema** (`shizuku/PointerLayer.kt`): disegnata dal servizio shell con SurfaceControl allo strato più alto,
  quindi sopra la barra di DeX (menu delle app e Impostazioni: atteso, non guardato dal vivo); ripiego sull'overlay dell'app.
- **Uscita dal Cinema**: `WindowManager` rifiuta la Presentation («non-suitable display», «display can not be found») se
  il fuoco globale è sugli occhiali. Prima di riaprirla `focusPhone()` riporta il fuoco sull'attività (`focusTask`).
- **Gesti** (`PadView`): 2 dita su/giù = rotella, pizzico = zoom dell'app (`injectPinch`), 3 dita su/giù = avvicina o
  allontana tutti gli schermi (`Prefs.zoomAll` → `panelDeg` 12-100°), 2 dita ferme = ricentra, tocco 2 dita = clic
  destro, tocco 3 dita = esci. Provati con `uinput` (vedi sotto).
- **Più schermi** (max 5: centro, destra, sinistra, sopra, sotto = `desktop/Place`): `DesktopSession.screens`, un display
  virtuale e una texture per schermo; quelli sopra/sotto sono inclinati verso gli occhi (`Place.stepY`); `ScreenWindows` per display; il cursore passa oltre il bordo (`DesktopSession.active`
  riceve l'input); freccia → nella barra del titolo = finestra allo schermo accanto (`moveTask`). Togliendo uno schermo le
  sue finestre passano su quello centrale. Pulsanti nell'app (uno per lato) e nella notifica; `Prefs.extras` li ricorda.
  Misurato: 60 fps fissi con 5 schermi (0 fotogrammi saltati su ~250), processore 37 °C con schermi fermi. In verticale il
  bordo trattiene il cursore (`StickyEdge`, 150 px): altrimenti puntando alla barra di DeX si scivolava nello schermo sotto.
- **Tasti volume dopo un clic** (v0.1.43): il clic sposta il fuoco globale sul display virtuale, quindi Android mandava
  Volume −/+ lì: cambiava il volume e Samsung apriva pannello e `DexTaskbarWindow` anche sul display fisico degli
  occhiali, fissi sopra al 3DoF («desktop doppio»). Ora: `shizuku/VolumeKeys` legge i tasti da `/dev/input` (solo lettura:
  Volume − sta sullo stesso dispositivo dell'accensione, **mai EVIOCGRAB**); 600 ms dopo ogni clic `focusPhone` riporta il
  fuoco sul telefono, tranne con la tastiera aperta (`mInputShown`); se il tasto è finito al sistema il volume torna com'era.
- **3DoF sopra a tutto** (`render/GlassesCover`, `shizuku/TopLayers.CoverLayer`): `mirrorSurface` della superficie 3DoF in
  uno strato di SurfaceFlinger sopra a ogni finestra del display degli occhiali; tolto nel Cinema. 60 fps invariati.
- **«＋ / － Schermo» sul desktop** (`desktop/ScreenButtons`): strati disegnati sopra alla barra di DeX (accanto a Indietro) e,
  in Recenti, sopra al «＋ Desktop» di Samsung (che aggiunge un desktop di DeX, non uno schermo negli occhiali). I clic li
  intercetta `InputSender`. Le immagini le fa l'app: nel processo shell i caratteri non ci sono («Typeface is not fully
  initialized»). Nascosti con un'app a tutto schermo. Posizioni fisse per 1920x1080 a 240 dpi.
- «＋ Schermo» apre la scelta del lato (solo quelli liberi, sparisce dopo 10 s); «－ Schermo» su uno schermo in più toglie
  quello, dal centro toglie l'ultimo aggiunto.
- **Schermata aperta due volte** (v0.1.48): se MainActivity viene ricreata, la vecchia può chiudersi **dopo** che la nuova si è
  collegata: in `onDestroy` si scollegano i callback globali solo se `current === this` (prima i pulsanti restavano muti).
- **Audio dagli occhiali** (v0.1.49, `desktop/GlassesAudio`): Samsung lascia l'audio sulla cassa del telefono finché
  `settings global external_display_audio_output` è 0; scrivendo 1 (shell) l'uscita passa subito a HDMI. L'app lo fa a
  desktop acceso solo se l'uscita è la cassa (non tocca le cuffie) e controlla l'uscita vera con
  `getAudioDevicesForAttributes`; l'impostazione **resta** anche a desktop fermo. Controllo: `dumpsys media.audio_flinger`,
  thread «Standby: no» → «Output devices». Provato con YouTube sul desktop, nel Cinema e cambiando durante il video.
- **Joypad** (v0.1.50-51, `desktop/Gamepad`): Android manda i tasti alla finestra col fuoco e, se non li usa, B vale Indietro,
  A/Start OK, Mode Home. Dopo ogni clic riportavamo il fuoco sull'app: A premeva «Ferma desktop» nascosto sotto al mouse. Ora
  app e Presentation trattengono i tasti del joypad e danno il fuoco alla finestra più in alto; con un joypad collegato il
  fuoco dopo il clic resta dove si è cliccato; a mouse aperto la pagina sotto non prende il fuoco. **Mai iniettare** i tasti del
  joypad (perdono l'id del dispositivo). Provato con un joypad `uinput` senza occhiali (v0.1.51-53: pagina aperta, mouse aperto, dopo un clic,
  menu delle app che resta aperto); un gioco vero no.
- **Servizio in primo piano** (`ui/DesktopRunService`, `specialUse`): senza, con un'altra app sul telefono Android congelava la
  nostra dopo pochi secondi e poi la chiudeva («Sync transaction while frozen»). Provato: 75 s in secondo piano, non congelata.
- **Deriva** (v0.1.50): `WornBias` impara piano anche gli errori sotto 0,7 °/s, solo nella finestra in mezzo a tre quiete. Sulle
  registrazioni con 0,3 °/s aggiunti: da 18 a ~2,5 °/min a testa quieta, 12 °/min con molti movimenti, nessun effetto se non
  sta mai ferma; senza errore può introdurre 1-4 °/min. Da misurare indossati: `files/posa.csv` (`pose/PoseLog`, 1 riga/s).
- **Salti dell'errore del giroscopio** (v0.1.61): anche a metà uso l'errore può cambiare di colpo di ~2,6 °/s (visto nel Cinema, ma la
  posa è la stessa del desktop). La v0.1.60 se n'è accorta circa un minuto dopo: voleva due finestre fisse da 1 s a testa quieta. Ora
  `WornBias` lavora su blocchi da 1/8 di secondo e accetta pause di 1,25 s se anche la gravità smentisce il giroscopio
  (`OrientationFilter.tiltError`: un movimento vero la gravità lo segue); poi `turnBack` restituisce lo scivolamento accumulato mentre
  misurava. Sulle registrazioni con salti aggiunti: riconosciuto di solito in 2-5 s, 7-12 s con molti movimenti (prima spesso mai), mai
  se la testa non si ferma; nessuna correzione falsa. `posa.csv` ha la colonna `salti`.
- **Tasti volume simulati**: `input keyevent` non basta (l'app legge `/dev/input`): serve `uinput` con i tasti 114/115,
  registrato **prima** di aprire il mouse, e un comando `delay` in coda perché il rilascio parta subito.
  Il display virtuale si fotografa con `screencap -d <id>` da `dumpsys SurfaceFlinger --displays` («Virtual Display»).
- **Gesti a più dita via adb**: `sendevent` è negato; `uinput -` con un touchscreen virtuale `"bus": "i2c"` funziona ed è
  interno (va sul telefono), con `usb` è esterno.
- Mouse aereo: il cursore ora segue sempre il telefono (`Prefs.airAlways`), la "frizione" è opzionale.
- Registrare i sensori grezzi: `adb shell am broadcast -a com.rayneodex.RECORD --ei secs 30` →
  `Android/data/com.rayneodex/files/imu.csv` (`t_ns,ax,ay,az,gx,gy,gz`).

## Cinema in 3DoF (prototipo, v0.1.52-54, da provare con gli occhiali)
L'app video resta sul display fisico degli occhiali (HDR e anticopia) e se ne muove una **copia** nel compositore:
`shizuku/SpatialLayer` (`IWindowManager.mirrorDisplay` + sfondo nero, sopra a tutto; la freccia ci sta dentro),
`render/CinemaSpatial` (a ogni fotogramma manda la posa con `moveSpatial`, oneway), `render/FlatPose` (la trasformazione affine
più vicina alla prospettiva vera, pesata sul centro della vista). Pulsante «3DoF ●/○» nel telecomando (`Prefs.cinema3dof`).
Niente `TaskOrganizer`: toglierebbe le finestre a SystemUI.
- **Provato senza occhiali**, sul display del telefono e su uno virtuale: la copia non contiene se stessa e gira nel verso giusto;
  con un video HDR di YouTube lo strato copiato resta `BT2020_ITU_PQ` con i suoi metadati e il display non cambia modo colore.
- Con una rotazione, anche minima, gli strati passano dalla GPU (`CLIENT`); con «Blocca rollio» solo spostamento e scala e
  restano all'hardware (`DEVICE`). Se sugli occhiali l'HDR si perde, è la prima cosa da provare.
- Il servizio della finestra va preso da `ServiceManager`: con `WindowManagerGlobal` la prima chiamata nel processo shell fallisce.
- **Prima lettura con gli occhiali (2026-12-21)**: parte e si muove con la testa, video a ~60 fps (2 fotogrammi saltati su 127).
  Il video era HDR (`BT2020_ITU_PQ`) ma in una finestra, non a tutto schermo: strato `CLIENT`, uscita a 8 bit (format 1) e
  `colorMode=NATIVE`, quindi in quel momento l'HDR quasi certamente **non** arrivava agli occhiali. Sospetto (non provato): gli
  angoli arrotondati della finestra, perché anche con «Blocca rollio» gli strati senza angoli erano `DEVICE`. Rileggere con il
  video a tutto schermo.
- **Difetti visti con gli occhiali e corretti nella v0.1.56**: Android scartava i clic («Dropping untrusted touch»:
  sfondo nero e freccia coprivano l'app) → la freccia è `setTrustedOverlay` e gli eventi vanno nel punto dove si vede il video
  (`SpatialLayer.place`; la copia riceve l'input e lo riporta nelle coordinate dell'app; lo sfondo nero resta apposta non fidato).
  `moveAppToDisplay` spostava l'intero «Desk» di DeX, altre app comprese, e il video restava in finestra → ora sceglie la sola
  finestra (`TaskPick`) e la toglie dal gruppo con `dumpsys activity service SystemUIService WMShell desktopmode
  moveTaskOutOfDesk <id>` (provato a mano: diventa a tutto schermo). Pulsante «Touch/Aereo» nel telecomando (`Prefs.cinemaAir`).
- **Riprovato il 2026-12-21 (v0.1.59, via adb)**: YouTube va a schermo intero da solo; clic con e senza 3DoF, 0 eventi scartati;
  «Touch/Aereo» e uscita/rientro ok; 60 fps. Con un video HDR10 a schermo intero lo strato `BT2020_ITU_PQ` è `DEVICE` (hardware) anche in
  3DoF; torna `CLIENT` quando YouTube mostra i comandi e con la testa inclinata. `colorMode` resta `NATIVE`: se l'HDR arriva davvero agli
  occhiali si può giudicare solo guardando. Aprire un video con `am start` da fuori lo rimette in finestra: uscire e rientrare.
- **Da provare con gli occhiali**: HDR a occhio, video protetti, fluidità, anticipo (`LESS_AHEAD_NS`, 12 ms, a stima),
  freccia, ricentro automatico dopo 2,5 s, latenza.
- Prova dal PC: `am broadcast -a com.rayneodex.SPATIAL --ei display 0 --ei secs 10 --ef yaw 3 --ef pitch 0 --ef roll 5`
  (`--ez straight true` = senza rotazione; senza `yaw` usa la testa vera). HDR: `dumpsys SurfaceFlinger`, dataspace e «Comp Type».
- **Deriva e tremolio solo nel Cinema** (segnalati dall'utente il 2026-12-23, corretti nel codice, **da provare con gli occhiali**; la posa della testa è la stessa del desktop):
  (1) `FlatPose` faceva una media: a 5-10° il punto guardato scivolava di 4-5 px; ora è esatto. (2) Il video seguiva il Choreographer (schermo del telefono) con un anticipo a
  stima e la stanza aveva una posa sua: ora il ritmo lo dà `AmbientRoom` con `FramePacer` sul display degli occhiali, una posa sola per tutti e due (`CinemaSpatial.frame`/`send`); con ambiente
  «spento» resta uno sfondo nero 64x36 per il ritmo. Se manca, riprende il Choreographer. (3) Con «Tieni l'orizzonte dritto» l'hardware arrotonda i bordi a pixel interi: `PixelSnap`.
  Da leggere: `dumpsys SurfaceFlinger` (il video HDR resta `DEVICE`?), «disegno ritardato» nel registro, e che lo strato della stanza dia tempi veri (`surfaceChanged` = «in misura»).
- Limiti: schermo piatto, niente prospettiva ai bordi (fino a ~35 px a 10° di lato): si vede come un leggero ondeggiare degli angoli, e toglierlo vorrebbe dire rinunciare all'HDR.

## Schermo intero in 3DoF e schermi 4K (v0.1.57-60, provati il 2026-12-21 via adb con gli occhiali collegati)
- **Schermo intero** (quattro angoli nella barra del titolo, `ScreenWindows.makeFullscreen`): la finestra copre tutto e gli altri
  schermi si spengono (`DesktopWindows.isFullscreen`). Si esce portando il cursore in alto: «In finestra». La barra di DeX sparisce
  solo se l'app chiede lo schermo intero vero (giochi, video di YouTube a tutto schermo); con le altre app resta.
- `IActivityTaskManager.setTaskWindowingMode` **non esiste più** su Android 17: `DesktopService.applyMode` usa una
  `WindowContainerTransaction` con `startNewTransition(TRANSIT_CHANGE)`. Con `applyTransaction` SystemUI non se ne accorge e l'immagine
  resta ritagliata alle misure di prima.
- DeX tiene le finestre freeform sempre sopra a quelle a schermo intero (`reorder` non basta): le altre si riducono a icona e tornano
  all'uscita o alla chiusura (`bringBack`).
- **Mai** `WMShell desktopmode moveTaskToDesk` con un desk inesistente: fa cadere SystemUI e blocca il telefono. Sui nostri schermi
  virtuali non ci sono desk.
- **Puntatore**: nel 3DoF non si disegna dopo 2,5 s fermo; un tremolio sotto 4 px non lo richiama (`IdleHide`). Provato.
- **4K** (`Prefs.deskSize` = `SIZE_4K`, non di serie, vale dal prossimo avvio del desktop): l'app ragiona sempre in misure «logiche»;
  `DesktopSession.scale` (1 o 2) si applica solo parlando col sistema. Lo shader legge 4 punti per pixel, perché le texture dei
  display non hanno mipmap. Misurato con 5 schermi e un video a tutto schermo: 60 fps, 0 saltati su 127, ~700 MB, processore 43 °C,
  superficie 37 °C dopo pochi minuti. Un gioco vero e un uso lungo no.
- **Grandezza di DeX** (v0.1.63, `DesktopSession.prepare`): barra (56 px), menu delle app, pannello rapido e icone sono in pixel fissi a
  qualsiasi densità. Nel launcher la misura è `dimensione / density * TaskbarScale` (`getB2BDensityDimension`), e `TaskbarScale` si cambia
  solo con un permesso `signature|privileged` o con Knox (`DexManager.setDexTaskBarSize`, licenza aziendale): non percorribile. Quindi
  crescono solo con **meno pixel**: «Barra e icone di DeX» = grandi (1600x900, +20%, di serie fino al 2026-12-25, ora 2K), normali (1920x1080), piccole (4K, la metà:
  nel menu i nomi diventano «1…»). A 1360x765 il menu delle app esce dallo schermo. Prezzo delle icone grandi: un po' meno nitidezza.
- «Finestre e testi (DPI)» (`Prefs.deskDpi`, 100/125/150%) ingrandisce il contenuto delle app, non barra e icone; alzandolo i nomi nel
  menu delle app si accorciano. `WIDTH`/`HEIGHT` non sono più costanti: le posizioni vanno calcolate dai bordi. In Recenti il
  «＋ Desktop» di Samsung invece cresce con i DPI e il suo centro sta al 6,85% dell'altezza (`ScreenButtons.layout`).
- Per guardare DeX a una risoluzione qualsiasi senza toccare l'app: `scrcpy --new-display=3840x2160/480 --no-playback --no-audio
  --record=x.mkv --time-limit=13`, poi `screencap -d` del display «scrcpy».
- **Barre nascoste da Android**: Impostazioni, «Apri con», finestre dei permessi e blocco schermo nascondono le finestre sovrapposte delle app su
  **tutti** gli schermi, finché restano aperte. Dal vivo (v0.1.93) un «Apri con» rimasto aperto ha tolto ogni barra per oltre 2 minuti, senza più modo di
  chiuderlo. Ora `DesktopWindows.checkConcealed` se ne accorge (`dumpsys window RayNeoDesk-overlay`, ~40 ms ogni 0,6 s) e `ScreenWindows.syncLayers`
  fa disegnare le stesse viste al servizio (`showBars`, `SpriteLayer`); mouse e dita ci arrivano da `InputSender` → `take`. Non è di serie perché
  quegli strati stanno sopra anche al menu delle app di DeX. Provato (v0.1.94) col touchpad, con Impostazioni e «Apri con» aperti: tutti i comandi tranne
  schermo intero e «schermo accanto»; con le mani no. Prove via adb: il dito fermo 0,45 s sul touchpad è già un trascinamento.

## Ramo `hdr-ambiente-6dof-3d` (2026-12-21): provato in parte con telefono e occhiali il 2026-12-22 (v0.1.76-77)
- **Provato con gli occhiali collegati, non indossati**: 3DoF, disegno ritardato (margine 8-10 ms, 125 fotogrammi su 126 a 60 fps), stanza
  attorno al video, Cinema automatico dallo schermo intero e ritorno in finestra, «3DoF» acceso e spento, schermo intero di un'app normale.
- **Ancora da provare**: 3D e 3D dal 2D (tasti degli occhiali), 6DoF e mani (permesso della camera, persona davanti), avvio senza Shizuku.
- Difetto corretto nella v0.1.77: dentro a `GLSurfaceView(context).apply { }` il nome `display` è quello della View (nullo prima
  dell'aggancio), non quello della Presentation: con gli occhiali il 3DoF non partiva mai.
Idee prese dal confronto con Pocket XR (GPL-3.0) ma **riscritte da zero**: non copiarne il codice, questa repo non è GPL.
- **Disegno ritardato** (`render/LateDraw`, `FrameTimes`, `cpp/frames.c`): i tempi veri (ritiro e comparsa) vengono da
  `EGL_ANDROID_get_frame_timestamps`; il thread OpenGL dorme fino a poco prima del ritiro. Margine adattivo, si sospende da solo se i
  ritardi sono troppi. Con i tempi veri `predictionMs` è solo un ritocco attorno a 35. Interruttore `Prefs.lateDraw`; stato in Dettagli tecnici.
- **Orologio degli occhiali** (`pose/DeviceClock`): contatore a 32 bit a offset 40, unità misurata all'avvio; se irregolare si usa l'arrivo.
  Sugli Air 4 Pro: scatti da 100 µs, regolari (2026-12-22). Prima rinunciava per sempre dopo 5 incidenti (pacchetti ripetuti, pause di
  lettura). `RECORD` scrive in coda a ogni riga le 8 parole del pacchetto da offset 32.
- **Video a schermo intero → Cinema** (`desktop/VideoWatch`, `Prefs.autoCinema`): lettore che nasconde le barre (`dumpsys window windows`,
  «Requested non-default-visibility types») o app video messa a schermo intero dalla barra del titolo. L'app si sposta senza riavvio
  (`moveOnly`) e torna in finestra all'uscita, o da sola quando il lettore lascia lo schermo intero (`Leave`). Provato con YouTube: la riga
  del dumpsys su One UI c'è e lo spostamento riesce. Se il Cinema non può partire (`VideoWatch.rearm`) si riprova. Da verificare: i browser.
- **Grandezza nel Cinema** (`Prefs.cinemaDeg`): due mani che pizzicano e si allargano (`hands/Stretch`, `HandInput.gripping`), due o tre dita sul telefono,
  ⊕/⊖ nella prima pagina dell'Holo Desk. Solo con il 3DoF del Cinema acceso; all'app video quei gesti non arrivano. Chiesto dall'utente, che non trovava i
  comandi nascosti in «Vista».
- **HDR «rimasto acceso» tornando sul desktop** (letto il 2026-12-22): YouTube, passato dal display HDR degli occhiali, continua con il flusso HDR anche
  nella finestra (strato `BT2020_ITU_PQ` sul display virtuale) e SurfaceFlinger lo converte in SDR. Il desktop resta SDR. All'utente piace: non toglierlo.
- L'utente ha poi precisato che era più ricco **tutto il desktop**, non solo il video. Ipotesi: gli occhiali restano in modalità HDR dopo il video (né SurfaceFlinger né
  il modulo grafico Exynos dicono in che modalità è il collegamento). `render/HdrVeil` (`Prefs.colors` = HDR) lo tiene acceso con uno strato trasparente BT.2020 PQ
  agganciato alla superficie 3DoF; «Vivaci» è invece un ritocco nello shader. Via adb: `RECORD --ei colori 0|1|2`.
  **Provato dall'utente (v0.1.101): «da hdr a normale non cambia niente ma quando esco da un video hdr cambiano»**. Lo strato era `DEVICE` ma con `hdr metadata types=0`
  (il video di YouTube ha 2): i dati passati con `eglSurfaceAttrib` si perdono. Ora è un buffer P010 1920x1080 BT.2020 PQ limitato, opacità 1/255, con i dati HDR
  messi da `cpp/hdr.c`. Controllo: `dumpsys SurfaceFlinger`, riga `RayNeoHdr`, `hdr metadata types` diverso da 0 e «Comp Type» `DEVICE`. Poi giudica l'occhio.
- **Video dimostrativi**: `RECORD --es giro 0:0:0,3:25:0` muove una testa finta (`pose/HeadTour`: secondi:destra:alto).
- **Stanza** (`render/AmbientRoom`, `shizuku/VideoColors`, `Prefs.ambient`): strato SDR 960x540 dell'app sotto alla copia del video; colori
  con `captureLayers` (per riflessione) 8 volte al secondo. Shader eseguiti in un browser. Misurato (2026-12-22): con la stanza
  accesa il video HDR10 di YouTube resta `DEVICE`, e lo strato della stanza pure; a occhio non ancora giudicato. Se l'HDR si perde: ambiente «spento». `Prefs.cinemaDeg` = 33°, separato dagli schermi del desktop.
- **6DoF da seduti** (`pose/FaceCamera`, `SeatTracker`, `Prefs.seatLevel`): rettangolo del viso dalle statistiche di Camera2 (nessuna
  immagine letta), rotazione tolta con i sensori del telefono, perno al polso a 12 cm. Risposta veloce dal modello del collo. Da verificare:
  che il viso si veda con gli occhiali addosso e col telefono poco inclinato (percentuale nello stato).
- **6DoF col telefono in mano** (`Prefs.phoneInHand`, `pose/HandSplit`, chiesto dall'utente: «6dof con il telefono in mano come trackpad senza hand tracking»): la
  camera vede solo la distanza viso-telefono; chi si è mosso lo dicono gli accelerometri di occhiali e telefono (Kalman, velocità azzerate da fermi). In
  simulazione, spostando solo il telefono: da 6,5 a 1,3 cm di errore; muovendoli insieme di continuo da 7,7 a 4,3. Vale solo a mani spente e con i sensori degli
  occhiali attivi, sempre con la camera frontale. Riquadro «Touchpad con 6DoF» in Inizio e nell'Holo Desk. Da provare indossati: rumore vero, colpetti del dito, ritardo.
- **6DoF che si perdeva** (v0.1.101, «lo schermo perdeva il tracking spesso»): a testa ferma e dritta, col telefono 65 cm sotto al viso, la camera lo riconosceva nel 2-30%
  delle immagini e a ogni buco gli schermi tornavano al centro. Ora: perso il viso si resta dov'era (`SeatTracker.offset`), si torna piano solo dopo 20 s; e quando la camera
  non lo vede lo cerca `pose/FaceFinder` (MediaPipe BlazeFace, 230 KB, mai con le mani accese). Nel registro «riserva N» = quante volte ha servito. Da provare dal vivo.
- **3D sull'S26 Plus: gli occhiali restano neri** (2026-12-22). Passando al 3D si ricollegano e il telefono offre solo 640x480: scarta il 3840x1080
  (sotto Android, dove l'app non arriva). `MainActivity.check3d` avvisa e scrive nel registro l'EDID. Succede anche su altri telefoni.
- **3D** (`render/Stereo`): a 3840x1080 una vista per occhio, IPD 63 mm, ottica a 6 m (stima); «Video 3D» divide il video a schermo intero.
  In 3D il Cinema automatico è spento e il Cinema dal pulsante mostra l'immagine intera, senza 3DoF.
- **3D dal 2D** (`render/DepthEngine`, `DepthMap`, `DepthCapture`, shader in `SpatialRenderer`): solo con gli occhiali in 3D. Rete MiDaS v2.1
  small (MIT, 66 MB, scaricata da `scaricaModello` con impronta), 256x256, scheda grafica con ripiego sul processore; provata su immagini
  vere con lo stesso shader in un browser. Una stima alla volta, soprattutto sullo schermo attivo; altri schermi a turno. Non vale per il
  Cinema (lo strato del video non passa da OpenGL) né per i video protetti: lì c'è il 3D degli occhiali.
  **Sul desktop la profondità è dolce** (`DepthMap.soften`, `uSoft`, 2026-12-29): con gli occhiali finti in 3D, nell'occhio destro lo sfondo era strappato e un'icona finiva sotto a quella accanto,
  perché la rete prende il nastro dello sfondo per un oggetto vicino. Ora fuori dallo schermo intero i bordi sono larghi e la pendenza ha un tetto (`SLOPE`): nessun punto scavalca quello accanto, anche su
  «forte». Video e giochi a schermo intero tengono la mappa netta. Visto sul PC con lo shader dell'app e una profondità finta, più i test; sul telefono e a occhio ancora no.
- **Avvio senza Shizuku** (`shizuku/SelfStart`, `AdbLink`, `HelperMain`, `HelperProvider`): associazione al debug wireless col codice nella
  notifica, poi `app_process` come shell; il servizio resta vivo ad app chiusa e si riprende da una porta locale con un segreto. Dopo un
  riavvio l'app riaccende da sé il debug wireless (serve il Wi-Fi e `WRITE_SECURE_SETTINGS`, dato dal servizio). Registro:
  `/data/local/tmp/rayneodesk.log`. Shizuku resta come ripiego. Da verificare tutto: associazione, consegna del servizio, ripresa.
- Compilare un ramo senza Release: `gh workflow run build-apk.yml --ref <ramo>`.

## Mani, Holo Desk e interfaccia nuova (2026-12-22, stesso ramo): Holo Desk, tastiera e pagine provati, **mani mai provate**
- Provato il 2026-12-22: Holo Desk da ☰ e da Inizio, tastiera negli occhiali col touchpad (numeri e chiusura con ✕; il clic destro per chiudere no), pagine nuove.
- **Mani** (`hands/`): MediaPipe HandLandmarker. Richiesta dell'utente (2026-12-22): **si deve poter fare tutto con le mani, senza altri
  dispositivi**; ogni funzione nuova va resa raggiungibile da un gesto o dall'Holo Desk.
- **Puntatore = mouse** (`HandMouse`, dalla v0.1.90): conta lo spostamento delle nocche, non dove punta il dito. Niente allineamento né viso; pugno =
  come alzare il mouse. Il raggio occhio → indice (`HandAim`, `Prefs.handMouse` spento) tremava di gradi quando la mano copriva il viso, e in
  prova dal vivo non si riusciva a cliccare.
- **Mira assistita** (`SnapTargets`, chiesta dall'utente): il puntatore si aggancia al riquadro cliccabile più vicino, con isteresi. I riquadri li
  legge il servizio shell con `UiAutomation` (`ScreenTargets`), solo a mani accese e solo le posizioni, mai i testi.
- **Pizzico**: la camera spesso non vede le dita toccarsi (minimo 0,26-0,36 lunghezze di mano), quindi vale anche la chiusura netta rispetto a
  quanto erano aperte. Il bersaglio si blocca quando le dita cominciano ad avvicinarsi (`HandPose.closing`) e il tocco va lì (`pressAt`).
  A mano rilassata l'apertura è 0,45-0,55: la prima versione (v0.1.90) ci cliccava da sola, 32 volte in 70 s. Ora mediana di 3, due letture di
  fila, riapertura obbligatoria, mano ferma e in vista da 0,6 s: ripassando la stessa prova, 14. Provata dal vivo (v0.1.91): nessun clic da solo in
  40 s, ma un pizzico da 1,39 a 0,48 perso: da dita spalancate ora la soglia sale fino a 0,52, e se le dita restano socchiuse non è un clic.
- **Mai pressioni lunghe con le mani**: il clic parte riaprendo le dita (`HandInput.tap`), il dito si appoggia prima solo per trascinare o con due
  mani. Una pressione lunga apriva il menu dell'icona e il clic dopo ha premuto «Rimuovi» (v0.1.90: cartella tolta dal desktop dell'utente).
- **Icone e cartelle di DeX si rimettono via adb**: il registro di `HoneySpace.DataCache` elenca posizione e contenuto (`init items`, `deleteItem`);
  `input -d <display> draganddrop` dalle Applicazioni al desktop, e `uiautomator dump --windows` per leggere dove sta tutto.
- **Camera** (`Prefs.cameraSpot`, `hands/CameraSpot`): frontale davanti, posteriore davanti (telefono girato), posteriore addosso (guarda in
  avanti: niente viso, occhi stimati 30 cm sopra alla camera, vista allargata con `CONTROL_ZOOM_RATIO`, touchscreen bloccato tranne tre dita).
  Verticale, orizzontale e capovolto li decide la gravità (`PhoneTurn.quarter`), **non** la rotazione dello schermo, che è bloccata. Tutta la
  catena punto → camera → immagine → angoli è provata nei test per 3 posizioni x 6 rotazioni x 2 inclinazioni. Vale anche per il 6DoF.
- **Gesti** (`HandPose.Sign`): pizzico = tocco vero (`injectTouch`), due mani = due dita, V (0,45 s) = clic destro dove si mirava prima del
  gesto, tre dita (0,6 s) = Indietro, pugno vero e fermo (1,2 s, partendo da mano aperta) = Holo Desk, due pugni = ricentra. **Mai il palmo aperto**: è la posa di chi punta, il menu si apriva da solo
  (2 volte in 40 s anche con 1,1 s, dita dritte e mano ferma, v0.1.91) e il puntatore si fermava a tratti. Un tocco fuori dal menu lo chiude e arriva sotto.
- **Tastiera negli occhiali** (`HoloKeys`, `HoloDesk.showKeyboard`, `desktop/Typing`): si apre quando Android apre la sua sul telefono, o dal
  menu. Sta sotto allo sguardo e non blocca il desktop quando si usano le mani. Con mouse o touchpad invece prende lei il puntatore (`HoloDesk.modal`): prima non si premeva
  né si chiudeva. Accenti = tasto morto + lettera, da verificare.
- **Mani e 6DoF vogliono schermi fermi** (`PoseHub.follows`): con «Lo schermo mi segue» la mira scappava e il 6DoF era azzerato, senza dirlo.
  Ora quell'opzione va in pausa da sola. Provato dall'utente il 2026-12-22 (v0.1.78) con l'opzione accesa: «non funziona» per entrambi.
- Il registro dice ogni 3 s dove si fermano le mani («mani: ...») e ogni 5 s il 6DoF; sotto al cerchio c'è scritto cosa vede la camera.
- **Velocità delle mani** (`HandTracker`, `HandBoost`): misurate 41-48 immagini al secondo senza mano e 39 con la mano (erano 8-9). Camera a 60
  fissi, due immagini in lavorazione insieme, thread delle reti segnalati a `PerformanceHintManager` (senza, i nuclei stanno a un terzo della
  velocità). Reti da una mano e da due separate: quella da due rifà la ricerca dei palmi a ogni immagine se ne vede una sola. MediaPipe sulla
  scheda grafica si blocca oltre 15 s e lascia un thread al 97%: non riprovarci. Il puntatore scorre fra un'immagine e l'altra (`easeCursor`).
- **Visi a 60 al secondo**: sull'S26 Plus la camera li trova (95-99%). `FaceCamera.rhythm` lo riverifica su ogni telefono (registro: «visi a 60»).
- **«Perde la mano» anche se è vista nel 100% delle immagini**: erano destra e sinistra di MediaPipe che si scambiano (ora ogni mano si riconosce
  dalla posizione, `HandInput.match`), gesti letti con le dita rilassate (ora valgono solo a mano ferma, `Sign.still`) e l'occhiata per la
  seconda mano. Nel registro confrontare «mano in a su b» con «gesto ...» prima di dare la colpa alla camera.
- **Mira a raggio** (solo con `handMouse` spento): il puntatore non esce dalla vista, e spingendolo contro il bordo l'allineamento si corregge da solo (`HandAim.nudge`).
- **Tarare i gesti**: `--ei mani 40` registra i punti delle mani in `mani.csv`, da ripassare in `HandPose` sul PC.
- **Diario** (`pose/Trace`): a mani accese scrive `mani-diario.csv` in Android/data/com.rayneodex/files (la volta prima in `-prima.csv`). Righe
  `m,` = mano (ms, id, apertura, chiusura/pizzico, gesto, attesa, distanza, puntatore in gradi e pixel, agganciato/menu), `v,` = viso (ms, x, y, z, coperto).
- **6DoF**: ricentro mediato su 12 immagini, fermo mentre il telefono gira, ritorno lento al centro dopo 12 s; spostamento x1,5 (naturale) o x2,5, il collo
  resta a misura vera. Con la mano davanti al viso il rettangolo salta di 10-15 cm: `SeatTracker.hold` tiene fermo finché lo copre (fermarsi solo
  sui salti faceva «impazzire» il 6DoF). Col puntatore a mouse la mano può stare bassa, così il viso resta libero.
- **Camera sbagliata** = né mano né viso, e il 6DoF si ferma: «Mani» chiede ogni volta dove sta il telefono, e dopo 6 s senza vedere nessuno si
  prova l'altra camera (`FaceCamera.onBlind`).
- **«Piano piano impazzisce tutto»** (letto dal vivo il 2026-12-22, dopo 10 minuti di mani, 5 schermi e video): superficie a 44°, livello termico 2,
  processori a 1,3-1,5 GHz invece di 2,8-3,8; mani da 40 a 23 immagini al secondo, sensori degli occhiali da 495 a 465. Rimedi (provati solo nei test):
  `Heat` (a caldo camera e mani a 30 fissi), senza mani in vista 12 occhiate al secondo e camera a 30 senza riaprirla (`FaceCamera.pace`), 16 `UsbRequest`
  in coda, priorità dei thread: sensori > disegno > mani (prima il disegno negli occhiali veniva dopo le reti delle mani).
- **Correttore della deriva che sbaglia** (`WornBias`): 13 correzioni in 8 minuti, spesso annullate subito dopo, perché girarsi piano somiglia a un errore. Ora
  serve un secondo indizio uguale dopo 2 s (6 s se è piccolo) senza smentite; in simulazione da 48 falsi in 2 minuti a 0, e un salto vero si trova in ~6 s.
- **Testa ferma = immagine ferma** (`StillHold`, chiesto dall'utente): a testa quieta l'imbardata torna piano dov'era. La media va presa su 2 s: con 1 s il
  respiro sbloccava tutto. Anche il 6DoF: il ritorno al centro dopo 12 s ora aspetta un movimento della testa, prima sembrava una deriva.
- **Scorrere col polso** (`WristScroll`, chiesto dall'utente): pizzico tenuto e mano piegata in su o in giù = rotella continua, più è piegata più va veloce. Se si sposta il polso
  è un trascinamento. Da tarare sulla mano vera (soglie 13° e 8°).
- **Pizzichi persi** (letto dal vivo il 2026-12-22, v0.1.94-98): su 31 chiusure nette 10 prese; poi molte di quelle prese diventavano trascinamenti, perché chiudendo le
  dita la mano si sposta di 100-110 px e la soglia era 60. Ora `HandPose.dip`/`flick` riconosce il colpetto veloce (le dita si avvicinano di colpo e si riaprono, mano
  ferma, medio fermo) e la soglia è 130 px su un'icona agganciata, 80 altrove, infinita sui nostri pulsanti. Da rileggere nel registro: «pizzico veloce».
  Con la v0.1.101: 8 presi, 4 persi, tutti a mano immobile e con le dita viste chiudersi solo al 58-65%. Ora a mano ferma basta il 68% (`LOOSE`); chi viene scartato lo
  dice nel registro («pizzico scartato» e perché).
- **Profilo «Light» del telefono** (2026-12-22, un minuto di mani): 41 immagini al secondo contro 43 con Standard, 44 ms contro 39; sensori sempre a 497 Hz. Calore 1 invece
  di 2, ma la prova era più corta: non è un confronto pulito.
- **Prova della v0.1.104** (letta il 2026-12-22): 26 pizzichi veloci scartati in 8 minuti, quasi metà per 2,0-2,8 cm di spostamento con le dita chiuse nettamente; mano
  rilassata vicino al telefono (22-33 cm) presa 11 volte per un pugno, con il menu che si apriva e chiudeva; clic partiti appena la mano ricompariva. Ora: limiti
  incrociati in `dip` (3,5 cm solo se il resto è netto), pugno vero (`HandPose.curl`) e una volta sola dopo una mano aperta, niente clic nei primi 1,3 s
  (0,4 se era sparita da poco). Nel registro «al bordo N» = mano che sta uscendo dall'immagine; nel diario righe `f,` = mano vista ma chiusa. Da provare dal vivo.
- **Audio «muto» dagli occhiali**: l'uscita era giusta ma il volume HDMI era 5 su 15 (-30 dB). Android tiene un volume per ogni uscita; l'Holo Desk ora lo mostra.
- **Sfondo nero**: gli schermi virtuali usano lo sfondo della Home del telefono; un tema scuro o ad alto contrasto lo cambia anche negli occhiali.
- **Comandi alle finestre in ritardo** (visto il 2026-12-22 girando le demo, 5 schermi): agganciare una finestra ci metteva 13 s. `ScreenWindows.refreshNow` metteva in coda una
  lettura ogni 400 ms per schermo sullo stesso thread dei comandi, più in fretta di quanto finissero. Ora una sola lettura in attesa per schermo e `CommandFirst` fa passare
  prima i comandi. Rimisurato (v0.1.107, 5 schermi): agganciata entro 0,02 s dal rilascio. Corretto anche «doppio tocco e tieni» sul titolo: ingrandiva al secondo tocco invece di trascinare.
- **Un'app non si apre dal desktop** (2026-12-22, un'app di giochi in streaming): aveva già una finestra sul telefono, e aprendola dal desktop richiamava quella; 0,6 s dopo `refocus` riportava davanti la nostra app
  e la nascondeva. Ora `bringStray` (`bringFromPhone`, `PhoneStray`) la porta sullo schermo del cursore. Un'app lenta va poi ridimensionata di nuovo (`ScreenWindows.settle`).
  Provato (v0.1.107) dal menu delle app col touchpad: mezzo secondo dopo il clic era negli occhiali, sotto la sua barra.
- **Desktop nero dopo 30 s con un'altra app davanti sul telefono**: lo standby del telefono spegne anche i display virtuali. `DesktopRunService` tiene lo schermo acceso al minimo (blocco attivo, i 30 s non ancora aspettati).
- **Colori «super carichi» con HDR** (2026-12-22, v0.1.107): il velo come video ora arriva davvero. `colorMode` del display resta `NATIVE`: ipotesi, gli occhiali leggono i
  valori sRGB nella gamma BT.2020. «HDR» ora corregge al 70% nello shader (`HdrVeil.wide`, `uWide`); «HDR forte» = come prima. Da giudicare a occhio.
- **Giochi a schermo intero → Cinema** (chiesto dall'utente; prima solo app video e browser): finestra a schermo intero che nasconde la barra di stato
  (`VideoWatch.isGame`). Un gioco in streaming può non dichiarare `density` in `configChanges`: passando dal desktop (240) agli occhiali (160) Android lo riavvierebbe. Quindi
  `GlassesSize` dà agli occhiali le misure del desktop (`wm size`/`wm density -d`) e le rimette quando il gioco è tornato; il valore di prima sta in `Prefs.glassesDpi`. Da provare dal vivo.
- **Pizzichi presi per pugni** (letti nel diario, v0.1.107: 3 clic, 5 scartati): chi pizzica in fretta raccoglie tutta la mano (dita a 0,07, clic annullato). `HandPose.curled`: vale se si riapre
  entro 0,45 s senza spostarsi di 3 cm. E dopo la ricomparsa bastano 0,6 s invece di 1,3 se la mano è rimasta ben aperta (`calm`). Nel registro: «come un pugno». Da provare dal vivo.
- **Giochi a 1440p** (chiesto dall'utente: «4k hdr», «oppure 1440p»; `Prefs.game1440`): sul desktop il servizio in streaming vedeva 1600x900 senza HDR e mandava quello. La sua app per telefono offre al
  massimo 2560x1440 (niente 4K). `MainActivity.fitGlasses`: gioco non ancora avviato = occhiali a 2560x1440 con la densità del desktop; partita in corso (nasconde tutte e due le barre) =
  misure del desktop, perché il flusso è già deciso. Misurato in una partita di 9 minuti sul desktop: 59,9 fotogrammi al secondo, superficie 42 °C, batteria -5% in 10 minuti, con mani e
  6DoF accesi per niente: ora senza mano in vista 4 occhiate al secondo (`Cinema.game`). Da provare dal vivo: 1440p davvero scelto, HDR (il gioco deve prevederlo), calore, rientro sul desktop.
- **Licenza**: tutti i diritti riservati (`LICENSE.md`), mai chiamarla «open source». Ogni libreria o modello nuovo va in `docs/THIRD-PARTY.md` col testo in `docs/licenses`; `copiaLicenze` li mette
  nell'APK (Guida → Licenze). Ogni push su `main` che tocca altro oltre a `*.md` e `docs/` pubblica una Release.
- **Girare le demo**: pagine finte servite dal PC (`adb reverse`), aperte in schede senza barra (`--esn android.support.customtabs.extra.SESSION`), testa finta (`giro`),
  `screenrecord --display-id` degli occhiali; il touchpad si guida con `input -d 0 swipe` (1,36 px per px a 400 px/s) e `draganddrop`.
- **Aggancio meno forte** (`Prefs.snapLevel`, chiesto dall'utente): di serie «leggero» (14 px dal bordo, dentro all'icona ci si muove a metà velocità).
- **Non aprire finestre né installare mentre l'utente prova**: controllare prima il registro («mano in ...», viso) e chiedere.
- **Aggancio più morbido** (chiesto dall'utente il 2026-12-29: «devo spostare tanto la mano», «più facile da disagganciarsi»): si sommavano puntatore lento nei movimenti piccoli, metà velocità dentro
  all'icona e 26 px di presa oltre il bordo. Ora si arriva prima (`HandMouse`), verso il bordo il puntatore segue la mano e la presa svanisce se la mano si muove (`SnapTargets.pick`, `speed`). In simulazione: icona
  accanto con 1,0 cm invece di 1,7, quarta con 3,6 invece di 5,6, da fermo stabile. A dita chiuse (`touching`) resta la velocità di prima: pizzicando la mano si sposta, e un clic diventerebbe un trascinamento.
- **Clic decisi dall'immagine** (2026-12-29, v0.1.140 provata al petto: «clicca quando non clicca e non clicca quando clicco»). Dal diario: nei pizzichi veri la distanza fra le punte nell'immagine (`flat`) crolla
  (0,43 → 0,07), in quelli partiti da soli no (0,29 → 0,25), mentre quella nello spazio (`gap`) scende in tutti e due. Ora `HandPose.contact` vuole un crollo sotto al 55% del solito (`usual`, ultimi 0,9 s); se è
  netto vale anche con la mano in movimento; il clic parte appena le punte si separano nell'immagine (~0,2 s prima); dita rilassate a 0,42 riarmano. Ripassata la prova: via i 5 sospetti, recuperati 3-4
  persi (quali fossero voluti è dedotto dai numeri, non detto dall'utente). I casi veri sono in `HandsTest`. Senza immagine (`tips` < 0) o con le punte già una davanti all'altra resta la logica di prima.
- **Movimento a scatti** («come se mancassero frame»): la mano era vista nel 100% delle immagini, ma sono 28 al secondo (ARCore offre solo 30) e il disegno inseguiva a strappi. `Glide` disegna fra due letture vere,
  all'ora dello scatto: in simulazione scatti da 4,7 a 2,0 px per fotogramma, stesso ritardo. Vale per puntatore e sagoma; non per la freccia nel Cinema. Anche Quest di serie legge a 30 e Apple da 30 è passata a 90
  stimando le posizioni. Il diario ora scrive ogni immagine, con in più medio, posizione della mano e velocità.
- **Scorrere con le mani** (2026-12-29, v0.1.141 provata al petto: «ho provato a scorrere più volte con molti errori»). Dal diario, 9 pizzichi: (1) **la mano usciva dal bordo alto dell'immagine** 14 volte su 16 (`y/z` oltre
  -0,5), a ogni colpo: ora il dito si alza mentre corre e la pagina continua da sola, e dopo due uscite si legge «Abbassa un po' la mano»; (2) `WristScroll` teneva tutto fermo fino a 0,6 s per capire: ora la pagina segue subito
  le dita, e il polso prende il comando solo se resta piegato 0,15 s; (3) soglia 45/60 px invece di 80/130, contata dopo 100 ms di assestamento (`PinchTouch.settleNs`), e trascinando la velocità è quella del puntatore;
  (4) raccogliendo la mano il pizzico si annullava come pugno: se nell'immagine le punte si erano toccate, resta; il menu parte lo stesso se il pugno è fermo.
- **Da dove venivano gli scatti** (2026-12-29, v0.1.142: «troppi scatti troppo male»): **le due reti che leggono le immagini a turno** (`HandTracker.ones`) mettono la mano 2-4 mm più in qua o più in là, quindi la posizione
  zigzaga a ogni immagine (nel diario i passi si somigliano a distanza 2 e non a distanza 1). Lo ingrandivano: filtro a 0,5 Hz sotto gli 11 gradi/s che poi recuperava di colpo, guadagno deciso dal singolo passo, previsione a metà,
  salti dell'aggancio, gesto «V» che fermava il puntatore. Ora: media di due letture di fila (`HandMouse`, sagoma), datata a metà (`One.at`); filtro da 4 Hz; velocità su 0,1 s; anticipo 15%; aggancio che entra
  piano (`HandFlow` ox, oy) e mai sopra i 20 gradi/s. Ripassando le due prove con tutta la catena: velocità sbagliata dal 136% al 29% e dal 101% al 27%, ritardo da ~100 a ~140 ms. Nel registro ora
  «disegno … al secondo con … ritardi». **Prima di toccare filtri: guardare le letture grezze, non solo simulazioni.**
- **Mezza mano** (2026-12-29, v0.1.143: «ancora inusabile»): il disegno andava a 60 pieni e i filtri reggevano, ma **al petto con ARCore la mano era intera solo nel 6% delle immagini** (20% e 53% nelle due prove prima):
  l'obiettivo normale, col telefono in verticale, vede ±0,55 per lato e la mano destra sta a 0,45-0,66. Le dita fuori dall'immagine la rete le inventa, e nessun filtro rimedia. Ora `pose/WideEye`: ARCore con
  `SharedCamera` e, insieme, il grandangolo (camera fisica 2, ±0,92 x ±1,23) per le mani. Google non lo garantisce: se il telefono rifiuta o non arrivano immagini si torna all'obiettivo normale e si legge «Porta la mano più
  al centro» (`HandInput.cutOff`). Domanda al telefono senza installare né accendere la camera: `CLASSPATH=<apk> app_process / com.rayneodex.pose.WideEye`. **Prima di toccare i filtri: `al bordo N` nel registro.**
  **Non è bastato** (v0.1.145, «non va ancora bene»): con ARCore aperto **Samsung ritaglia il grandangolo alla vista dell'obiettivo normale** (misurato: scala 0,99). `WideEye` e la misura `LensCheck` sono stati tolti: forzare la
  vista larga insieme ad ARCore (uscite vincolate a due obiettivi fisici) **ha riavviato il telefono**. Non riprovarci. In orizzontale al petto l'utente non riesce a usarlo: non riproporlo.
- **Mani ripensate** (2026-12-29; l'utente: «ripenserei a tutto», poi «unire la mira assistita che avevamo prima di stamattina con i movimenti della testa… non rinunciare completamente all'hand tracking»). **Solo test e diari
  ripassati, mai provato con gli occhiali.** La posizione della mano balla di 1,5-3,4 mm a lettura anche quando è intera, e 1 cm vale 2 gradi: come mouse da sola parte da una misura troppo rumorosa.
  - **Testa e mano** (`HandInput.headLed`, `HeadAim`, `Prefs.headAim`, di serie anche per chi aggiorna): la testa porta il puntatore, la mano lo ritocca a metà velocità (`FINE`) e solo oltre 0,6 gradi (`SLACK`), poi pizzica, trascina e
    scorre. Senza sensori degli occhiali fa tutto la mano come prima. Senza mani in vista lo porta `HeadPointer` (`headAlone`). Sui diari veri, a mano quasi ferma, il puntatore fa da 2 a 14 volte meno strada al secondo.
  - **Aggancio**: `SnapTargets.MEDIUM` = quello di prima del 29 (di serie), `SOFT` = quello del 29.
  - **«Mani» = camera solo per le mani**, a vista larga e fino a 60 al secondo; niente ARCore, quindi niente passi (`MainActivity.steps`/`seat`). «6DoF camminando» resta passi + mani, a vista stretta. Il centro si riprende quando il
    telefono sta in piedi al petto (`FaceCamera.onChest`), con una vibrazione.
  - **Prova dei pizzichi** (`PinchDrill` = conti, `ui/DrillCoach` = voce e suoni; Impostazioni → Mani, o `RECORD --ez pizzichi true`): anche senza occhiali. Lascia `prova-pizzichi.txt` e `prova-pizzichi.csv` (punti della mano più ciò
    che era stato chiesto): **le soglie di `HandPose` vanno tarate su quello**, non più sui clic dedotti dal diario.
  - **Primi risultati veri** (0.1.149, telefono al petto, senza occhiali): 10 pizzichi su 12, **0 di troppo in 12 s di mano in movimento**, prese tenute 1 su 5 (la mano è stata abbassata dopo la prima, e la prova continuava a
    suonare: ora aspetta e avvisa, `Cues.lost`). La presa tenuta però si spezzava di continuo: vicino alla camera la rete prende le sole **dita per una seconda mano**, metà più piccola e nello stesso punto, e le due si
    alternavano. `GhostHands` le scarta e svuota la rete che le segue (`Lane.flush`); registro: «fantasmi N». Ripassando la prova: una presa sola invece di tre, i 10 colpetti restano. **Dal vivo ancora no.**
  - «Al bordo» 64% era quasi sempre il solo **polso**: le dita erano fuori nello 0-1%. Avviso «al centro» e rilascio della presa ora guardano le dita (`Hand.cut`). Le soglie di `HandPose` non sono state toccate.
  - **Da seduti, camera frontale** (v0.1.150, «completamente rotta»; letto nel diario, corretto **solo nei test**): a testa ferma la mano portava il puntatore da -17 a +8 gradi; ora lo ritocca al
    massimo di 4 gradi e per niente se corre (`HeadAim.nudge`). Pizzicando la mano fa 3-5 cm: clic scartati («spostata»), persi perché usciva dall'immagine (63% delle letture col palmo al bordo, mano a
    21-25 cm) o presi per trascinamenti. Ora il crollo netto nell'immagine basta (`HandPose.contact`), chi esce pizzicando clicca, e l'avviso «Mano al bordo» compare anche da seduti (prima solo a telefono
    addosso). Ripassare un diario: `./gradlew testReleaseUnitTest --tests '*HandDiaryTest*' -Pdiario=file.csv -i`.
  - **Prova della 0.1.153** («ingestibile», «l'immagine ha cominciato a driftare», nel Cinema «mancava il cursore»; corretto, **solo test**). (1) L'errore del giroscopio è saltato a 2,5 °/s, `WornBias` l'ha
    corretto, ma dopo ~20 s **è sparito da solo e la correzione è rimasta**: 2,4 °/s di deriva, da 0 a -114°. `pose/BiasCheck` tiene un secondo filtro col valore di prima e la gravità dice quale sbaglia, anche a testa in
    movimento: in simulazione ~5 s, 0 falsi su 200. Non vede un errore tutto attorno alla verticale. Registro: «errore del giroscopio tornato com'era». (2) Nel Cinema `HandInput.onHead` e `HeadPointer.onFrame` non li chiamava
    nessuno (li chiama solo `SpatialRenderer`): ora `CinemaSpatial.frame`; senza mano il puntatore resta 4 s, poi dorme. (3) Il menu del Cinema è attaccato alla testa, ma la mano era limitata a 4° dallo sguardo: i pulsanti ai lati
    erano irraggiungibili (`headLocked` = fa tutto la mano). (4) Nel Cinema: mira assistita accesa, V spenta, ricentro da solo se il video è fuori vista da 4 s (8 nel salotto).
  - **Testa e mano, secondo giro** (l'utente: «va sviluppato perché è a dir poco acerbo»; **solo test**). Nella prova della 0.1.153 il puntatore era agganciato nel 24% delle letture: 14 px di presa sono 0,3°. Ora con la testa
    l'aggancio «medio» usa `SnapTargets.HEAD` (44 px, lascia a 60); il pulsante agganciato si illumina (`HandInput.target`, `SpatialRenderer.drawTarget`; nel Cinema no, lì OpenGL non si vede); la mano ritocca solo a testa quasi
    ferma (`HeadAim.QUIET`/`TURNING`); se pizzicando si scivola altrove vale il pulsante su cui si era fermi (`AimMemory`). In simulazione, con errori di mira ipotizzati: giusto 80 → 83%, cambi da fermi -42%. Il diario ha in fondo
    anche dove guarda la testa (2 colonne): senza, non si distingueva chi dei due spostava il puntatore.
  - **La mano portava via il puntatore** (trovato nella 0.1.155 con `RealHandTest`: punti veri di una prova dei pizzichi in tutta la catena, testa finta ferma su un'icona; `-Ppizzichi=prova-pizzichi.csv -i`).
    Chiudendo le dita la mano si sposta, e dopo ogni clic si ripartiva da lì: 1 pizzico su 12 sull'icona guardata, pulsante giusto acceso l'8% del tempo. Ora `HeadAim.hold(dragged)` riparte da un altro punto solo
    dopo un vero trascinamento, il ritocco è al massimo 1,2° (era 4) e rientra in ~1 s: 10 su 12, 84%. Restano un pizzico preso per trascinamento e uno perso. **Una registrazione sola, telefono al petto, la stessa usata
    per tarare; mai con gli occhiali.** Prima di toccare la mira: ripassare questo test.
  - **Prova dal vivo della 0.1.156 via adb** (occhiali collegati ma non indossati, testa finta, nessuna mano): desktop con 5 schermi e salotto a 60 al secondo, Cinema con YouTube e ritorno ok, nessun crash, 0° di
    deriva da fermi. Difetto trovato: accese le mani, tutto restava coperto da «Alza una mano» e il puntatore fermo finché la camera non ne vedeva una. Ora, se mira la testa, si parte subito (`HandInput.ready`,
    `starting` = avviso di 10 s senza coprire). **Provato solo nei test.** Con le mani accese il telefono è un touchpad nero: i tocchi via adb diventano clic sul desktop, uscire prima con `input -d 0 keyevent 4`.
  - Dopo un riavvio del telefono l'app può chiedere di riassociare: da adb basta avviare Shizuku (`<cartella apk>/lib/arm64/libshizuku.so`) e riaprire l'app.
  - **Prova dell'utente della 0.1.157** (85 s, seduto, camera frontale, desktop; letta nel diario): puntatore a 0,4° dallo sguardo (mediana; 90%: 2,8), agganciato nel 73% delle letture (era 24%), mano intera quasi sempre.
    Guasti, corretti **solo nei test**: (1) mano appena comparsa che esce dall'immagine raccogliendosi = clic: ha aperto la Fotocamera di Samsung, che si è presa la camera due volte, 11 s l'una. «Uscita pizzicando» ora vale solo
    dopo 1,3 s in vista; la camera si riprende dopo 1 s (`FaceCamera.taken`, 10 s se insiste) con un avviso. (2) La tastiera si apriva ad altezza fissa, fuori vista toccando un campo in alto: ora segue lo sguardo
    (`HoloDesk.keysTilt`). (3) I pulsantini della barra del titolo non si trascinano più per sbaglio. `RealHandTest` va eseguito **da solo**: col computer carico perde un pizzico.
  - **Prova dell'utente della 0.1.158** (132 s, seduto, desktop): Fotocamera non più aperta, puntatore a 0,2° dallo sguardo, si è scritto nella ricerca del Play Store. Guasti, corretti **solo nei test**: (1) dopo Invio la tastiera
    restava davanti (Android chiude la sua entro 1,5 s dal tasto e `hideKeyboard` lo ignorava); (2) camera a 30 invece di 60 per tutta la prova: accesa prima a stanza vuota, `rhythm` aveva concluso che a 60 i visi non si trovano
    (`FaceCamera.stop` ora lo dimentica); (3) mano rilassata tenuta per un pizzico di 5,7 s (`HandPose.LIMP`: vere 0,07-0,23, false 0,32-0,36); (4) il suggerimento iniziale ricominciava a ogni cambio di camera.
    I 6 «pizzico scartato» del registro guardati uno per uno non erano pizzichi. Provando via adb senza nessuno davanti si lascia l'app in uno stato che l'utente poi eredita: riaprirla dopo.
  - **Prova dell'utente della 0.1.159** (6 minuti, seduto, desktop e Cinema): «preferisco mira con l'hand tracking e la testa fa l'assist», colori sfalsati con e senza HDR, deriva ovunque. Corretto, **solo test e registrazioni ripassate**:
    - **Mira «Mano e testa»**, di serie anche per chi aggiorna (`Prefs.handFirst`, `HandInput.byHand`, `HeadAim.assist`): la mano porta il puntatore a piena velocità, con 0,35° di tremito lasciati fuori e la strada distribuita sui
      fotogrammi; a testa ferma il puntatore resta nello spazio, girandola (oltre 5-14 °/s) le va dietro e si avvicina allo sguardo. Dopo un clic torna dov'era prima di chiudere le dita. «Testa e mano» resta tra le scelte.
      `RealHandTest` sulla prova da seduto: 4 pizzichi veri, 4 clic sull'icona giusta, 0 di troppo, presa di 20 s intera. `MIRA=testa` nell'ambiente prova l'altra modalità.
    - **«4 pizzichi su 12» non erano pizzichi persi**: negli altri 8 suoni le dita non si sono mai chiuse (0,39 o più anche nell'immagine). Le soglie non sono state toccate: guardare sempre i punti prima di tararle.
    - **Deriva** (`pose/YawDrift`): nel Cinema circa 1 °/s, regolare, solo attorno alla verticale, poi sparita di colpo; il viso visto dalla camera non si era girato. La gravità quell'asse non lo vede, `StillHold` sopra 0,7 °/s lascia
      andare. Una testa vera non gira mai così regolare per 2 s (5 finestre su circa 800 nei diari). In simulazione, di 30° ne restano al massimo 1,2; sul diario il tratto 21,8 → 30,9 diventa 21,8 → 22,5. Prezzo: una girata vera, lentissima
      e regolare viene scambiata per deriva. `posa.csv` ha la colonna `derive`; `YawDriftTest` ripassa un diario con `-Pdiario`.
    - **Colori**: l'immagine che l'app manda in «Normali» ha gli stessi rapporti di colore del desktop, quindi l'alterazione avviene dopo (telefono → occhiali, o impostazioni degli occhiali) e da adb non si vede. Quel giorno il
      collegamento offriva solo 1920x1080 a 60 Hz con HDR. Aggiunti «Saturazione» e «Tinta» (`Prefs.colorSat`, `colorWarm`, `uTone`) per correggere a occhio; non valgono per i film nel Cinema. **Causa non trovata.**
  - **Prove dell'utente della 0.1.160** (2026-12-30, seduto: «funziona meglio, ora però va affinato», poi «un problema di deriva importante… quando ricentro l'immagine è troppo in basso… con V non succede niente»).
    Corretto, **solo test, simulazioni e diari ripassati**:
    - **Deriva**: due guai insieme. Una vera, ~1,3 °/s per una decina di secondi, che sparisce da sola; e le nostre correzioni automatiche, che arrivavano tardi o sbagliate e **giravano l'immagine in un colpo** (16° a testa ferma:
      `BiasCheck` teneva per sempre il valore vecchio). Ora ogni restituzione è graduale (`HeadPose.giveBack`), il valore vecchio scade dopo 45 s (`KEEP_NS`), `YawDrift.MIN` 0,7.
    - **Bussola** (`pose/Compass`): nei pacchetti degli Air 4 Pro c'è un campo magnetico a 100 Hz (float a 32, 36 e 52; prossimità a 44, luce a 48). Non serve il nord: se campo e gravità stanno fermi e il giroscopio segna una rotazione,
      è un errore; se il campo si muove, le altre correzioni di lato sono vietate. Quanto cambia il campo per grado si impara girando la testa (`Prefs.compassUnit`). **Vista solo in 12 s di occhiali fermi sul tavolo**: che cambi
      girando la testa è atteso, non misurato. Controllo: `bussola.csv` (8 righe al secondo) e le colonne `bussola,unita` di `posa.csv`; unità 0 = non ha imparato niente e tutto funziona come prima.
      Girarsi attorno alla direzione del campo non lo cambia: per questo si chiede anche alla gravità. **Limite misurato in simulazione**: con la testa che dondola decide tardi, restano fino a 8° su 16. Per avere una direzione
      assoluta bisogna ricavare assi e ferro fisso della bussola: `bussola.csv` di una prova a occhiali indossati, girando la testa nei tre versi, basta per farlo. È il prossimo passo.
    - **Ricentro** (`desktop/LookAhead`): «Ricentra» sta in fondo al menu e copiava lo sguardo basso (6,7 e 9,7°). Ora chiede di guardare dritto e aspetta la testa ferma; accendendo mouse o mani ricentra subito e una seconda volta
      se la testa si rialza. Le prove sul diario: a riposo la testa stava 8-11° sopra il centro.
    - **V tenuta 1,2 s = ricentra** (ovunque, anche nel Cinema), breve e lasciata = menu contestuale (`HandPose.tapped`). Nei diari di prima nessuna V involontaria arriva a 1,2 s.
    - **Clic e trascinamenti da soli**: venivano lasciando la V, perché il pollice lontano torna di colpo verso l'indice. Con la V il pizzico è disarmato (`vSign`). I pizzichi voluti (~20) erano stati presi tutti: soglie non toccate.
    - Girandosi, mano e testa si sommavano e il puntatore passava oltre: `HandInput.byHand` toglie la parte della mano che allontana dallo sguardo mentre la testa gira (sul diario, a fine girata da 7,8 a 4,0°).
- **Apple Watch per le mani** (chiesto dall'utente il 2026-12-30: «voglio usare l'apple watch per migliorare il tracking»; `hands/WatchLink`, `Osc`, `WatchRows`; Impostazioni → Mani → «Apple Watch al polso», spento di serie). **Prima parte,
  solo test: riceve e registra, non comanda niente.** Nessuna app nostra sull'orologio: TDInput (0,99 $, serve iPhone con iOS 18.6 e watchOS 11.6) manda OSC via UDP alla porta 9000, 50 volte al secondo dichiarate, da orologio a iPhone a Wi-Fi:
  assetto, accelerazione senza gravità, gravità, velocità di rotazione, corona. `orologio.csv` ha gli stessi millisecondi di `mani-diario.csv`. Scartato MidiWrist Unleashed (7 bit: gradini di 2,8°).
  L'orologio va al polso della mano che punta. Da misurare **prima** di usarlo: ritardo rispetto alla camera, buchi, se il pizzico si vede nell'accelerazione. Poi, nell'ordine: movimento del puntatore dal giroscopio del polso (la camera
  corregge la posizione e continua a leggere le dita), mano fuori dall'immagine, scorrimento con polso e corona. Non vede le dita né dove sta la mano, e non cambia nulla per la deriva della visuale. Il battito non si legge né si salva.
- **Prova della 0.1.166** (2026-12-30, 11:00: «gli schermi sono ancora leggermente troppo in basso, colori sfalsati troppo caldi, l'immagine è ancora instabile e deriva»), con la **prima registrazione della bussola a occhiali indossati**:
  - **Deriva: causa trovata.** Errore di 0,9 °/s attorno alla verticale fin dalla partenza, mai corretto: 38 gradi in 43 s, e la bussola di prima (`Compass`) non si è mai accesa, perché voleva 0,8 µT per grado e qui sono 0,45.
    Ora `pose/North` usa il campo terrestre come **riferimento assoluto dell'imbardata**: assi (y, -x, z), ferro fisso circa (22,7 66,1 -32,5) µT, campo 49,9 ± 0,5 a 59°. Il ferro si impara muovendosi e si salva (`Prefs.northIron`). Con lui attivo gli altri
    rilevatori non toccano la verticale (`HeadPose.flat`). Registrazione ripassata con le stesse regole: da 85 gradi a 5 al massimo, circa 1 a regime. **Dal vivo non ancora provato.** Vicino a calamite si sospende da sola; `North.loose` = più lenta camminando.
  - La bussola va letta rispetto alla gravità misurata, non alla verticale del filtro: un salto del giroscopio inclina quella di 2,7° e il nord sbaglia di 4,5 (`North.world`). In simulazione da 6 a 2 gradi; sulla registrazione vera uguale.
  - `StillCalibration` scambiava un cenno lento e regolare per occhiali appoggiati (trovato dai test: 2,3 °/s di errore inventato): ora chiede conferma alla gravità.
  - **Schermi bassi**: facendo la V si guarda la mano, e il centro è finito 5,6 gradi sotto ai due di prima. `HeadPose.center`: ricentrando l'altezza non scende di 1,5-15 gradi se non si ricentra due volte in 10 s; se la testa si rialza dopo, il centro sale
    (`LookAhead.Rise`). Nuovo «Altezza degli schermi» (`Prefs.screenHeight`).
  - **Colori**: non risolto. Sul telefono era attiva «Protezione occhi» (`blue_light_filter=1`), e gli occhiali hanno modalità immagine loro: da provare a spegnerle, l'app non le vede.
  - **Apple Watch: collegato**, 46-50 letture al secondo. Arrivi irregolari (90% entro 65 ms, 1% oltre 460) e la rotazione del polso segue poco lo spostamento della mano visto dalla camera (correlazione 0,36): **niente puntatore dal giroscopio**.
    L'accelerometro sente i pizzichi solo a polso fermo (81% sopra il 90° percentile di quando non si pizzica); a braccio in movimento non distingue. Da tarare con «Prova dei pizzichi» a orologio acceso, dove si sa quando si pizzica davvero.
    **La gravità dell'orologio dice se il braccio è alzato**: asse x sotto -0,3 nel 98% dei momenti con la mano vista, 5% senza (il segno dipende dal polso e dal verso della corona). Idee: niente clic mentre la mano si abbassa, camera a riposo a
    braccio giù; vale solo per la mano con l'orologio. Corona: mai girata, scala ignota. `bussola.csv` ora ha anche prossimità e luce degli occhiali, per sapere quando sono indossati (nella prova, posati, mani e disegno sono andati avanti per oltre un minuto).
- **Unito a `main` il 2026-12-29** su richiesta dell'utente: il ramo `salotto-veloce` (dalla 0.1.128). Nel README cosa è provato e cosa no; versione precedente indicata: v0.1.128.
- **Previsione** (`HandFlow`, chiesta dall'utente: «fare come apple e prevedere da 30 a 90 posizioni»): posizione e velocità stimate, chieste dal disegno a ogni fotogramma e da `HandInput.pump` 90 volte al secondo per dito e rotella, che
  prima arrivavano alle app solo 28 volte al secondo. Nella 0.1.142 si anticipava a metà, ora il 15%. **`Glide` sul puntatore non serviva**: sui movimenti veri (non sulla simulazione) la v0.1.141 aveva gli stessi scatti della
  0.1.140. `Glide` resta per la sagoma della mano.
- **Mani visibili** (`HandGhost`, `HandShape`, `Prefs.showHands`): sagoma attorno al puntatore, non al posto vero. La prima versione, fedele ai 21 punti, all'utente non
  piaceva («bruttissime»): dita affusolate su curve continue, palmo arrotondato, contorno sottile, polso che sfuma. Azzurra = pizzico, verde = scorre,
  arancio = gesto in corso. Nel Cinema non c'è (lì il disegno OpenGL non si vede).
- MediaPipe manda statistiche d'uso a Google: tolto `TransportBackendDiscovery` dal manifest.
- **Holo Desk** (`desktop/HoloDesk`): pannello 1200x440, 24° di larghezza, poco sotto allo sguardo. Quello di prima (34°, quasi tutta la vista)
  non piaceva: «riempie lo schermo»; ☰ nella barra di DeX, 4 dita sul telefono o il pugno fermo.
  Nel Cinema non c'è il disegno 3D: lo mostra il servizio sopra al video, fermo davanti agli occhi (`shizuku/PanelLayer`, `cinemaPages`).
  **Niente dialoghi sul telefono dai comandi degli occhiali**: è nero e non si vede. Uscendo dal Cinema le mani restano accese.
- Da verificare con gli occhiali: precisione, stanchezza, mano fuori dalla vista, calore, ritardo, pugno fermo preso per sbaglio, se la tastiera
  resta aperta mentre si scrive, scala della vista allargata, pannello sopra a un video HDR.
- **Interfaccia** (`ui/Kit`, `HomePage`, `SettingsPage`, `GuidePage`, `Menus`): tre pagine in basso. Ogni impostazione nuova va aggiunta in
  `Menus.settings()` (nome semplice + cosa cambia per chi usa; `advanced = true` se serve a pochi) e, se è rapida, in `Menus.holo()`.
  Testi con `tr("italiano", "inglese")`, vedi «Lingue».
- **Vedere le pagine senza telefono**: `PagesTest` (Robolectric) le disegna in `app/build/pagine`. Con
  `gh workflow run build-apk.yml --ref <ramo> -f pagine=true` finiscono nel ramo `pagine`; da lì vengono le immagini in `docs/screens`.
- **Unito a `main` il 2026-12-22** su richiesta dell'utente, per farlo provare: le funzioni nuove stanno nel README in «New in this version», con scritto cosa non è provato.

## Dai primi utenti su Reddit (2026-12-22, ramo `lingue-xreal-trascinamento`): **solo test, niente provato dal vivo**
- **Lingue** (`Tr.kt`, `resources/lingue/<codice>.txt`): it, en, es, fr, de, pt-BR. Ogni testo nuovo va scritto con `tr("italiano", "inglese")` **e aggiunto ai
  quattro file** (inglese, tabulazione, traduzione), altrimenti `LanguagesTest` fallisce. Niente `$variabili` dentro a `tr`: `%s` e `.format`. Gli stati interni
  restano in italiano e si traducono solo mostrandoli (`shown`, elenco in `Languages.STATES`). Lingua scelta in `Prefs.language`, da 🌐 in Inizio o da
  Impostazioni; `MainActivity.languageChanged` ricostruisce le pagine senza ricreare la schermata, che fermerebbe il desktop. Dettagli tecnici, registro e
  rapporto del test restano in italiano apposta. Traduzioni fatte da Claude: nessun madrelingua le ha rilette.
- **Trascinare nei siti** (segnalato: «click and drag within browser windows does not work»). Letto nel codice, non riprodotto: «doppio tocco e tieni» mandava
  un clic intero e poi una seconda pressione entro 300 ms (per un sito un doppio clic), e 0,6 s dopo quel clic `refocus` toglieva il fuoco al desktop a metà
  trascinamento. Ora `TapDrag`: la pressione del primo tocco resta giù 200 ms e il trascinamento continua con quella. Prezzo: ogni clic col tocco si
  rilascia 200 ms dopo (non nel Cinema né nei nostri menu). `refocus` aspetta la fine del trascinamento, e il mouse aereo non si ferma se si apre la tastiera.
  Con le **mani** il trascinamento resta un dito: nei siti scorre, non seleziona. Chi l'ha segnalato parlava di DeX in generale: quello di Samsung non dipende da noi.
- **XREAL Air / Air 2 / Air 2 Pro** (`usb/XrealImu`, `GlassesModel`): stesso percorso dei RayNeo, cambiano comandi e pacchetti; protocollo da ar-drivers-rs (MIT).
  **Nessuno l'ha provato su occhiali veri.** Da farsi mandare: Impostazioni → Occhiali → Test guidato → rapporto. Air 2 Ultra escluso (altra interfaccia,
  pacchetti da 512 byte). Campo visivo lasciato a quello dei RayNeo (anche per loro 46° in diagonale).

## Tutorial e «Scrivimi» (2026-12-22, ramo `tutorial-e-suggerimenti`): **solo test e pagine disegnate, mai provati sul telefono**
Chiesto dall'utente: «tutorial interattivo, una guida e tour per chi non sa usare l'app la prima volta», richiamabile, e un campo per mandargli idee e problemi.
- **Tutorial** (`ui/Tour`, `TourViews`, `TourGame`): benvenuto → 8 esercizi su una scrivania finta (`Lesson`) → 6 tappe sulla prima pagina vera (`HomePage.spots`) → cosa manca per
  partire. Si apre da solo se `Prefs.tourDone` è falso (quindi una volta anche a chi aggiorna); poi da Impostazioni e Guida. Sta sopra a `mainPage` e non manda niente al desktop.
  `TourPad` ripete gesti e tempi di `PadView`: **cambiando un gesto lì va cambiato anche qui**, nella lezione e nelle traduzioni. Il permesso delle notifiche si chiede alla fine.
- **Scrivimi** (`ui/Feedback`, in fondo alla Guida, con un collegamento in fondo a Inizio): l'app non ha un server. Prepara il testo e apre GitHub (issue, pubblica) o un messaggio
  Reddit privato all'account dell'utente; invia la persona. Versione, telefono e occhiali si vedono prima di inviare e si possono togliere. Niente `labels` nell'indirizzo di GitHub:
  senza permessi sulla repo dà errore 404.

## Nuovo aspetto, nome e telefoni senza DeX (2026-12-22, ramo `tutorial-e-suggerimenti`): **solo test e pagine disegnate**
- **Nome** scelto dall'utente: «Real Dex for Glasses». Pacchetto `com.rayneodex`, firma, `RayNeoDesk.apk`, tag del registro, nome dei display e dispositivo adb (`AdbLink`)
  restano quelli di prima: cambiandoli si romperebbero aggiornamenti, associazione e link.
- **Aspetto** (scelto dall'utente fra più proposte; quello di prima «sembra proprio fatto da un ia banale», e i disegni piatti di una stanza «fanno schifo»): l'app è il salotto. Inizio = la tv
  (`ui/RoomView`, `HomePage`, misure in unità del disegno, 390 di larghezza), Impostazioni = il camino, Guida = la finestra, tutorial = tavolino. Foto `room_*.webp` fatte con
  `tools/stanza/anteprima.html`. Riempimenti **scuri** (chiesto): colori solo da `Kit`. Niente emoji né titoli tutti maiuscoli: disegni `ic_*` con `Kit.icon`/`Kit.label`. `ic_recenter` è della notifica.
- **Entrata nel salotto VR** (`vr/RoomIntro`, chiesta dall'utente): caricamento con la striscia di luce, poi la stanza affiora, gli schermi prendono la misura, si accendono le lampade. Solo sul
  desktop; nel Cinema `RoomScene(context)` senza `intro` si comporta come prima.
- **Telefoni senza DeX** (`desktop/Desk`, `ui/DeskActivity`, `Phone.dex`): **l'utente vuole che su Samsung non cambi niente**: ogni differenza passa da `Phone.dex` e un test lo controlla. La
  scrivania è un'attività a schermo intero senza fuoco (toccandola Android la porterebbe davanti), sotto alle finestre. Senza `minimizeTaskById` la finestra va dietro alla scrivania. Le finestre
  libere vogliono un riavvio (`needsReboot`). **Mai provato su un telefono vero**: da verificare avvio, ordine delle finestre, clic, uscita.

## Salotto 3D (2026-12-22, ramo di prova): calcolato e visto in anteprima, **mai provato negli occhiali**
Chiesto dall'utente: una stanza «futuristica tech ma calda», divano, schermo centrale, oggetti da prendere e lanciare; «se graficamente viene abbozzato
perde l'immedesimazione», e i riflessi dello schermo in tutto l'ambiente. Il realismo viene prima delle funzioni.
- **Creata dal nostro codice**, senza modelli né immagini di altri: `tools/stanza/Stanza.cs` (forme, materiali, luce con 4 rimbalzi) → `crea.ps1` →
  `app/src/main/assets/stanza`. Calcolo finale `-Raggi 150 -Foglio 2048`; bozza `-Raggi 24 -Foglio 512`. Suoni: `suoni.py`.
- **Anteprima sul PC**: `tools/stanza/anteprima.html` da un server locale, con gli stessi file e lo stesso shader dell'app. Guardare lì ogni modifica prima di compilare.
- **Luce**: `luce` = lampade, già calcolata. `schermo` = luce di uno schermo bianco, un canale per terzo (sinistra, centro, destra): nell'app si moltiplica per i
  colori medi del momento (`uZones`). I riflessi vengono dallo schermo rimpicciolito a 256x144 con le mipmap: nitidi sul lucido, sfumati sul ruvido.
- **Misure**: la stanza è in metri, gli schermi restano a 2 unità dagli occhi = 3,2 m (`Toys.UNIT` 1,6). Così puntatore e mira non cambiano. 6DoF a misura vera.
- `render/RoomScene` disegna per il desktop (`SpatialRenderer`, `Prefs.vrRoom`) e per il Cinema (`AmbientRoom`, `Prefs.ambient` = `ROOM_3D`). Immagine a parte con 4 campioni:
  il formato deve essere identico a quello della finestra (`GL_ALPHA_BITS`), altrimenti la copia viene rifiutata.
- `vr/Toys` = fisica, presa, lancio e canestro (solo conti, con i test); `HandInput.toy` = prende col pizzico **o chiudendo la mano**, lascia aprendola. Quelli finiti lontano tornano da soli.
- **Velocità** (2026-12-29, ramo `salotto-veloce`): sull'S26 Plus (Exynos, Xclipse 960) il salotto del Cinema, disegnato a 1920x1080, faceva 49 fotogrammi al secondo, e in 3D si disegna due volte. Ora: (1) **prima gli
  schermi, poi la stanza** solo dove non ci sono (stencil: `RoomScene.screensFirst`/`videoFirst` → `room`); (2) indici ordinati **dal più vicino** (`RoomMesh.nearFirst`), a 16 bit; (3) ombre degli oggetti
  calcolate solo dentro a `uNear` (`Toys.shadows`); (4) cornice degli schermi: solo il bordo che sporge. L'immagine non cambia. **Mani e puntatore si disegnano dopo la stanza**: prima, il pezzo
  che sporge dallo schermo verrebbe coperto.
- **Misurare**: `tools/stanza/misura.html` da un server locale, anche sul telefono con `adb reverse`; `?confronta=1` conta i punti cambiati rispetto a un `vecchio.frag` messo nella radice (non va nella repo), `?pezzi=1`
  dice quanto pesa ogni parte del calcolo. In 3D sul PC (Intel), millesimi per fotogramma: 20,9 → 8,3 guardando lo schermo, 15,2 → 9,9 di lato, 19,0 → 11,1 verso il basso.
  Sul telefono in piena velocità: 7,1 → 3,1, 5,6 → 4,5, 6,9 → 4,9.
- **I 49 fotogrammi al secondo non erano il disegno**: ne saltava uno su sette solo guardando di lato, sullo schermo del telefono. `CinemaSpatial` passava a `LateDraw` la frequenza della modalità (120 Hz) mentre
  lo schermo ne mostrava 60: con «Risposta più pronta» spenta 60 pieni; su uno schermo virtuale a 60 Hz 0 saltati su 127 e 20 ms da pronto a visto. Con la frequenza giusta (v0.1.134, sul telefono): ~60 in tutte le direzioni.
  Gli occhiali cambiano ritmo tra HDR (60) e SDR (120), quindi `RateWatch` lo rilegge 4 volte al secondo, sul desktop e nel Cinema; nel registro «disegno ritardato: lo schermo ora va a … Hz». A 120 Hz ogni
  immagine ha 8,3 ms: il salotto in 3D potrebbe essere al limite. **Per provare il Cinema dal PC: `--ei display <id di RayNeoDesk>`**, non 0. Tempi per fotogramma: `dumpsys SurfaceFlinger --latency "[BBQ] RayNeoRoom#…"`.
  La scheda grafica resta a 356 MHz su 980 perché a 60 al secondo le basta; `PerformanceHintManager` non la muove (provato, tolto). `FrameMeter` scrive nel registro «stanza: … al secondo, grafica … ms».
  Provato e scartato: saltare le forme alle spalle (83.000 triangoli su 98.000 stanno davanti).
- **Limiti da dire all'utente**: gli occhiali coprono ~41° di larghezza, quindi la stanza si scopre girando la testa; gli oggetti si prendono a distanza col puntatore.
- **Da provare**: fotogrammi e calore, copia con i bordi lisci, grandezza dello schermo (28° di serie nella stanza), forza del lancio, HDR nel Cinema col salotto acceso.

## Provare senza occhiali: occhiali finti (2026-12-29, `desktop/FakeGlasses`)
Chiesti dall'utente («simula la loro presenza»). Schermo virtuale fatto dal servizio, che l'app scambia per gli occhiali (`GlassesDisplay.find`), senza toccare le impostazioni del telefono:
`am broadcast -a com.rayneodex.RECORD --es occhiali 1920x1080@120` (SDR), `@60` (HDR), `3840x1080@60` (3D), `no` = toglili. Poi si avvia il desktop e la testa si muove con `--es giro`. Nel registro:
«occhiali finti: … al secondo, … salti», «stanza: …», «disegno ritardato: … Hz». **Non provano**: HDR, sensori, cavo, EDID, colori e l'aspetto a occhio. Via adb **mai toccare a punti fissi**: prima di ogni tocco
controllare che davanti ci sia la nostra app e che il telefono sia sbloccato.

## Base per il 6DoF (v0.1.55)
Gli occhiali non hanno telecamere: la rotazione viene dai loro sensori, lo spostamento da una `PositionSource` a parte
(`pose/PositionSource.kt`, scelta e limiti in `EyePosition`). La usano sia `SpatialRenderer` (`Mat3.toView` con `eye`) sia
`FlatPose` (Cinema in 3DoF). Per ora c'è solo `NeckModel`: occhi 10 cm avanti e 11 cm sopra la base del collo, ricavati dalla
rotazione, quindi senza deriva né ritardo. Impostazione «Profondità girando la testa»: no (default) / naturale / accentuata (x2);
con «Segui la testa» è ferma. Con gli occhiali indossati, 5 schermi e «accentuata»: 60 fps, 0 fotogrammi saltati su 127, nessun
errore. Giudizio di chi li porta: «il 6DoF non funziona». È atteso: il modello del collo non segue gli spostamenti del corpo,
serve una fonte vera. **La webcam del PC è stata scartata dall'utente (2026-12-21): non riproporla.**
- Scartato: sporgersi per ingrandire con l'accelerometro (il ritorno elastico riporta indietro lo schermo mentre si è ancora sporti).
- Resta possibile solo la camera frontale del telefono su un supporto, da seduti (ma il telefono fa da mouse). Una fonte esterna avrà bisogno anche di filtro, ricentro e ritorno dolce quando si perde.

## Come un PC: ramo `pc-vero-6dof-giochi` (2026-12-25): **test ed emulatore, mai provato su S26 Plus, DeX e occhiali**
- **Desktop 2K di serie** (chiesto dall'utente): 2560x1440, `DesktopSession.scale` 4/3. L'app ragiona sempre a 1920x1080 logici: conversioni **solo** con
  `DesktopSession.px/span/logical`. «Risoluzione del desktop» = 900p/1080p/2K/4K (`Prefs.deskSize`, chiave salvata `deskPixels`). Prezzo: barra e icone di DeX
  sono in pixel fissi, quindi più piccole che a 900p. Shader con bicubico (`sharp()`), 4 letture solo quando si rimpicciolisce molto.
- **Mouse e tastiera veri** (`shizuku/PcInput`, `Uhid`, `HidReports`, `Shortcuts`; `desktop/PcControl`, `MouseFeel`, `SnapKeys`, `Switcher`): il servizio legge
  `/dev/input` (solo lettura, EVIOCGRAB, mai sul dispositivo di volume e accensione); scorciatoie di Windows; cattura del puntatore per i giochi.
- **Joypad sul telefono** (`desktop/TouchPad` = conti, `ui/JoypadView` = disegno e sensori): joypad UHID legato allo schermo del gioco, mira col giroscopio
  (`Prefs.padGyro`). Si apre da Impostazioni, Giochi e dall'Holo Desk. Prova: `am broadcast -a com.rayneodex.RECORD --ez joypad true`.
- **3DoF/6DoF**: `pose/TurnAhead` (anticipo con l'accelerazione), `pose/HeadGlide` (camera + accelerometro degli occhiali).
- **Mani** (riferimento Quest e Vision Pro): `HandLead` (filtro con anticipo), `HeadAim` («Come si mira»: Mano/Testa/Dito), pizzico confermato anche
  nell'immagine (`HandPose.APART/TOUCH`), cerchio che si stringe con le dita.
- **HDR nelle finestre del desktop: non possibile**. Su Android 17 `VirtualDisplayConfig.Builder` non ha niente per l'HDR, neanche tra i metodi nascosti:
  i film in HDR restano nel Cinema, sullo schermo vero degli occhiali.
- **Dashboard al posto del menu del pugno** (chiesta dall'utente: «come quella di dispositivi vr con le impostazioni rapide e le app», quello di prima era «brutto»):
  `desktop/Dashboard.kt` (`DashLayout` = misure e tocchi, solo conti; `HoloPaint` = disegno), `ui/AppShelf` (app, icone, recenti, finestre aperte), stato in `HoloDesk`.
  1500x800, larga 30° (`Prefs.menuDeg`, 22-38, «Grandezza del menu»): sezioni a sinistra, app al centro, 9 interruttori e 2 levette a destra, finestre aperte in basso.
  «Ferma» vuole due tocchi. Nel Cinema resta il pannello piccolo, 1200x440. Icone solo `ic_*`, mai simboli presi dai caratteri. Voci: `Menus.holo/quick/slides/dockStart/dockEnd`.
  Provata sull'emulatore con un secondo schermo 1920x1080 al posto degli occhiali: app, volume trascinato, sezioni, finestre in barra, tastiera, Cinema e il suo menu. Con le
  mani solo un test (mira su ogni app). Nel registro: «menu: tocco x,y = codice».
- **Occhiali finti sull'emulatore**: avviare il desktop e **poi** `settings put global overlay_display_devices 1920x1080/160` (prima, l'app si aprirebbe lì). Per chiudere: `settings delete`.
- Scorciatoie provate sull'emulatore: Win+E/H/+/-, Ctrl+rotella; Win+Tab senza DeX affianca le finestre (su Samsung deve aprire Recenti). Win+R non lascia tracce: visto solo che non dà errori.
- Da provare ancora: tastiera nel Cinema, posizione dei nostri pulsanti nella barra di DeX a 2K, dashboard con DeX e con le mani vere.
- **Android XR** (studiato il 2026-12-25): finestre e pannelli spaziali di Jetpack XR vogliono un dispositivo con `android.software.xr.api.spatial` (Galaxy XR, XREAL AURA): S26 Plus con
  RayNeo no. Al suo posto **ARCore** sul telefono, qui sotto. OpenXR su telefono: Monado (BSL-1.0), strada lunga.
- **6DoF camminando con ARCore** (chiesto dall'utente il 2026-12-25; `pose/ArBody`, `BodyWalk`, `MainActivity.startWalk`): telefono al petto, camera posteriore in fuori. ARCore dà la posizione
  del telefono, la rotazione resta quella degli occhiali. **Provato solo con camminate simulate, nei test e nell'app sull'emulatore: mai una sessione vera di ARCore.**
  - Collo = telefono + leva (21 cm su, 14 indietro); l'angolo tra petto e testa si impara confrontando gli accelerometri degli occhiali con la camera (`SeatAngle`). In simulazione: errore
    medio 5,5 mm, massimo 11; senza accelerometri 12 e 25.
  - **Solo a telefono indossato** (`worn`, schermo bloccato): in mano, come mouse, muoverebbe gli schermi. Il centro si mette da solo quando il telefono sta in piedi e fermo 1,3 s (`Worn`), con una
    vibrazione. Uscendo tornano camera, 6DoF e «telefono in mano» di prima (`beforeWalk`).
  - Oltre una certa distanza gli schermi vengono dietro (`BodyWalk.Zone`), nel Cinema prima che sul desktop. Se la camera non vede si resta dov'era; ritrovata, si rientra piano.
  - La camera è una sola: con le mani accese le immagini arrivano da ARCore (`Listener.image`), senza vista allargata: la mano va tenuta più davanti al petto. Senza ARCore le mani usano la camera di sempre.
  - Dagli occhiali si accende solo se ARCore e permesso ci sono già (`walkReady`): installazione e permessi si chiedono dal telefono. Prova: `am broadcast -a com.rayneodex.RECORD --ez cammina true`.
  - SDK fermo alla **1.51.0** apposta: quelli più nuovi vogliono una versione di «Google Play Services per AR» più recente. L'avviso su ARCore e privacy (`arNotice`) dev'essere visibile nell'app: lo
    chiedono i termini di Google. Non toglierlo da Guida, impostazione e finestra iniziale.
  - Menu, tastiera e messaggi si aprono attorno agli occhi (`HoloDesk.from`), non al centro della stanza.
  - Da provare: tracciamento vero al petto, ritardo, calore, mani e ARCore insieme (fotogrammi), vibrazione di partenza, distanze delle zone.
  - `-Pabi=x86_64` compila per l'emulatore con l'APK di ARCore per emulatori (non scaricato: serve il sì dell'utente).
- **Problemi previsti senza telefono** (chiesto dall'utente il 2026-12-26: «migliora prevedendo i problemi»; **tutto simulato**):
  - Al petto, errore medio/massimo in mm, prima → adesso: laccio che dondola tanto 149/238 → 5/10; camera lenta (7 immagini al secondo) 695/1000 → 9/25; mano davanti 1 s ogni 4: 205/567 → 88/290; ritardo 120 ms
    34/41 → 5/11. Non rimediabile: la mappa di ARCore che scivola (1 cm/s → 18 cm). La leva telefono-collo si impara (`Lever`); se ARCore riparte si riprende da dove si era (`BodyWalk.again`).
  - ARCore che fallisce tre volte: le mani passano alla camera normale, si riprova dopo 30 s e poi sempre più di rado. A caldo la camera si riapre a 30. Avvisi negli occhiali: `WalkCoach` → `HoloDesk.note`.
- **Prima sessione vera di ARCore** (2026-12-29, v0.1.136, telefono nel taschino, senza occhiali): stanza vista al 99%, spostamento seguito, ritardo 63-77 ms, ricentro da fermo riuscito 2 volte su 2. «Non riconosce
  le mani»: «Al petto» le prometteva ma non le accendeva (serviva prima «Mani»). Ora si accendono da sole (chiesto dall'utente); chi preferisce testa e tasti volume: «Mani mentre
  cammini» (`Prefs.walkHands`). Mani insieme ad ARCore (640x480 a 30) provate dall'utente: funzionano, 28 immagini al secondo, 44 ms, mano a 11-17 cm e spesso al bordo dell'immagine.
- **Telefono in tasca** (chiesto dall'utente; `pose/PocketWalk`, `PocketSense`, tessera «6DoF in tasca», pagina Schermi): niente camera. Accelerometri degli occhiali, con la velocità azzerata quando la gamba
  si ferma (passo) o la testa è quieta. In simulazione ~10 cm di errore a spostamento (90%: 20), ~30 dopo una prova intera, massimo 53-96; senza, 80. Non vede chi si sporge da fermo né l'altezza; le mani no. Il
  modo di camminare simulato l'ha ipotizzato Claude: il numero vero lo dirà il diario.
- **Puntatore con la testa** (`hands/HeadPointer`, `Prefs.headPointer`, di serie): telefono addosso e mani spente. Volume − = clic, tenuto = trascina; Volume + = destro, tenuto 0,6 s = dashboard. A schermo intero
  dorme e il primo tasto lo sveglia; un mouse vero comanda per 1 s. **Nel Cinema è spento** e i tasti volume restano volume: col telefono in tasca lì serve un mouse o un anello.
- **Anelli-mouse** (`shizuku/RingKeys`): si usano come un mouse Bluetooth qualsiasi; i pezzi in più dello stesso anello (superficie a tocco, tasti multimediali) diventano rotella, clic, Indietro, volume. Mai provato un
  anello vero. Un telecomando col solo tasto Volume + fa clic destro.
- **Diario** (`pose/WalkLog` → `camminata.csv`, `camminata-prima.csv`): a camminata accesa, solo numeri. Sul PC: `./gradlew testDebugUnitTest --tests '*WalkLogTest*' -Pcamminata=file.csv -i` rifà i conti con lo stesso
  codice e dice quanto si scosta da ciò che l'app ha mostrato (dev'essere sotto 1 cm; se no nel diario manca qualcosa). `WalkThroughTest` lo controlla.
- **Camminata finta nell'app**: desktop acceso, poi `am broadcast -a com.rayneodex.RECORD --es passi 0:0:0,9:0:0,12:0:0.8b,16:0:0.8r` (secondi:destra:avanti; `b` = camera coperta, `r` = ARCore riparte); `--ez tasca true`.
  Ha trovato subito un crash che i test dei soli conti non vedevano (un `%` in una riga di registro, alla prima immagine di ARCore). Nei test l'orologio è finto: `SystemClock.sleep` lo porta avanti, `Thread.sleep` no.
- **desk2xr** (GPL-3.0: solo idee, mai codice): barra di tasti Ctrl/Alt/Win bloccabili, disposizioni degli schermi salvate, finestre del PC di casa come schermi. **VertoXR** (chiuso, a
  pagamento): lettore 180/360°, comandi vocali.

## Non ancora verificato
- Più schermi e «avvicina/allontana» con gli occhiali **indossati** (provati con gli occhiali sul tavolo), trascinare una
  finestra da uno schermo all'altro (non c'è: si usa la freccia), temperature con più schermi sotto carico.
- Audio: ascolto a orecchio, scollegare e ricollegare gli occhiali, precedenza delle cuffie Bluetooth.
- Colpetto sul retro, qualità HDR di YouTube nel Cinema, test guidato.
- Protocollo da `william2535/ray-neo-fix`, che **non ha licenza**: non copiarne il codice.

## Build e prova
- **In locale** (PC di casa, dal 2026-12-25): JDK 17 e SDK ci sono, `./gradlew assembleDebug testReleaseUnitTest`. Emulatore Android 17: parte solo con
  `-gpu host -feature GLESDynamicVersion,GLDirectMem,HasSharedSlotsHostMemoryAllocator`; il servizio ci gira, DeX no.
- Sugli altri PC niente JDK/SDK: l'APK lo compila GitHub Actions a ogni push su `main` (artefatto `rayneo-desk-apk`) e lo
  pubblica come **Release** `v0.1.<run>` con `RayNeoDesk.apk`; link fisso
  `releases/latest/download/RayNeoDesk.apk` (usato nel README). I push che toccano solo `*.md`/`docs/` non compilano.
  Non aggiungere `android-actions/setup-android` (fallisce: l'SDK è già sul runner).
- README in **inglese** per il pubblico, con i nomi inglesi dei pulsanti.
- **Firma (dal 2026-12-18, v0.1.30)**: le Release sono `assembleRelease` firmate con una chiave privata (alias
  `rayneodesk`, PKCS12) nei segreti della repo `RELEASE_KEYSTORE_B64` / `RELEASE_KEYSTORE_PASSWORD` /
  `RELEASE_KEY_ALIAS`; la CI controlla con apksigner che il certificato non sia quello di debug, altrimenti niente
  Release. Copia della chiave **fuori dalle repo** sul PC dove è stata creata. Chi aveva ≤ v0.1.29 (chiave di debug)
  deve disinstallare una volta. La chiave di debug in `keystore/` resta solo per le build locali `assembleDebug`.
- Test JVM in `app/src/test` (JUnit 4): la CI esegue `testReleaseUnitTest` prima di compilare.
- Telefono via adb **senza cavo** (porta USB-C libera per gli occhiali):
  `adb mdns services` → `adb connect <ip>:<porta>` del servizio `_adb-tls-connect`. Serve il debug wireless attivo;
  se il PC non è mai stato autorizzato, prima `adb pair` col codice di associazione.
- Scaricare e installare l'ultima build:
  `gh run download <id> -n rayneo-desk-apk -D <cartella>` poi `adb install -r <cartella>/RayNeoDesk.apk`.
- Shizuku deve essere avviato (debug wireless) dopo ogni riavvio del telefono.
- Diagnostica: la schermata dell'app mostra stato Shizuku, desktop, display occhiali, IMU (Hz, acc, giro), posa.
  `adb exec-out screencap -p` per vederla; `adb shell dumpsys activity activities` per le app sul display virtuale.

## Test guidato degli occhiali (2026-12-18, `ui/GlassesTestActivity.kt`, non ancora provato dal vivo)
Pulsante «Prova occhiali · test guidato» nella sezione Occhiali. Istruzioni anche a voce (TTS italiano). Passi:
sensore (8 s per i dati) → testa ferma 2 s (gravità, bias, tremolio) → gira a destra / guarda in alto / inclina a
destra (picco dell'integrale del giroscopio, `GlassesImu.probe` riceve i campioni grezzi) → `pose/AxisSolver` →
applica (`Prefs.autoMount` + `Prefs.invertGyro`, poi ricalibra) → deriva a testa ferma 10 s → prova finale con
`HeadPose.computeHead` (destra > +20°, in alto > +15°) → rapporto di testo (telefono, Shizuku, USB con endpoint,
schermi con modi/HDR/flag, righe `DisplayDeviceInfo` di `dumpsys display` senza uniqueId, impostazioni globali
desktop/freeform/external_display) da condividere, copiare o trovare in `Android/data/com.rayneodex/files/`.
AxisSolver: segno +1 → su = −asse(gira a destra), destra = asse(guarda in alto); il segno −1 capovolge entrambi ma non
"dietro", quindi lo decide il rollio (orecchio destro giù = rotazione negativa attorno a +dietro). "Su" finale dalla
gravità (verso dal movimento). Simulato su 2000 montaggi a caso + test JUnit su 400. I pulsanti Assi A/B/Giro inv.
azzerano `autoMount` (tornano agli assi manuali).

## Struttura
- `usb/GlassesImu.kt` — driver HID (VID 0x1BBB, PID 0xAF50, endpoint 0x81, comando 66 01/66 02, pacchetti 99 65).
- `pose/` — StillCalibration, OrientationFilter (Mahony 6 assi), HeadPose (montaggio, ricentro, predizione),
  PhonePose (anteprima), PoseHub.
- `shizuku/DesktopService.kt` — gira in Shizuku come shell: display virtuale (senza DESTROY_CONTENT_ON_REMOVAL, così le
  app tornano sul telefono), IME policy, `injectInputEvent` con displayId, `exec`.
- `desktop/` — DesktopSession, InputSender (movimenti accorpati), Cursor, AirMouse, DesktopWindows + WindowViews. `render/` — SpatialRenderer (GLES 3, texture OES, pannello
  curvo/piatto, cursore), SpatialPresentation. `ui/` — MainActivity (pagina + superficie del mouse), PadView.

## Prossime fasi
0. Mani e Holo Desk: fatti il 2026-12-22 (sotto), da provare.
1. ~~Prova con gli occhiali e correzione degli assi~~ fatta il 2026-12-21. Da rifinire: tremolio residuo, se c'è.
2. ~~Gestione finestre~~ fatta. Idee: scelta della finestra per l'altra metà (Snap Assist con miniature), scorciatoie da tastiera.
3. ~~Mouse aereo + schermo nero~~ fatto. Da tarare a mano: sensibilità, zona morta, filtro. Idea offerta all'utente:
   ~~clic col secondo dito e colpetto sul retro~~ fatti, opzionali, da provare a mano. HDR: non possibile sul desktop (vedi sopra).
4. Modalità cinema: prova con gli occhiali (HDR, mirroring, cursore).
5. Rifiniture: risoluzione del desktop legata alla dimensione del pannello, profili.

## Prova dell'utente della 0.1.174 (2026-12-30, 12:46-12:58)
- **3DoF buono**: con la bussola l'imbardata resta entro 1-2 gradi per dieci minuti. **6DoF da seduti no**: la distanza presa dal rettangolo del viso salta fino a 12-14 cm in mezzo secondo mentre
  l'accelerometro degli occhiali sente la testa ferma. Non è un problema di filtri: serve un'altra misura della distanza. Deciso dall'utente: si parte in 3DoF, il 6DoF è «in prova» e fuori dalle impostazioni rapide.
- **Colori**: «Normali» (`Gamut.PANEL`) giusti; HDR sbagliati. Il tasto rapido alterna solo Normali e Vivaci.
- **Pugni**: il gesto non può dipendere dall'aver visto prima la mano aperta (`TwoFists`).
- **Orologio**: `/watch/crown/delta` di TDInput è la **posizione** della corona (viste 22-100), non lo spostamento. TDInput non riceve comandi: il «Reconnect» si fa solo sull'iPhone.
  La porta 9000 resta aperta anche a desktop spento (ipotesi, da confermare: chiudendola l'iPhone dava il collegamento per caduto); se non arriva niente lo si dice negli occhiali.

## Flusso ottico per la mano (2026-12-30, ramo `flusso-ottico`, da `claude/hand-tracking-broken-dda524`): **solo prova e confronto, il puntatore non è cambiato**
Chiesto dall'utente («MediaPipe + OpenCV»). OpenCV non serve: del suo ci interessa solo Lucas-Kanade, riscritto in `cpp/flow.c` (stessa precisione di quello di OpenCV su una foto vera mossa, ~1 ms sul PC).
- `PalmFlow`: i pixel dicono di quanto si è spostato il palmo a ogni immagine, MediaPipe corregge piano (0,35 s) dove sta. Così gli errori delle due reti si mediano senza aspettare.
- **Prova** (`ui/FlowCoach`; Impostazioni → Mani e camera → «Prova del movimento della mano», o `RECORD --es flusso prova|conti|cancella`): ferma, piano, veloce, pizzichi, 24 s in tutto. `FlowTape` salva le immagini
  (~420 MB) in `noBackupFilesDir`: **unico posto in cui l'app salva immagini**, detto anche in «Usa le mani». Poi `FlowLab` fa i conti sul telefono; `prova-flusso.txt` e `prova-flusso.csv` (solo numeri) in
  Android/data/com.rayneodex/files. «Rifai i conti» ripassa la stessa registrazione con una versione nuova.
- **Simulazione** (foto vera di una mano mossa, letture finte con gli errori e i ritardi dei diari; **nessuna mano vera in movimento**): ritardo da ~150 a 12-28 ms muovendo piano, da ~145 a 20-60 in fretta; a mano ferma stesso
  tremolio. Il ritardo della catena di oggi torna con i ~140 ms misurati. Dare a MediaPipe lo stesso anticipo senza flusso (terza riga del rapporto) moltiplica il tremolio per 5: il merito è del flusso, non dell'anticipo.
- Non provato: pelle che si deforma, mano che ruota, poca luce vera, tempi e calore sul telefono. Se la prova vera conferma, il passo dopo è dare `PalmFlow` a `HandMouse` al posto della media di due letture.
- Prova in C sul PC: comando in cima a `app/src/test/cpp/flow_test.c`; la CI la esegue.

## Scorrere col pugno (2026-12-30, `FistScroll`)
Chiesto dall'utente: pugno, e la pagina segue il movimento di mano e polso. Si guarda la posizione delle nocche, non l'angolo. Sui diari veri i 5 pugni che hanno aperto il menu non lo fanno partire; quelli mossi di
3-5 cm sì. Non provato dal vivo. Prezzo: il pugno mosso in verticale non serve più a riportare la mano al centro (di lato sì). Nel Cinema, a menu aperto e con due pugni non scorre.

## Il flusso ottico muove il puntatore (2026-12-30, `FlowMouse`, ramo `claude/flusso-puntatore`)
Prova guidata fatta sulla mano vera: ritardo da 175 a 16-32 ms, sbaglio a un quarto, stesso tremolio, 1 ms a immagine, mai perso. Rifatti i conti con tremito e distribuzione dell'app: sbaglio 2,0 -> 0,7 gradi piano, 4,0 -> 1,1
in fretta; a mano ferma la strada sale da 0,8 a 1,0 gradi al secondo. **Non provato dal vivo.**
- Solo con «mira la mano, la testa aiuta» e per la mano del puntatore. Trascinare, gesti, distanza e seconda mano restano di MediaPipe. Interruttore: «Puntatore più pronto» (`Prefs.handPixels`).
- MediaPipe vede le dita chiudersi 100 ms dopo e intanto il puntatore le ha seguite: `Footsteps` lo riporta dov'era (fino a 2,5 gradi), `AimMemory` ricorda il pulsante di quel momento.
- Nel registro, riga «mani:»: «flusso N al secondo» = immagini seguite. A 0 con la mano in vista vuol dire che si va come prima.

## Joypad al posto delle mani (2026-12-30)
Chiesto dall'utente: «quando prendo il joypad vorrei che automaticamente si attivasse la mira con la testa e il click con il joypad, così da non innescare l'hand tracking, e tornare in hand tracking quando lo spengo».
- `desktop/PadMouse` (app) + `shizuku/PadInput` e `PadDecoder` (servizio). Collegato un joypad vero le mani si fermano (camera compresa) e il puntatore lo porta `HeadPointer`; scollegato tornano. Scelte le mani a joypad acceso, il primo pulsante lo riprende.
- Mentre comanda il desktop il joypad è **trattenuto** (EVIOCGRAB): altrimenti premendo A partirebbe anche il pulsante col fuoco. In un gioco a schermo intero si lascia ad Android, perché i giochi rifiutano gli eventi iniettati. Le due levette premute insieme scambiano. Si passa da un modo all'altro solo a tasti alzati.
- I nomi dei tasti vengono dal file `.kl` che usa Android per quel joypad (da `dumpsys input`): nel telefono provato 304 è «B», su altri è «A».
- Tenuto A il puntatore resta fermo finché la testa non gira di oltre un grado (`HeadPointer.press`), se no ogni clic diventava un trascinamento.

## App arrivata dal telefono con la forma sbagliata (2026-12-30)
Aprendo dal desktop un'app già aperta sul telefono, `bringFromPhone` la porta negli occhiali; Android 17 però non riavvia quelle che non dichiarano di sapersi adattare: `isInDisplayCompatMode=true` + `displayChangedWithoutRestart=true` in `dumpsys activity activities`. `refit` la fa ripartire (`restartTaskTopActivityProcessIfVisible`), ma non se sta suonando: potrebbe esserci una partita in corso.

## Lancio degli oggetti (2026-12-30)
Nella prova due prese su cinque finivano senza lancio: la mano usciva dall'immagine correndo e l'oggetto cadeva. Ora la mano sparita in corsa (`THROW_SPEED`) lancia; in corsa basta una lettura con le dita che si allargano; il bordo della vista ferma l'oggetto, non la velocità; conta anche la spinta in avanti (la mano che rimpicciolisce o cresce). Nel diario le righe `g` = mano che tiene.

## Siti XR (2026-12-30, in prova)
Chiesto dall'utente: «vorrei poter entrare nei siti XR come se fosse un visore». Android WebView non ha WebXR: `assets/xr/webxr.js` lo aggiunge prima degli script della pagina (`addDocumentStartJavaScript`), scritto dalla specifica, senza codice di altri.
- `ui/XrActivity` = browser in una finestra del desktop; `vr/WebXr` = testa e comandi per la pagina; `SpatialRenderer.drawSite` stende l'immagine attorno a chi guarda (due affiancate se gli occhiali sono in 3D).
- La pagina scrive il numero del fotogramma in un quadratino nell'angolo (`_stamp`): `XrLog` ne ricava il ritardo e l'immagine si raddrizza sulla testa di adesso. Solo rotazione.
- **Mani = due controller di movimento** (chiesto: «vorrei che vedesse le mani come motion controller»): `vr/XrHands` (solo conti, `XrHandsTest`). Posizione 1,5:1 dalla camera, la prima mano parte da dove starebbe un controller tenuto comodo; raggio dalla spalla alla mano, con una mano sola verso il puntatore; il polso piegato inclina solo l'impugnatura; pizzico = grilletto, pugno = presa, per mano. Di chi è la mano si decide con due mani in vista e poi non cambia (le mani si incrociano). Senza mani: sguardo, clic o A. Col joypad i controller stanno accanto a chi guarda.
- Fuori: tre dita, B, Indietro. Non ci sono: mani articolate (`hand-tracking`, voluto: i siti devono vedere controller), hit-test, layers, confini della stanza: un sito che li *pretende* riceve un rifiuto.
- **Da Chrome** (`desktop/PageJump`): Chrome sui telefoni entra in VR solo con Cardboard e apre la lettura di un codice QR, che prende anche la camera alle mani. Quando compare si torna indietro, si legge l'indirizzo dalla barra (`pageAddress`, AIDL 50, unico testo letto dalle altre app) e si apre la pagina nei Siti XR. Il riquadro «Siti XR» fa lo stesso con la pagina aperta. Mai l'indirizzo nel registro né in un comando di shell.
- **Portali e gioco dopo** (chiesto: «intendevo anche il sito dopo»): un gioco in un riquadro (iframe) chiede alle pagine di fuori di allargarlo (`cover`/`grow`, popover = sopra a tutto); se invece il portale cambia pagina, la nuova riceve `sessiongranted` e rientra da sola (`Bridge.granted`). Il browser si presenta come un visore (`XrActivity.headset`).
- La libreria dei livelli di Meta (webxr-layers-polyfill) sostituisce `renderState` sul **prototipo** di XRSession: dentro webxr.js si usa `_st`, mai `this.renderState`.
- Provato nel browser del PC con testa e mani finte: three.js, A-Frame, nxtwebxr.com fino al gioco dentro il riquadro, A-Painter, Suika, Heavy Bag Trainer, Plockle, Project Flowerbed. A-Frame punta con l'impugnatura, non col raggio: vedi `gripFor`. **Non provato**: sul telefono e negli occhiali; mani vere, passaggio da Chrome, fluidità e ritardo sono da vedere.
