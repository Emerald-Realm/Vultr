#!/bin/zsh
# Builds Raven for macOS with the Command Line Tools (no Xcode) and opens it.
# This build uses the preview stand-in for shared Kotlin logic; Xcode builds link RavenShared.
set -euo pipefail
cd "${0:A:h}/.."
# Without Xcode, the newest SDK needs a SwiftUI macro plugin that only Xcode ships. Use the macOS 26 SDK.
if ! xcodebuild -version >/dev/null 2>&1 && [[ -d /Library/Developer/CommandLineTools/SDKs/MacOSX26.sdk ]]; then
  export SDKROOT=/Library/Developer/CommandLineTools/SDKs/MacOSX26.sdk
fi
swift build -c "${1:-debug}"
BIN="$(swift build -c "${1:-debug}" --show-bin-path)"
APP=build/Raven.app
rm -rf "$APP"
mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources"
cp "$BIN/Raven" "$APP/Contents/MacOS/Raven"
cp -R "$BIN/Raven_Raven.bundle" "$APP/Contents/Resources/" 2>/dev/null || true
sed -e 's/$(EXECUTABLE_NAME)/Raven/' \
    -e 's/$(PRODUCT_BUNDLE_IDENTIFIER)/io.github.emeraldrealm.raven.preview/' \
    -e 's/$(MARKETING_VERSION)/1.9/' \
    -e 's/$(CURRENT_PROJECT_VERSION)/8/' Info.plist > "$APP/Contents/Info.plist"
cp Resources/Raven.icns "$APP/Contents/Resources/Raven.icns"
plutil -replace CFBundleIconFile -string Raven "$APP/Contents/Info.plist"
codesign --force --sign - "$APP" >/dev/null
open "$APP"
