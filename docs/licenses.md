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
- Phonon runtime wrapper from gradium-ai/xn-ptts (MIT or Apache License 2.0)
- JNA (Apache License 2.0 or LGPL 2.1)
- OkHttp (Apache License 2.0)
- [TinyASR runtime](https://github.com/dkaraush/tinyasr) used for Telegram’s speech recognition model (Apache License 2.0)

## Voice models

The voices are not part of the app. You download them in Settings › Voices.

- Phonon 31M English and its voices by Gradium (Apache License 2.0). The voice samples inside the app were made with this model.

## Caption model

The caption model is not part of the app. Download it from Captions in Settings or in the Android player.

- TinyASR English by Telegram (Apache License 2.0) with Silero VAD (MIT).

Each library remains under its own license. See the project's dependency manifest (`gradle/libs.versions.toml`) for the complete list.
