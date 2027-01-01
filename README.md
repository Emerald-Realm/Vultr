# Raven

**Archived on 1 January 2027.** This is the final open-source edition. Maintenance has ended. There will be no further updates, security fixes, issue responses or pull request reviews in this repository.

Raven plays local audiobooks and opens e-books on Android and macOS. This branch contains the final Android **1.19** (code 29) and macOS **1.10** (build 9) sources. The [main branch](https://github.com/Emerald-Realm/Vultr/tree/main) preserves the earlier Android 1.7 player and hosts the documentation.

## Build your own copy

Start with [the build guide](docs/development.md) for prerequisites and the optional voice and caption engines. No release signing files or API keys are required for a debug build.

- **Android** · Install JDK 25 and Android SDK 36, then run `./gradlew --no-scan :app:assemblePlayDebug`. The APK appears in `app/build/outputs/apk/play/debug/`.
- **macOS** · On Apple silicon with Xcode, JDK 25 and Rust installed, run `RAVEN_BUILD_ONLY=1 ./apple/scripts/run-mac.sh`. The result is `apple/build/Raven.app`. See the [Apple guide](apple/README.md) for platform details.

If you cloned the repository before the archive date, start from a fresh clone. The history was cleaned before archiving. Merging an older clone can restore removed files.

## Documentation

[FAQ](docs/faq.md) · [Privacy](docs/privacy-policy.md) · [Terms](docs/terms.md) · [Architecture](docs/architecture.md) · [Third-party licenses](docs/licenses.md)

## License

The archived code remains available under the [GNU GPLv3](LICENSE.md). Raven is an independent fork of [Voice](https://github.com/PaulWoitaschek/Voice), © Paul Woitaschek and contributors. See [Attribution](ATTRIBUTION.md).
