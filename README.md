# Raven · Legacy Android source

**Archived on 1 January 2027.** This repository is read-only. Maintenance, security updates, issue responses and pull request reviews have ended.

**[Get the final Android 1.19 and macOS 1.10 sources on KMP](https://github.com/Emerald-Realm/Vultr/tree/KMP)**

This branch preserves the earlier Android 1.7 player and serves the [archive website](https://emerald-realm.github.io/Vultr/). The site and policy documents describe the final open-source edition.

## Build Android 1.7

Install JDK 25 and Android SDK 36. Set `ANDROID_HOME` to the SDK directory and run `./gradlew --no-scan :app:assemblePlayDebug` from this branch. The debug APK appears in `app/build/outputs/apk/play/debug/`. No release signing credentials are required.

Use a fresh clone if you worked on this project before the archive date. Merging older history can restore files removed during cleanup.

[Build the final version](docs/development.md) · [FAQ](docs/faq.md) · [Privacy](docs/privacy-policy.md) · [Terms](docs/terms.md) · [Third-party licenses](docs/licenses.md)

Raven is an independent fork of [Voice](https://github.com/PaulWoitaschek/Voice), © Paul Woitaschek and contributors. The source remains available under [GNU GPLv3](LICENSE.md). See [Attribution](ATTRIBUTION.md).
