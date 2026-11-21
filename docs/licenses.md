---
title: Open Source Licenses
permalink: /licenses/
---

# Open Source Licenses

Raven Audiobook Player is free and open-source software.

## Raven's license

Raven is licensed under the **GNU General Public License v3.0 (GPLv3)**. You may use, modify, and redistribute it under the terms of that license. Full text: [LICENSE](https://github.com/Emerald-Realm/Vultr/blob/main/LICENSE.md).

## Based on Voice

Raven is an independent fork of the open-source **[Voice](https://github.com/PaulWoitaschek/Voice)** audiobook player, © Paul Woitaschek and the Voice contributors, also licensed under GPLv3. We gratefully acknowledge their work. Raven is not affiliated with or endorsed by the Voice project.

## Third-party libraries

Raven is built with open-source libraries including, among others:

- AndroidX & Jetpack Compose (Apache License 2.0)
- AndroidX Media3 / ExoPlayer (Apache License 2.0)
- Kotlin & KotlinX Coroutines / Serialization (Apache License 2.0)
- Coil image loading (Apache License 2.0)
- Material Components for Android (Apache License 2.0)
- MediaPipe Tasks Audio, used for Kokoro voices (Apache License 2.0)
- sherpa-onnx, used for Piper voices (Apache License 2.0), with ONNX Runtime (MIT License)
- Phonon runtime wrapper from gradium-ai/xn-ptts (MIT or Apache License 2.0)
- JNA (Apache License 2.0 or LGPL 2.1)
- Apache Commons Compress (Apache License 2.0)
- OkHttp (Apache License 2.0)

## Voice models

Voice models are not part of the app; you download them in Settings › Voices.

- Kokoro 82M, LiteRT build by the litert-community (Apache License 2.0)
- Phonon 31M English and its voices by Gradium (Apache License 2.0)
- Piper voice en_US-lessac-high by Rhasspy (MIT License), packaged by sherpa-onnx, with espeak-ng data (GPL-3.0)

Each library remains under its own license. See the project's dependency manifest (`gradle/libs.versions.toml`) for the complete list.
