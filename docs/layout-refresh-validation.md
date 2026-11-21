# Android layout refresh validation

31 October 2026. Working branch: `codex/layout-refresh`, based on `f2dcc84` (`android-apk-handoff`). The application changes remain local working-tree changes at this handoff; no production publication was performed.

## Implemented

- `Knight/` is ignored. The original interface remains Minimal; Default provides six layouts, bottom navigation, a persistent live mini player, sorting, and the updated profile/export flow.
- Legacy-install detection is captured before startup scanners can create a new database. Its result and the selected mode are persisted. Minimal retains its independent legacy grid preference; switching modes does not overwrite it.
- Default layouts: Row, Wood Shelf, Adaptive Shelf, 2×2 Card, 2×2 Grid, 3×3 Grid. The wood appearance is drawn natively with grain, back panels, ledges and cover depth. Adaptive surfaces use theme colors.
- Sorting persists title/author/date-added/publication-date order and direction; missing author/year metadata remains last in either direction.
- Profile Today/Week/Month/Year views use recorded listening dates. A PNG share/save card uses selected-period listening duration and explicitly labels lifetime completion and level metrics. The export contains no device frame or navigation.
- Chapter folders are no longer inferred as collections because of a large chapter or artwork subdirectory. Root-mode preview and scanning reuse the same book-root resolver. Explicit folder-mode selection remains available for ambiguous collections.
- MP4 timing tables retain compressed sample runs with indexed lookup instead of expanding millions of samples. Metadata buffers and Matroska attachments are bounded; cover retrievers are closed; one failed scan can be retried. Debug logging includes exception stacks.

## Verification

Successful complete host-suite command:

```sh
JAVA_HOME=/opt/homebrew/opt/openjdk@17 ./gradlew \
  :app:assemblePlayDebug :app:bundlePlayDebug voiceUnitTest \
  -x :features:cover:testDebugUnitTest --max-workers=2 --console=plain
```

The known pre-existing live-network cover-search test is excluded as in the existing CI workflow. Current non-cover result files contain **217 tests, zero failures**. Final changed UI and scanner areas were rebuilt/retested after the full run, including the new sorting tests. `git diff --check` passes.

New regression coverage includes:

- A large chapter and artwork subfolder remain one book; 150 split chapters remain one book; nested libraries and multi-disc grouping.
- A 30-million-sample MP4 timing table stays compact; malformed table rejection; efficient indexed access across 100,000 short runs.
- Fresh-mode choice survives startup database creation and repeated initialization; existing data selects Minimal.
- Week/month/year boundaries, future/invalid date exclusion, hours/minutes normalization.
- Unknown authors/publication dates remain last in descending sorts.

## Emulator observations

Android 16/API 36, `Palace_Verification`, package `io.github.emeraldrealm.raven.debug`:

- Existing-install state retained Minimal. Voluntary switch to Default persisted through a process restart; navigation and profile export remained available afterward.
- Prepared three synthetic, valid WAV books with **100 chapter files each** and artwork subdirectories. Preview showed three books with 100 files each. Database inspection after scanning confirmed three separate book records with 100 chapters each, plus the pre-existing one-chapter test book: **301 chapter rows total**.
- Started playback of the first imported book during the test. The media session remained PLAYING and had a 100-entry queue; it advanced to later chapters while the app remained alive. No AndroidRuntime fatal exception was recorded during that import/playback run. A single post-run memory sample was approximately 121 MiB PSS; this is not a peak-memory benchmark.
- Share generated a valid 840×1120 PNG and opened the Android share sheet. Normal Save image completed through the document picker and produced a nonempty PNG (39,944 bytes) at the user-selected test location.
- A cold boot initially stalled during Android class verification and system startup. After package compilation/warm-up, a measured cold app launch completed in about two seconds. This emulator event is not evidence of the user's original import crash.

The synthetic books are small chapter files; the user's original large books were unavailable. The original audiobook is unavailable, so its complete import has not been replayed. The subsequently supplied production stack trace identifies `OutOfMemoryError` in `ArrayList.grow` called by `SttsVisitor.visit`. This is the exact per-sample expansion removed by the compressed timing-table implementation; the 30-million-sample regression exercises that method. The separate chapter-folder grouping defect also has regression coverage.

## Production crash trace follow-up

The supplied Play 1.7/code 8 trace reports `OutOfMemoryError` at `ArrayList.grow` → `SttsVisitor.visit` → `Mp4BoxParser` → `Mp4ChapterExtractor`. The old visitor materialized one boxed duration for every audio sample. A long audiobook can therefore allocate tens of millions of list entries even when its source timing table has only one or two runs.

The replacement retains run counts/deltas and cumulative endpoints; indexed lookup uses binary search. Storage follows the number of timing runs, rather than the expanded audio sample count. The parser also rejects truncated timing tables before allocating the run list.

After receiving the trace, the existing regression was rerun with the test JVM limited to **256 MiB**. It invokes the actual `SttsVisitor.visit` with 30,000,003 samples represented by two timing runs, and verifies boundary values and logical length. All **three targeted tests passed**, zero failures/errors (test execution 0.044 seconds):

```sh
JAVA_HOME=/opt/homebrew/opt/openjdk@17 ./gradlew \
  :core:scanner:testAndroidHostTest --tests voice.core.scanner.mp4.SampleDurationsTest \
  -I ../artifacts/verification/scanner-memory-limit.gradle \
  -Dorg.gradle.unsafe.isolated-projects=false --no-configuration-cache \
  --max-workers=2 --console=plain
```

The external init script sets test `maxHeapSize = "256m"` and forces test execution. Initial harness attempts hit Gradle isolated-project/configuration-cache restrictions; the command above disables those for this diagnostic run and completed successfully. No application source changed after final release generation. Log: `artifacts/verification/scanner-memory-regression.log`; build scan: [external scan link removed] .

## Two-axis review

Standards review identified a mode-initialization race, inefficient compressed-timing lookup, and missing accessible playback labels. These were addressed with pre-scanner bootstrap capture, cumulative sample endpoints/binary search and explicit play-button semantics.

Spec review identified stale dock progress, unknown metadata sort placement, and new Profile controls leaking into Minimal. These were addressed with live playback overlays, missing-value ordering outside reversal, and mode-gated profile additions.

## Artifacts and signing

The existing Raven upload key supplied locally was used; no replacement key was generated. The repository signing properties are ignored, permissions are restricted, and passwords were not printed or copied into the repository. `Knight/` remains ignored.

Final signed release command passed after the dark mini-player title-color fix:

```sh
JAVA_HOME=/opt/homebrew/opt/openjdk@17 ./gradlew \
  :app:assemblePlayRelease :app:bundlePlayRelease \
  -Pvoice.versionName=1.8 -Pvoice.versionCode=9 --max-workers=2 --console=plain
```

- Package: `io.github.emeraldrealm.raven`, version **1.8 / code 9**, min API 28, target API 36.
- The user confirmed the current Play version is **1.7 / code 8**.
- Signer certificate SHA-256: `BDA5B91E95AE440EC3AAE1117284EE84312C5979DA65FD6A8D1BA2DDB4FB42A2`.
- APK signature verified with `apksigner`; AAB signature verified with `jarsigner`. The self-signed upload certificate produces trust warnings in jarsigner. The bundle also produces ZIP-entry ordering warnings with that verifier; Gradle completed bundle signing successfully.
- Final APK installed on the API 36 emulator and cold-launched successfully in 1,036 ms. Fresh-install Default mode persisted across restart (`schemaVersion: 1`).
- No Play upload was performed. App source remains local on `codex/layout-refresh`; iOS is deferred.

Release artifacts are outside the repository in `../artifacts/`. The earlier debug preview artifacts are also retained there; the final dark-title fix is in the release artifacts.

- `Raven-1.8-code9.apk` — 7,100,923 bytes; SHA-256 `d9439ba37a78f7e86ada54ccf2e716ccf4f0ec9a2bbe0a7eda356204bfa70d69`.
- `Raven-1.8-code9.aab` — 9,264,466 bytes; SHA-256 `2f789680b87a25ddea6cd1185e2ad6e0117b36ba6c218115e050e98782b2a532`.

Build log: `artifacts/verification/signed-release-build.log`. Build scan: [external scan link removed]

## Play native-symbol warning follow-up

Pinned installed NDK 27.1.12297006 (the default 28.2 toolchain was absent) and changed debugSymbolLevel from FULL to SYMBOL_TABLE: AndroidX DataStore retains function symbols, but no full DWARF debug data. Native extraction/merge passed. `artifacts/Raven-1.8-code9-native-debug-symbols.zip` contains DataStore symbols for four ABIs. Each input library used for extraction matches its library in the original signed code-9 AAB byte-for-byte. These libraries have no GNU build-ID note, so byte equality was used. The graphics-path dependency arrives stripped; its symbols cannot be recovered locally. Original APK/AAB artifacts were not replaced. Upload the supplementary ZIP for version 9 in Play Console. Future bundles will include available metadata automatically.
