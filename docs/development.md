# Build Raven

The final public version is on `KMP`. The `main` branch preserves the older Android 1.7 source and hosts the public documentation. Both branches support local debug builds without a release keystore, a cloud account or a Google Books key.

## Android

Use JDK 25, Android SDK Platform 36, Build Tools 36.0.0 and the Gradle wrapper. Set `JAVA_HOME` and `ANDROID_HOME` to your installations. Run these commands from the repository root. The first build needs network access for dependencies.

```sh
./gradlew --no-scan :app:assemblePlayDebug
./gradlew --no-scan voiceUnitTest
```

Install the APK from `app/build/outputs/apk/play/debug/`. Android creates a local debug key automatically. The current debug variant targets ARM64. The GitHub flavor uses `:app:assembleGithubDebug`.

## Offline speech on KMP

For audiobook generation and captions, build the native engines **before** assembling the APK. Install Rust through rustup and Android NDK 27.1.12297006. If you installed the NDK elsewhere, set `ANDROID_NDK_HOME`. The scripts fetch specific upstream revisions and install cargo-ndk if needed.

```sh
./scripts/build_phonon.sh
./scripts/build_tinyasr.sh
./gradlew --no-scan :app:assemblePlayDebug
```

The scripts put the libraries in the ignored `features/ebook/src/main/jniLibs/` directory. Phonon builds for ARM64 and x86-64. For older ARM64 CPUs without dot product or FP16 instructions, set `ARM64_FEATURES=` when running its script. TinyASR targets ARM64. The app downloads the selected models separately from Settings. Without the native libraries the reader and audio player still build, but the corresponding speech features cannot run.

The book editor can query Open Library without a key. To use your own Google Books quota, set `googleBooksApiKey` in the ignored `local.properties` file. Restrict the key to the Books API and your app signature. A compiled APK can reveal this value.

## macOS on KMP

Use an Apple silicon Mac with Xcode selected as the developer directory, JDK 25 and Rust with Cargo. From the repository root, run the following commands to build the shared Kotlin framework, package the app without launching it and run the Swift tests.

```sh
cd apple
RAVEN_BUILD_ONLY=1 ./scripts/run-mac.sh
swift test
```

The result is `apple/build/Raven.app`. See the [Apple guide](https://github.com/Emerald-Realm/Vultr/blob/KMP/apple/README.md) for Xcode, iOS and the optional voice helper.

## Local files

Keep books, captures, credentials, downloaded models and release packages out of Git. Use synthetic data for tests. Run `python3 scripts/check-public-files.py` against the Git index before sharing a build or source tree. To enable the staged check, run `git config core.hooksPath .githooks`.
