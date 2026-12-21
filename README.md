# RayNeo Desk

**Samsung DeX on RayNeo Air 4 Pro glasses, as a screen that stays fixed in space, with your phone as the mouse.**

[![Download APK](https://img.shields.io/badge/Download-RayNeoDesk.apk-2e6ee6?style=for-the-badge&logo=android&logoColor=white)](https://github.com/rikyroky91-commits/rayneo-dex-3dof/releases/latest/download/RayNeoDesk.apk)
[![Build](https://img.shields.io/github/actions/workflow/status/rikyroky91-commits/rayneo-dex-3dof/build-apk.yml?branch=main&label=build)](https://github.com/rikyroky91-commits/rayneo-dex-3dof/actions)
[![Latest release](https://img.shields.io/github/v/release/rikyroky91-commits/rayneo-dex-3dof?label=version)](https://github.com/rikyroky91-commits/rayneo-dex-3dof/releases/latest)

RayNeo Desk is an Android app (no root needed) for Samsung Galaxy phones. It runs the real **Samsung DeX** desktop
on a virtual screen and shows it in the **RayNeo Air 4 Pro** glasses as a big flat or curved monitor that stays still
when you turn your head (**3DoF**). The phone screen goes pure black and becomes an **air mouse / touchpad**. The
keyboard only shows up when you click a text field.

Work, browse and watch films from the glasses, with the phone in your hand.

![How it works](docs/how-it-works.svg)

> **Status: experimental.** Built and tested on a Galaxy S26+ (Android 17, One UI 8.5) with the RayNeo Air 4 Pro
> connected. See [What works today](#what-works-today).

## Features

| | |
|---|---|
| 🖥️ **Real DeX in 3DoF** | DeX starts by itself on a 1920×1080 virtual display. The app draws it on the GPU as a flat or curved screen pinned in space, driven by the glasses' own motion sensor. Options: *Segui la testa* (follow head) (the screen slowly follows your gaze) and *Blocca rollio* (lock roll: stays level when you tilt your head). |
| 🪟 **Windows-style windows** | Title bars on every window: drag to move, resize from any edge or corner, minimize, maximize, close. Snap to edges and corners (halves and quarters, the other half fills itself), shared edges move together, one-tap *Affianca* (Tile). |
| 🖥️🖥️🖥️ **Up to five screens** | *＋ Schermo* (add screen) in the DeX taskbar asks where to put another DeX desktop: left, right, above or below the central one. The app has a button for each side too. Turn your head to look at it; the cursor crosses the edges, and the arrow button in a title bar sends the window to the next screen. |
| 🔊 **Sound from the glasses** | Samsung keeps the sound on the phone when a display is connected. The app moves it to the glasses, on the desktop and in Cinema mode, and leaves headphones alone. Switch it off with *Audio: dagli occhiali* (sound from the glasses). |
| 🔍 **Closer / farther** | Slide three fingers up or down on the black pad to bring all screens closer or push them away together. It stands in for walking up to them, since 3DoF does not track your position. |
| 🖱️ **Air mouse on a black screen** | Move the phone to move the cursor and tap to click. Two fingers scroll, pinch zooms, hold two fingers still to recenter. Volume keys are the mouse buttons. Optional: a tap on the back of the phone clicks. Touchpad mode too. |
| ⌨️ **Keyboard on demand** | Click a text field in DeX and the Samsung keyboard pops up on the phone. The screen lights up only while typing, with a row of shortcut keys (Esc, Tab, arrows, Copy, Paste), then goes black again. |
| 🎬 **Cinema mode (HDR)** | Opens YouTube, Netflix, Prime Video, Disney+ or any other app **directly on the glasses' own display**, full screen, so HDR and DRM-protected streams work. The phone becomes a dark remote: air mouse, ⏪ 10 s, ⏯, 10 s ⏩, Back. *Prototype:* the picture can stay fixed in space while you turn your head (**3DoF** button; not tested on the glasses yet). |
| 🌌 **Ambient room** *(untested)* | A video that goes full screen on the desktop moves to Cinema by itself, fixed in space in a dark room lit by the colours of the video. Choose light, a room with a reflection, stars or off. |
| 🪑 **Seated 6DoF** *(untested)* | Lean in or to the side and the screens stay put. The phone's front camera finds your face; the app never reads or stores an image. Off by default. |
| 🧊 **2D to 3D** *(untested)* | With the glasses in 3D, everything on the desktop gets depth, estimated on the phone by a neural network. Soft, natural or strong; everywhere or only for full-screen apps. |
| 🥽 **3D** *(untested)* | With the glasses in 3D (3840×1080) every screen is drawn once per eye, and full-screen side-by-side or top-bottom videos are split between the eyes. |
| 🔋 **Battery friendly** | Minimum brightness and refresh rate on the black pad, phone sensors off while the glasses' sensor is in use, screen-on lock only while the desktop runs. |

## The phone as a remote

![Phone controls](docs/phone-remote.svg)

## Use cases

- **Work and browse**: DeX with resizable windows, snapping, a real cursor and the phone keyboard. A Bluetooth
  keyboard and mouse also work.
- **Films and series in HDR**: use **Cinema**. The video app runs on the glasses' physical display, not on the virtual
  desktop, because Android does not allow HDR or DRM video on a virtual display without root (tested: the virtual
  display reports no HDR support).
- **Games**: casual and mouse-driven games run fine inside DeX. For action games, open the game with
  **Cinema → Altra app…** (Other app): it runs full screen on the glasses with the lowest latency and HDR where supported, and a
  Bluetooth controller is the best way to play. *(Not tested yet.)*

## Install

**Without Shizuku** *(untested)*: open the app, tap *Associa* (Pair) in the *Avvio* section, open *Pair device with pairing code* in
Wireless debugging and type the six digits into the app's notification. After a reboot the app starts by itself; it needs Wi-Fi for that
moment. Otherwise use Shizuku:

1. Install [**Shizuku**](https://shizuku.rikka.app/) and start it with Wireless debugging
   (Developer options → Wireless debugging).
   The app's interface is in Italian; this guide gives the Italian button names with a translation. Shizuku must be started again after every reboot.
2. On the phone, download [**RayNeoDesk.apk**](https://github.com/rikyroky91-commits/rayneo-dex-3dof/releases/latest/download/RayNeoDesk.apk)
   and open it (allow installs from your browser). New versions install over the old one.
   **Coming from v0.1.29 or older?** Uninstall the old app once: releases are now signed with a private key.
3. Open **RayNeo Desk**, allow Shizuku, plug in the glasses (allow USB access) and tap **Avvia desktop** (Start desktop).
4. First time: run the **guided glasses test** (below). It sets up the sensor axes for you.
5. Keep your head still for about 2 seconds (sensor calibration), look straight ahead and tap **Ricentra** (Recenter)
   (or hold two fingers still on the black pad).

Without the glasses, **Avvia desktop** shows a 3D preview on the phone, moved by the phone's own sensors.

### Guided glasses test

In the *Occhiali (taratura)* section tap **Prova occhiali · test guidato** (glasses test). Wear the glasses and follow
the spoken instructions (in Italian): keep still, turn your head right, look up, tilt your head to the right shoulder.
The app then:

- works out how the motion sensor is mounted and sets the axes automatically (no guessing which way is up);
- measures how much the screen drifts while you keep still, and checks the new axes with two quick moves;
- writes a plain-text report (phone, USB sensor, connected screens with resolutions, refresh rates and HDR support)
  that you can share or copy. It is also saved in `Android/data/com.rayneodex/files/`.

### If the screen moves the wrong way

Run the guided test again, or fix the axes by hand from the same section:

- up/down or tilt reversed → **Assi A**
- left/right reversed → **Assi B**
- the screen turns the wrong way or drifts away → **Giro inv.** (invert gyro)

### Going back to normal

Tap **Ferma desktop** (Stop desktop) or close the app: the virtual screen is released and open apps move back to the phone.

## What works today

| Feature | Status |
|---|---|
| DeX on the virtual display, 3D rendering, keyboard on the phone | ✅ tested on the phone |
| Window bars, snapping, resizing, minimize, Tile | ✅ tested on the phone |
| Touchpad, clicks, volume keys | ✅ tested on the phone |
| Cinema mode with YouTube (on the virtual desktop, without glasses) | ✅ tested on the phone |
| Air mouse with the gyroscope | ✅ tested with the glasses |
| Scroll, pinch zoom, three-finger closer/farther | ✅ tested on the phone (simulated touches) |
| Five screens | ✅ steady 60 fps on the glasses |
| Sound routed to the glasses | ✅ checked with YouTube on the desktop and in Cinema mode |
| Back-tap click | ⚠️ built, tuning by hand still to do |
| Head tracking from the glasses (USB sensor, ~495 Hz), level horizon, recenter | ✅ tested with the glasses |
| Guided glasses test with automatic axes | ⏳ not tested live (axis maths covered by automated tests) |
| Cinema mode on the glasses | ✅ opens and returns to 3DoF; HDR quality still to check |
| Games through Cinema mode | ⏳ not tested |

Photos and a video of the app running with the glasses will be added later.

## How it works

- **Shizuku** runs a small service as the `shell` user. It creates a *trusted* virtual display with its own focus
  (the same flags as `scrcpy --new-display`), which makes Samsung start DeX on it, and injects mouse and key events.
- The virtual display renders straight into an OpenGL ES 3 texture (no copies). A `Presentation` on the glasses'
  display draws it as a flat or curved panel, rotated by the head pose (Mahony filter, gyro bias calibration, ~15 ms
  pose prediction).
- Head tracking reads the glasses' IMU over USB HID (`VID 0x1BBB`, `PID 0xAF50`).
- The keyboard uses the display IME policy *fallback*, so the system keyboard appears on the phone and types into DeX.
- Window bars are app overlays placed over each DeX window; windows are moved with `resizeTask`.

## Build

Every push to `main` runs the unit tests, builds the app with GitHub Actions and publishes a
[release](https://github.com/rikyroky91-commits/rayneo-dex-3dof/releases) with `RayNeoDesk.apk`, signed with a
private key kept in the repository secrets (the CI refuses to publish an APK signed with the debug key).
Local build: JDK 17 + Android SDK 35, then `gradle testDebugUnitTest assembleDebug` (signed with the debug key).

## Credits

Third-party components and licences: [docs/THIRD-PARTY.md](docs/THIRD-PARTY.md).

The USB HID protocol of the RayNeo Air 4 Pro sensor is documented in
[william2535/ray-neo-fix](https://github.com/william2535/ray-neo-fix). The code in this repository is written from
scratch.

This project is not affiliated with Samsung or RayNeo. Samsung DeX and RayNeo are trademarks of their owners.
