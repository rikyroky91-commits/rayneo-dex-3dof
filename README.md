# RayNeo Desk

### A full desk of screens, in your pocket.

Plug RayNeo Air 4 Pro glasses into a Samsung Galaxy and the **real Samsung DeX** opens in front of you, on up to **five big screens that stay
where you put them** when you turn your head. The phone goes black in your hand and becomes the mouse. No PC, no dock, no root.

[![Download APK](https://img.shields.io/badge/Download-RayNeoDesk.apk-2e6ee6?style=for-the-badge&logo=android&logoColor=white)](https://github.com/rikyroky91-commits/rayneo-dex-3dof/releases/latest/download/RayNeoDesk.apk)
[![Latest release](https://img.shields.io/github/v/release/rikyroky91-commits/rayneo-dex-3dof?label=version)](https://github.com/rikyroky91-commits/rayneo-dex-3dof/releases/latest)
[![Build](https://img.shields.io/github/actions/workflow/status/rikyroky91-commits/rayneo-dex-3dof/build-apk.yml?branch=main&label=build)](https://github.com/rikyroky91-commits/rayneo-dex-3dof/actions)

[![Looking around five floating DeX screens](docs/demo/tour.webp)](https://github.com/rikyroky91-commits/rayneo-dex-3dof/releases/download/demo/rayneo-desk-demo.mp4)

**[▶ Watch the 31-second video](https://github.com/rikyroky91-commits/rayneo-dex-3dof/releases/download/demo/rayneo-desk-demo.mp4)**

*Captured from the picture sent to the glasses, with the preview build. The head movement is scripted and the pages are samples.*

| | |
|---|---|
| ![Two DeX windows side by side](docs/demo/desk.jpg) | ![A wide window on the screen to the left](docs/demo/code.jpg) |
| ![A report and the calculator on the screen to the right](docs/demo/report.jpg) | ![A landscape on the screen above](docs/demo/film.jpg) |

![How it works](docs/how-it-works.svg)

## Why it is different

**It is DeX itself, not a launcher that looks like a desktop.** Your apps, your taskbar and your files, in windows you can snap, resize and
tile. Plugged in directly, the glasses show one flat picture that moves with your head. Here each screen has its own place in the room.

**The phone is the controller.** Point it like a laser, tap to click, and pick up a keyboard only when you touch a text field. The rest of the
time its screen is pure black.

**It gets around limits that normally need root.** Trusted virtual displays that wake DeX up, films that stay fixed
in space, sound sent to the glasses, window controls that Samsung does not draw there: all from a regular APK.

**It is measured, not promised.** Five screens run at a steady 60 fps, head tracking reads the glasses' own sensor about 495 times a second,
and [every feature below says whether it has been tried on real glasses](#what-has-been-tested).

## What you can do with it

| | |
|---|---|
| 🖥️ **Surround yourself with screens** | One in front, then left, right, above and below. The pointer crosses from one to the next, and an arrow in each title bar sends a window over. Flat or curved, near or far, up to 4K each. |
| 🪟 **Work with real windows** | Drag, resize from any edge, minimise, maximise, full screen. Snap to halves and quarters, and the other half fills itself. Shared edges move together. |
| 📱 **Point with the phone** | Air mouse or touchpad on a black screen. Two fingers scroll, pinch zooms, volume keys click. Three fingers bring all the screens closer. |
| ⌨️ **Type when you need to** | Touch a text field in DeX and the Samsung keyboard appears on the phone, with Esc, Tab, arrows, copy and paste. |
| 🎬 **Watch in Cinema** | YouTube, Netflix, Prime Video, Disney+ and others open on the glasses' own display, the route Android leaves open for HDR and protected streams. The picture can still stay fixed in space. |
| 🔊 **Hear it from the glasses** | Samsung leaves the sound on the phone. The app moves it, and leaves headphones alone. |
| 🎮 **Play** | A Bluetooth controller's buttons go to the game instead of the phone. |

## Coming next: the preview

These are built and pass the automated tests, and **the first trials on real glasses have started**: expect rough edges. They are not in the
download above.
[Where to get the preview](#try-the-preview).

![The new app: setup, home, settings and head movement](docs/screens/app.png)

| | |
|---|---|
| 🤏 **Use your hands** | No mouse, no keyboard, nothing to hold. Point at a window through the lenses and pinch to touch it. A V sign opens the context menu, three fingers go back, two hands zoom, and a keyboard appears in the glasses when you touch a text field. The phone tracks you with its front or rear camera, upright or sideways, on a stand or in your chest pocket. |
| ☰ **Holo Desk** | A menu that floats in front of the screens. Hold a fist for a second, tap with four fingers or press ☰ in the taskbar. Windows, copy and paste, volume, screens and films, in Cinema too. |
| 🪑 **Lean in** | Seated 6DoF: move closer or to the side and the screens stay put. The glasses have no camera, so the phone's finds your face. |
| 🌌 **A room for your films** | Put a video in full screen and it moves to Cinema by itself, in a dark room lit by the colours of the film. |
| 🧊 **Turn 2D into 3D** | A neural network on the phone gives depth to the whole desktop: videos, photos, games. Side-by-side and top-bottom 3D films work too. |
| ⚡ **Start without Shizuku** | Pair once with a six-digit code. After a reboot the app starts its own service. |
| ✨ **An app anyone can use** | One step at a time to get going, plain words for every setting, advanced options tucked away but all there. English, Italian, Spanish, French, German and Brazilian Portuguese: tap 🌐 on the first page. |
| ✋ **Drag inside web pages** | Tap, put your finger straight back down and move: it selects text and moves cards and files, without clicking them first. |
| 🕶️ **XREAL Air, Air 2 and Air 2 Pro** | First support for their motion sensor, written from the public protocol. **Nobody has tried it on real glasses yet**: if you own a pair, please tell us. |

![Holo Desk and the keyboard, both inside the glasses](docs/screens/holo-desk.png)

*Pictures drawn by the app's own code. Below, the real Holo Desk captured from the glasses' picture, in Italian because it follows the phone's language.*

![Holo Desk floating over two windows](docs/demo/holo-desk.jpg)

**Your camera stays yours.** It is off until you turn on hands or seated 6DoF. Images are processed on the phone, never saved and never sent.

## What you need

- A **Samsung Galaxy with DeX**. Developed on a Galaxy S26+ with Android 17 and One UI 8.5; other models are untested.
- **RayNeo Air 4 Pro** glasses. Without them you get a 3D preview on the phone.
- [**Shizuku**](https://shizuku.rikka.app/), free, for the current release.

## Get started

1. Install Shizuku and start it with *Developer options → Wireless debugging*. It has to be started again after every reboot.
2. Download [**RayNeoDesk.apk**](https://github.com/rikyroky91-commits/rayneo-dex-3dof/releases/latest/download/RayNeoDesk.apk) and open it.
   Updates install over the old version. Coming from v0.1.29 or older, uninstall it once: the signing key changed.
3. Open the app, allow Shizuku, plug in the glasses and allow USB access.
4. Tap **Avvia desktop** (Start desktop), look straight ahead and hold two fingers still on the phone to recenter.

The current release is in Italian. The buttons you need: *Mouse aereo* = air mouse, *Ricentra* = recenter, *Affianca* = tile windows,
*＋ Schermo* = add a screen, *Ferma desktop* = stop. The preview follows the phone's language.

### Gestures on the black screen

![Phone controls](docs/phone-remote.svg)

### If the screen moves the wrong way

Run *Prova occhiali · test guidato* (guided glasses test). It asks you to turn your head three times, works out how the sensor is mounted and
sets the axes for you. By hand: *Assi A* flips up and down, *Assi B* flips left and right, *Giro inv.* flips the rotation.

### Back to normal

Tap **Ferma desktop** or close the app. The virtual screens go away and open apps return to the phone.

## Try the preview

Open the latest green run of the
[preview branch](https://github.com/rikyroky91-commits/rayneo-dex-3dof/actions/workflows/build-apk.yml?query=branch%3Ahdr-ambiente-6dof-3d)
while signed in to GitHub and download `rayneo-desk-apk` at the bottom. It installs over the release. Expect rough edges, and please
[open an issue](https://github.com/rikyroky91-commits/rayneo-dex-3dof/issues) with what you find.

## What has been tested

| | |
|---|---|
| ✅ **On the glasses** | DeX in 3DoF, level horizon and recentering, air mouse, five screens at 60 fps, sound, Cinema opening and returning, Cinema fixed in space at about 60 fps |
| ✅ **On the phone** | Windows, snapping and tiling, keyboard, touchpad, volume keys, scroll and zoom gestures and controller buttons (both simulated) |
| ⚠️ **Still being judged** | How HDR looks in Cinema, protected streams while fixed in space, slow drift over long sessions, back-tap click, real games, the guided test |
| 🧪 **In early trials** | Everything under [Coming next](#coming-next-the-preview): some parts tried briefly on the glasses, others not yet |

**Known limits.** The glasses run at 60 Hz from the phone. HDR and protected video cannot appear on the virtual desktop, only in Cinema.
Android hides the window bars while its own Settings app is open. Netflix and similar cannot be converted to 3D by the app.

<details>
<summary><b>How it works, for the curious</b></summary>

- A small service running as the `shell` user creates trusted virtual displays with their own focus. Samsung starts DeX on them.
- Each display renders straight into an OpenGL ES 3 texture, drawn as a panel in space with the head pose predicted ahead of time.
- Head pose comes from the glasses' motion sensor over USB HID, with bias estimated while you wear them and the horizon taken from gravity.
- In Cinema the video stays on the physical display and the compositor moves a mirrored layer, so Android still handles it as HDR.
- Title bars are overlays placed over each DeX window.
- *Preview:* drawing waits until just before the display needs the frame; depth comes from MiDaS and hands from MediaPipe, both on the phone.

</details>

<details>
<summary><b>Build it yourself</b></summary>

Every push to `main` runs the tests, builds with GitHub Actions and publishes a signed
[release](https://github.com/rikyroky91-commits/rayneo-dex-3dof/releases). Locally: JDK 17 and Android SDK 35, then
`gradle testDebugUnitTest assembleDebug`.

</details>

## Licence

Copyright © 2026 rikyroky91-commits. **All rights reserved.** You can install the app from the Releases for personal use and read the code.
Copying, modifying, redistributing or republishing the app or its code, in whole or in part, needs written permission.
Full terms: [LICENSE.md](LICENSE.md).

## Credits

The USB protocol of the RayNeo Air 4 Pro sensor was documented by
[william2535/ray-neo-fix](https://github.com/william2535/ray-neo-fix). The code here is written from scratch.
The app uses components by other authors, each with its own licence: see [the full list](docs/THIRD-PARTY.md).

Not affiliated with Samsung or RayNeo. Samsung DeX and RayNeo are trademarks of their owners.
