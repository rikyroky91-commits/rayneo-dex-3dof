# Real Dex for Glasses

### A full desk of screens, in your pocket.

Plug RayNeo Air 4 Pro glasses into a Samsung Galaxy and the **real Samsung DeX** opens in front of you, on up to **five big screens that stay
where you put them** when you turn your head. The phone goes black in your hand and becomes the mouse. No PC, no dock, no root.
Other Android phones with USB-C video get the app's own desktop instead (new, untested).

*Formerly RayNeo Desk. An independent project, not affiliated with or endorsed by Samsung or RayNeo. Samsung DeX is a trademark of Samsung.*

[![Download APK](https://img.shields.io/badge/Download-RayNeoDesk.apk-2e6ee6?style=for-the-badge&logo=android&logoColor=white)](https://github.com/rikyroky91-commits/rayneo-dex-3dof/releases/latest/download/RayNeoDesk.apk)
[![Latest release](https://img.shields.io/github/v/release/rikyroky91-commits/rayneo-dex-3dof?label=version)](https://github.com/rikyroky91-commits/rayneo-dex-3dof/releases/latest)
[![Build](https://img.shields.io/github/actions/workflow/status/rikyroky91-commits/rayneo-dex-3dof/build-apk.yml?branch=main&label=build)](https://github.com/rikyroky91-commits/rayneo-dex-3dof/actions)

[![Looking around five floating DeX screens](docs/demo/tour.webp)](https://github.com/rikyroky91-commits/rayneo-dex-3dof/releases/download/demo/rayneo-desk-demo.mp4)

**[▶ Watch the 31-second video](https://github.com/rikyroky91-commits/rayneo-dex-3dof/releases/download/demo/rayneo-desk-demo.mp4)**

*Captured from the picture sent to the glasses, with a test build. The head movement is scripted and the pages are samples.*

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
| 🎮 **Play** | A Bluetooth controller's buttons go to the game instead of the phone. No controller? The phone can become one (new, see below). |

## New in this version

**These features are new and only partly tried on real glasses: expect rough edges.** They pass the automated tests, and
[the table below](#what-has-been-tested) says what has been tried. Everything above works without them.

![The new app: home, the VR lounge, settings and the tutorial](docs/screens/app.png)

| | |
|---|---|
| 🤏 **Use your hands** | No mouse, no keyboard, nothing to hold. Your head carries the pointer, your hand fine-tunes it, and a pinch clicks, drags or scrolls. The pointer is drawn to the nearest button, as strongly as you like. A short V sign opens the context menu, a held one recenters the view, three fingers go back, two hands zoom, and a keyboard appears in the glasses when you touch a text field. The phone tracks you with its front or rear camera, upright or sideways, on a stand or on your chest. A spoken **pinch test** in Settings tells you how many of your pinches it catches, no glasses needed. |
| ☰ **A dashboard like a VR headset's** | Hold a fist for a second, tap with four fingers, press ☰ in the taskbar or Win + H. All your apps with the recent ones first, quick settings and sliders on the right, open windows at the bottom. A smaller one floats over films in Cinema. |
| 🖱️ **A real mouse and keyboard** | Plug them in or pair them and the desk behaves like a PC: Win + arrows snaps, Alt + Tab switches, Win + E opens files, Win + D shows the desktop. In games the mouse can be captured, as on Windows. |
| 🔎 **A 2K desktop** | 2560 × 1440 by default, drawn with a sharper filter. 900p, 1080p and 4K are in Settings. |
| 🕹️ **The phone as a gamepad** | Hold it sideways: sticks that start where your thumbs land, triggers, buttons, and gyro aiming. Games see a real controller. |
| 🪑 **Lean in** | Seated 6DoF, now combining the camera with the glasses' motion sensor for less lag: move closer or to the side and the screens stay put. The glasses have no camera, so the phone's finds your face. |
| 🚶 **Walk around it** | Wear the phone on your chest, rear camera facing out, and take a few steps: the screens stay where they are in the room, and come along if you go too far. Position comes from Google's ARCore, rotation from the glasses. Works together with your hands. Or keep the phone in your pocket: no camera, it counts your steps from the motion sensors, so it is rougher (it can be off by half a metre). **Both have only been tried briefly, without the glasses.** With the phone on your chest the camera sees a narrower view in this mode, so keep your hand near the middle. |
| 🧭 **Point with your head** | Phone on you and hands off? The pointer goes where you look. Volume − clicks, held it drags; Volume + is the right click, held it opens the dashboard. Move a mouse or a ring that acts as one and it takes over. |
| 🌌 **A room for your films** | Put a video in full screen and it moves to Cinema by itself, in a dark room lit by the colours of the film. |
| 🧊 **Turn 2D into 3D** | A neural network on the phone gives depth to the whole desktop: videos, photos, games. Side-by-side and top-bottom 3D films work too. |
| 🛋️ **Sit in the VR lounge** | Swap the black for a real room: sofa, fireplace, a lake outside, lit by the colours of your screen. The lights come up as it loads. It is also the look of the app itself. |
| 📲 **Phones without DeX (experimental)** | On other Android phones with USB-C video the app brings its own desktop: taskbar, all your apps, windows. **Nobody has tried it on a real phone yet.** On Samsung nothing changes: it is still DeX. |
| ⚡ **Start without Shizuku** | Pair once with a six-digit code. After a reboot the app starts its own service. |
| ✨ **An app anyone can use** | One step at a time to get going, plain words for every setting, advanced options tucked away but all there. English, Italian, Spanish, French, German and Brazilian Portuguese: tap 🌐 on the first page. |
| 🎓 **Learn it in two minutes** | A hands-on tutorial opens the first time: practise every gesture on a pretend desktop, no glasses needed. It is always there in Settings. |
| ✋ **Drag inside web pages** | Tap, put your finger straight back down and move: it selects text and moves cards and files, without clicking them first. |
| 🕶️ **XREAL Air, Air 2 and Air 2 Pro (experimental)** | First support for their motion sensor, written from the public protocol. **Nobody has tried it on real glasses yet**: if you own a pair, please tell us. |

![The dashboard inside the glasses: apps, quick settings and open windows](docs/screens/holo-desk.png)

*Pictures drawn by the app's own code, with sample apps.*

**Your camera stays yours.** It is off until you turn on hands or 6DoF. The app processes images on the phone, never saves them and never sends them.

Walk-around 6DoF only: this application runs on [Google Play Services for AR](https://play.google.com/store/apps/details?id=com.google.ar.core) (ARCore), which is
provided by Google and governed by the [Google Privacy Policy](https://policies.google.com/privacy). While that mode is on, ARCore uses the camera and the phone's
sensors. Never turn it on and ARCore never starts.

While you walk, the app writes the sensor numbers to a file on your phone, to improve the maths later: no images, no place names, nothing is sent. Only the last two walks are kept.

## What you need

- A **Samsung Galaxy with DeX**. Developed on a Galaxy S26+ with Android 17 and One UI 8.5; other models are untested.
- Or, **experimental and untested**, any phone with Android 12 or later, a 64-bit processor and **video output over USB-C** (DisplayPort). Many budget phones
  lack it. The first time, restart the phone once so apps can open in windows. On Xiaomi also turn on *USB debugging (Security settings)*, on OPPO,
  OnePlus and realme *Disable permission monitoring*. This leaves two of Android's developer settings on: `enable_freeform_support` and `force_resizable_activities`.
- **RayNeo Air 4 Pro** glasses. XREAL Air, Air 2 and Air 2 Pro are experimental and untested. Without them you get a 3D preview on the phone.
- For walk-around 6DoF, a [phone supported by ARCore](https://developers.google.com/ar/devices) (the S26+ is) and a chest pocket or lanyard. The glasses cover part of your
  view: watch where you step.
- **Wi-Fi** the first time and after each reboot, to turn on the app's own service. No other app needed. If you already use
  [Shizuku](https://shizuku.rikka.app/), that works too.

## Get started

1. Download [**RayNeoDesk.apk**](https://github.com/rikyroky91-commits/rayneo-dex-3dof/releases/latest/download/RayNeoDesk.apk) and open it.
   Updates install over the old version. Coming from v0.1.29 or older, uninstall it once: the signing key changed.
2. Turn on the phone's *Developer options*, then tap **Turn on now** in the app. Under *Wireless debugging* choose
   *Pair device with pairing code* and type the six digits into the app's notification. Already on Shizuku? Tap **I already use Shizuku**.
3. Plug in the glasses and allow USB access.
4. Tap **Start the desktop**, look straight ahead and hold two fingers still on the phone to recenter.

The app follows the phone's language. To change it, tap 🌐 at the top of the first page.

### Gestures on the black screen

![Phone controls](docs/phone-remote.svg)

### If the screen moves the wrong way

Run **Settings → Glasses → Guided test**. It asks you to turn your head three times, works out how the sensor is mounted and
sets the axes for you. By hand, in the advanced options there: *Flip up and down*, *Flip left and right*, *Flip rotation*.

### Back to normal

Tap **Stop** or close the app. The virtual screens go away and open apps return to the phone.

## Found a problem?

Write from the app, at the bottom of the **Guide**, or [open an issue](https://github.com/rikyroky91-commits/rayneo-dex-3dof/issues) with your phone, glasses and app version.
The guided test ends with a report you can share: it helps a lot, above all with XREAL glasses.
If this version gives you trouble, [v0.1.128](https://github.com/rikyroky91-commits/rayneo-dex-3dof/releases/tag/v0.1.128) is the previous one:
uninstall the app before going back to it.

## What has been tested

| | |
|---|---|
| ✅ **On the glasses** | DeX in 3DoF, level horizon and recentering, air mouse, five screens at 60 fps, sound, Cinema opening and returning, Cinema fixed in space at about 60 fps |
| ✅ **On the phone** | Windows, snapping and tiling, keyboard, touchpad, volume keys, scroll and zoom gestures and controller buttons (both simulated) |
| ⚠️ **Still being judged** | How HDR looks in Cinema, protected streams while fixed in space, slow drift over long sessions, back-tap click, real games, the guided test |
| 🧪 **In early trials** | Everything under [New in this version](#new-in-this-version): some parts tried briefly on the glasses, others not yet |
| ✋ **On the phone, without the glasses** | Hands with the phone on the chest: in one guided test, 10 quick pinches out of 12 and no false clicks in 12 seconds of moving. Long pinches kept breaking; the fix is in this version but not yet tried live. Walk-around position with ARCore: one short session |
| 💻 **Only on an Android 17 emulator** | The new dashboard, the 2K desktop, real mouse and keyboard shortcuts, the phone as a gamepad (without gyro) |
| ❓ **Never tried on real hardware** | XREAL glasses, dragging inside web pages after the latest fix, the 3D lounge in the glasses, head and hand moving the pointer together, walk-around 6DoF while wearing the glasses |

**Known limits.** The glasses run at 60 Hz in HDR and 120 Hz otherwise. On the S26+ switching them to 3D leaves them black: the phone does not offer that mode. HDR and protected video cannot appear on the virtual desktop, only in Cinema.
Netflix and similar cannot be converted to 3D by the app.

<details>
<summary><b>How it works, for the curious</b></summary>

- A small service running as the `shell` user creates trusted virtual displays with their own focus. Samsung starts DeX on them.
- Each display renders straight into an OpenGL ES 3 texture, drawn as a panel in space with the head pose predicted ahead of time.
- Head pose comes from the glasses' motion sensor over USB HID, with bias estimated while you wear them and the horizon taken from gravity.
- In Cinema the video stays on the physical display and the compositor moves a mirrored layer, so Android still handles it as HDR.
- Title bars are overlays placed over each DeX window.
- Drawing waits until just before the display needs the frame; depth comes from MiDaS and hands from MediaPipe, both on the phone.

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
