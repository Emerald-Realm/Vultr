#!/bin/zsh
# Build the shared reader first on Apple Silicon with Xcode installed.
set -euo pipefail
cd "${0:A:h}/.."
if [[ "$(uname -m)" == arm64 ]] && xcodebuild -version >/dev/null 2>&1; then
  if [[ -z "${JAVA_HOME:-}" ]] && ! java -version >/dev/null 2>&1; then
    jdks=("$HOME"/.gradle/jdks/*/*.jdk/Contents/Home(N))
    if (( ${#jdks} )); then export JAVA_HOME="$jdks[1]"; fi
  fi
  (cd .. && ./gradlew --no-scan :shared:linkDebugFrameworkMacosArm64)
fi
# Without Xcode, the newest SDK needs a SwiftUI macro plugin that only Xcode ships. Use the macOS 26 SDK.
if ! xcodebuild -version >/dev/null 2>&1 && [[ -d /Library/Developer/CommandLineTools/SDKs/MacOSX26.sdk ]]; then
  export SDKROOT=/Library/Developer/CommandLineTools/SDKs/MacOSX26.sdk
fi
swift build -c "${1:-debug}"
BIN="$(swift build -c "${1:-debug}" --show-bin-path)"
APP=build/Raven.app
if [[ "${RAVEN_DMG:-0}" == 1 ]]; then
  if [[ ! -f ../shared/build/bin/macosArm64/debugFramework/RavenShared.framework/RavenShared ]]; then
    echo "Build RavenShared for Apple silicon before packaging the EPUB reader." >&2
    exit 1
  fi
  mkdir -p build
  STAGE="$(mktemp -d build/Raven-dmg.XXXXXX)"
  trap 'rm -rf "$STAGE"' EXIT
  APP="$STAGE/Raven.app"
else
  rm -rf "$APP"
fi
mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources"
cp "$BIN/Raven" "$APP/Contents/MacOS/Raven"
cp -R "$BIN/Raven_Raven.bundle" "$APP/Contents/Resources/"
if [[ -d "$BIN/ZIPFoundation_ZIPFoundation.bundle" ]]; then
  cp -R "$BIN/ZIPFoundation_ZIPFoundation.bundle" "$APP/Contents/Resources/"
fi
sed -e 's/$(EXECUTABLE_NAME)/Raven/' \
    -e 's/$(PRODUCT_BUNDLE_IDENTIFIER)/io.github.emeraldrealm.raven.preview/' \
    -e 's/$(MARKETING_VERSION)/1.10/' \
    -e 's/$(CURRENT_PROJECT_VERSION)/9/' Info.plist > "$APP/Contents/Info.plist"
cp Resources/Raven.icns "$APP/Contents/Resources/Raven.icns"
plutil -replace CFBundleIconFile -string Raven "$APP/Contents/Info.plist"
scripts/embed-voices.sh "$PWD/$APP/Contents"
codesign --force --sign - "$APP" >/dev/null
if [[ "${RAVEN_DMG:-0}" == 1 ]]; then
  codesign --verify --deep --strict "$APP"
  ln -s /Applications "$STAGE/Applications"
  hdiutil create -volname Raven -srcfolder "$STAGE" -format UDZO -ov build/Raven.dmg
  hdiutil verify build/Raven.dmg
elif [[ "${RAVEN_BUILD_ONLY:-0}" != 1 ]]; then
  open "$APP"
fi
