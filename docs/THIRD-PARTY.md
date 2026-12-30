# Third-party components

Real Dex for Glasses itself is covered by [its own licence](../LICENSE.md). The parts below belong to their authors and keep their licences.
The full texts are in [docs/licenses](licenses). None of these components has been modified.

## Core

| Component | Used for | Licence |
|---|---|---|
| [Shizuku API](https://github.com/RikkaApps/Shizuku-API) 13.1.5 | starting the shell service | [MIT](licenses/MIT-shizuku-api.txt), Copyright (c) 2021 RikkaW |
| [AndroidHiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass) 4.3 | system APIs from the shell service | [Apache-2.0](licenses/Apache-2.0.txt), LSPosed |
| [Kotlin standard library](https://github.com/JetBrains/kotlin) | language runtime | [Apache-2.0](licenses/Apache-2.0.txt), JetBrains s.r.o. and contributors |
| [AndroidX](https://github.com/androidx/androidx) | annotations, small helpers, WebKit for XR sites | [Apache-2.0](licenses/Apache-2.0.txt), The Android Open Source Project |
| [Familjen Grotesk](https://github.com/Familjen-Sthlm/Familjen-Grotesk) (font) | the interface | [OFL-1.1](licenses/OFL-1.1-familjen-grotesk.txt), Copyright 2021 The Familjen Grotesk Project Authors |

## Hands, 6DoF, 3D, start without Shizuku

| Component | Used for | Licence |
|---|---|---|
| [MiDaS v2.1 small](https://github.com/isl-org/MiDaS) (model) | depth estimation, 2D to 3D | [MIT](licenses/MIT-midas.txt), Copyright (c) 2019 Intel ISL |
| [MediaPipe Tasks](https://github.com/google-ai-edge/mediapipe) 0.10.26 | hand and face tracking | [Apache-2.0](licenses/Apache-2.0-mediapipe.txt), The MediaPipe Authors |
| MediaPipe Hand Landmarker (model) | hand tracking | [Apache-2.0](licenses/Apache-2.0-mediapipe.txt), Google |
| MediaPipe BlazeFace short range (model) | finding the face for 6DoF | [Apache-2.0](licenses/Apache-2.0-mediapipe.txt), Google |
| [ARCore SDK](https://github.com/google-ar/arcore-android-sdk) 1.51.0 | position of the phone in the room, for walk-around 6DoF | [ARCore Additional Terms of Service](https://developers.google.com/ar/develop/terms) and [Google APIs Terms of Service](https://developers.google.com/terms), Copyright Google LLC ([notice](licenses/ARCore-notice.txt)) |
| [LiteRT](https://github.com/google-ai-edge/LiteRT) 1.4.0, with [TensorFlow](https://github.com/tensorflow/tensorflow) and [FlatBuffers](https://github.com/google/flatbuffers) code | running the depth model | [Apache-2.0](licenses/Apache-2.0-tensorflow-litert.txt), The TensorFlow Authors, Google |
| [Guava](https://github.com/google/guava), [Flogger](https://github.com/google/flogger), Google Transport API | used by MediaPipe | [Apache-2.0](licenses/Apache-2.0.txt), Google |
| [Protocol Buffers](https://github.com/protocolbuffers/protobuf) (javalite) | used by MediaPipe | [BSD-3-Clause](licenses/BSD-3-Clause-protobuf.txt), Copyright 2008 Google Inc. |
| [libadb-android](https://github.com/MuntashirAkon/libadb-android) 3.1.1 | pairing with the phone's own wireless debugging | GPL-3.0-or-later **or** Apache-2.0: used here under [Apache-2.0](licenses/Apache-2.0.txt), Copyright 2021 Muntashir Al-Islam |
| [spake2-java](https://github.com/MuntashirAkon/spake2-java/tree/2.2.1) 2.2.1 | pairing code exchange | [LGPL-3.0](licenses/LGPL-3.0-spake2.txt) (which refers to the [GPL-3.0](licenses/GPL-3.0-referenced-by-LGPL.txt)), Copyright 2021 Muntashir Al-Islam |
| [Bouncy Castle](https://www.bouncycastle.org/) 1.81 | cryptography for the above | [MIT style](licenses/MIT-bouncy-castle.txt), Copyright (c) 2000-2026 The Legion of the Bouncy Castle Inc. |
| [Conscrypt](https://github.com/google/conscrypt) 2.5.3 | TLS 1.3 for the above | [Apache-2.0](licenses/Apache-2.0-conscrypt.txt), The Android Open Source Project ([notice](licenses/NOTICE-conscrypt.txt)) |
| [BoringSSL](https://github.com/google/boringssl) code | inside Conscrypt and spake2-java | [several, listed in its licence file](licenses/boringssl.txt) |

**About the LGPL library.** spake2-java is used unmodified; its source code is at the link above. It is a separate library inside the APK
(`libspake2.so` and its Java classes): you may replace it with your own modified version, and the Real Dex for Glasses licence allows what is
needed to do so.

## Documentation only

The USB protocol of the glasses' sensor was learned from the notes in
[william2535/ray-neo-fix](https://github.com/william2535/ray-neo-fix). No code from that project is used.

The USB protocol of the XREAL Air series was learned from [ar-drivers-rs](https://github.com/badicsalex/ar-drivers-rs) (MIT, Copyright (c) 2023
Alex Badics), itself based on nrealAirLinuxDriver by Tobias Frisch. The driver here is written from scratch in Kotlin.
