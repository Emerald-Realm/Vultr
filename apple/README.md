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

Wide windows show a sidebar that stays open. Wide windows are the Mac, the iPad, and other large screens. The sidebar has the same places, labels, and Mage icons as the Android dock:

- Audio, E-books, and Book folders are at the top.
- Profile and Settings are pinned to the bottom.

The search field sits at the top of the sidebar. Each page shows its title in large type at the top of the content. The title bar has no separate background, so it matches the page. Page actions, such as the add-folder button, sit on the right of the title row.

Compact iPhone windows use a bottom tab bar instead.

On the Mac, Command-1 to Command-4 open the sidebar places, and Command-comma opens Settings. Command-O adds a book folder. You can also drop a folder on the window.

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

## Build without Xcode

If Xcode is not installed, run `scripts/run-mac.sh`. The script builds `build/Raven.app` and opens it.

This preview build does not link the Kotlin framework. `SharedCore` uses a small stand-in that is built from Apple system APIs. If this stand-in is active, Settings shows "Preview build without Kotlin". The script also uses the macOS 26 SDK, because the macOS 27 SDK needs a SwiftUI macro plugin that only Xcode ships.

## App icon

The icon comes from `app/src/main/res/drawable-nodpi/raven_logo.png`. `Resources/Raven.icns` is the macOS icon for the preview build. `Resources/Assets.xcassets` holds the same icon for Xcode, plus a full-square version for iPhone and iPad. The source logo is 646 pixels wide, so the 1024-pixel icons are scaled up. If you have a larger logo file, regenerate the icons from it.

## Not done yet

- Playback with AVFoundation. The bar at the bottom of the window shows the idle state only.
- A shared library database on Apple platforms. Room setup is still in `core:data:impl`, which is Android only.
- A choice of SKIE or KMP-NativeCoroutines for Kotlin `Flow` in Swift. After the first `Flow` crosses into Swift, add one.
- Intel Macs. If they need support, add the `macosX64` target.
