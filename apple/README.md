# Raven for Apple platforms

This folder holds one SwiftUI app for macOS, iPadOS, and iOS. macOS is the first target. All three platforms use the same Swift sources.

## Layout

| Path | Contents |
| --- | --- |
| `App/` | The app entry point, menus, and keyboard shortcuts. |
| `Shared/` | The SwiftUI screens, navigation, theme, and state for every platform. |
| `Shared/Core/SharedCore.swift` | The only Swift file that calls the shared Kotlin code. |
| `Resources/` | Host Grotesk, the badge art, and the app icon. All come from the Android app. |
| `project.yml` | The XcodeGen description of the multiplatform Xcode project. |
| `Package.swift` | A Swift package that builds the macOS app without Xcode. |
| `scripts/run-mac.sh` | Builds the macOS app with the Command Line Tools and opens it. |

## Navigation

Wide windows show a resizable sidebar. Wide windows are the Mac, the iPad, and other large screens. The sidebar has the same places, labels, and Mage icons as the Android dock:

- Audio, E-books, and Book folders are at the top.
- Profile and Settings are pinned to the bottom.

The search field sits at the top of the sidebar. Each page shows its title in large type at the top of the content. The title bar has no separate background, so it matches the page. Page actions, such as the add-folder button, sit on the right of the title row.

Compact iPhone windows use a bottom tab bar instead.

On the Mac, Command-1 to Command-4 open the sidebar places, and Command-comma opens Settings. Command-O adds book folders or single files. You can also drop folders and files on the window.

## Library and playback

Use Command-F to search the selected library, Command-O to add folders or files, and Command-R to refresh it. Each file that you choose is one book. In a folder, each top-level audio file is a book. Each subfolder groups its audio files into one book in natural track order. On macOS, e-books open inside Raven. Use Settings → Appearance to pick Default or Minimal mode, a layout, and separate or combined libraries. Drag the sidebar edge to resize it or double-click to reset it.

The Mac reader uses the same Kotlin EPUB chapter assembly and sentence splitting as Android. Choose a chapter from the reader menu. Open Display for paper colors, typography, page turning, spacing and read-along options. A blank page with the next chapter title separates chapters. Raven saves the line at the top of the page, so a book opens again at the same line. A bar on the cover shows how much of the book you read. PDF files offer the original page and a text view.

Raven follows the EPUB navigation document or the book’s NCX table of contents. When neither points to the reading order, it uses repeated top-level headings within a file and otherwise treats each nonempty file as a section.

Two buttons beside the status filters open panels inside the window. The arrows sort the library by recent use, date added, title, author or publishing date, in both directions. The grid sets the layout and the column count. Auto adapts to the content width. Choose one through eight columns to set a preferred count. Narrow windows temporarily use fewer columns to keep covers readable. Row always shows one book per line.

Wood Shelf keeps the original cover proportions within the same limits as Android. Settings → Artwork sets how covers look in every layout, folder previews, Book Details, Now Playing and the mini player. Choose Book spine, Disc or Vinyl, or turn off Styled covers for plain images. The Android app has the same section.

Use Make audiobook to select a voice and chapters. The voice list shows your saved voices, or all ten when you saved none. Raven writes one local AAC file per chapter and timing data to Application Support. Select Without audio to continue a partial conversion. Double-click a sentence with available audio to listen from there. The reader reflows the text. It keeps italic, bold and headings from the book, and leaves out the other styling of the document.

## Offline voices on Apple silicon

Settings → Voices offers the same ten voices as Android: five female and five male, American and British. One download of 68 MB holds all of them. You can play the samples before the download, because they are part of the app. Raven makes sure that each file matches the shared catalog, and then installs the files under Application Support in `Raven/Models`. After that, narration works without a connection. Raven deletes the downloads of the voices that earlier versions offered.

Install Xcode, a JDK suitable for Gradle, and the stable Rust toolchain with Cargo. The first Apple silicon build fetches [the voice engine](https://github.com/gradium-ai/xn-ptts) at the commit in `scripts/build-voices.sh`, the same one as Android. It applies `scripts/phonon-shared-model.patch`, which lets up to four readers share one loaded model. The helper uses the CPU code of the engine, because that code reads the same model files as Android. Builds without Cargo or with `RAVEN_SKIP_VOICES=1` play the samples but cannot make audiobooks. Plain SwiftPM builds omit the helper and the samples. Use the packaged app for the voices.

## Book details and Now Playing

On Mac, select a book to open its details. Choose Play, Read, or a chapter. The details view lists both individual tracks and embedded chapters that AVFoundation can read. The book title in Now Playing leads back to details. Click the mini player outside its controls to expand it. The sidebar button in the title bar and Control-Command-S hide or show the sidebar.

Now Playing includes playback speed, bookmarks, history, sleep, silence skipping, and volume boost. Command-D saves a listening position with an optional note. Command-0 opens Now Playing. Command-[ goes back. Closing the mini player stops playback. Otherwise the last audiobook reappears paused on relaunch. Edits, playback settings, bookmarks and the latest 250 history events per book are stored locally.

The sleep timer counts only while playback is active. Pick a preset, type a whole number of minutes from 1 to 240, or stop at the end of the chapter.

On macOS, Raven shares the current chapter or track title, book title, author, cover, chapter number, timing and playback speed through Now Playing. The time and duration refer to the current chapter. System media controls support play, pause, chapter changes, skipping and seeking. Closing the mini player clears Now Playing.

Use the context menu to mark a book as completed or reset its position. In Edit book, choose an image to replace a cover, restore the original or edit the description. Raven stores these changes locally and leaves the book files alone. Find online lets you review the title and author before Search sends them to Google Books and Open Library. Choose a result to preview it and Save to keep your changes.

## Reader profile

Select any badge to see how to earn it. Use the arrow keys to browse other badges. You can choose an earned badge for your profile, share it or save it as a PNG. Share on the Profile page previews a listening summary with your badge, level, listening time and completed book count. Book titles and your display name are excluded.

## Apple tests

After building the shared framework, run `swift test` here to check library grouping, saved status, chapter assembly, text styles, panels, and sorting. After you download the voices, run `RAVEN_VOICE_TEST_APP="$PWD/build/Raven.app" swift test` to test every voice through the packaged helper.

## Shared Kotlin code

The Gradle module `:shared` builds the static framework `RavenShared`. Swift uses one object from it, `RavenCore`. Kotlin types do not reach the SwiftUI views.

All shared Kotlin modules compile for `macosArm64`, `iosArm64`, and `iosSimulatorArm64`. The targets come from the `voice.kmp.library` convention plugin.

## Build with Xcode

Kotlin/Native needs Xcode to link the framework. The Command Line Tools are not enough.

1. Install Xcode.
2. Run `sudo xcode-select -s /Applications/Xcode.app`.
3. Install XcodeGen with `brew install xcodegen`.
4. In this folder, run `xcodegen generate`.
5. Open `Raven.xcodeproj` and pick the My Mac, iPad, or iPhone destination.

Before each build, Xcode runs `./gradlew :shared:embedAndSignAppleFrameworkForXcode`. That task builds `RavenShared` for the selected platform.

## Build from Terminal

Run `scripts/run-mac.sh` here to build and open the Mac app. On Apple Silicon with Xcode installed, the script builds the shared Kotlin framework first. Set `RAVEN_BUILD_ONLY=1` to package without opening a window.

Run `RAVEN_DMG=1 scripts/run-mac.sh release` to create and verify `build/Raven.dmg` for Apple silicon. The disk image includes the app and a shortcut to Applications. This local build uses ad hoc signing and the same preferences as the preview. Public distribution requires Developer ID signing and notarization.

With only Command Line Tools and no framework, SwiftPM builds a limited preview. EPUB chapter assembly requires the shared framework. The standalone Swift package resolves ZIPFoundation for local archive reading.

## App icon

The icon comes from `app/src/main/res/drawable-nodpi/raven_logo.png`. `Resources/Raven.icns` is the macOS icon for the preview build. `Resources/Assets.xcassets` holds the same icon for Xcode, plus a full-square version for iPhone and iPad. The source logo is 646 pixels wide, so the 1024-pixel icons are scaled up. If you have a larger logo file, regenerate the icons from it.

## Not done yet

- The iOS reader, audiobook creation screens and expanded player.
- A shared library database on Apple platforms. Room setup is still in `core:data:impl`, which is Android only.
- A choice of SKIE or KMP-NativeCoroutines for Kotlin `Flow` in Swift. After the first `Flow` crosses into Swift, add one.
- Intel Macs. If they need support, add the `macosX64` target.
