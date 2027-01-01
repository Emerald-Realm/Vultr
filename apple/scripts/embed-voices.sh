#!/bin/bash
set -euo pipefail
contents="$1"
cd "$(dirname "$0")/.."
mkdir -p "$contents/Resources"
ditto ../features/ebook/src/main/assets/voice-samples/phonon-31m-en "$contents/Resources/VoiceSamples"
if [[ "$(uname -m)" != arm64 || "${RAVEN_SKIP_VOICES:-0}" == 1 ]]; then exit 0; fi
export PATH="$HOME/.cargo/bin:/opt/homebrew/bin:$PATH"
if ! command -v cargo >/dev/null; then
  echo "warning: Install Rust and Cargo to build the voices. This build cannot make audiobooks."
  exit 0
fi
scripts/build-voices.sh
mkdir -p "$contents/Helpers" "$contents/Resources/VoiceLicenses"
cp build/voices/RavenVoice "$contents/Helpers/"
cp build/voices/phonon/LICENSE-{MIT,APACHE} Native/VoiceCredits.md ../LICENSE.md ../docs/licenses.md "$contents/Resources/VoiceLicenses/"
args=(--force)
if [[ "${PLATFORM_NAME:-}" == macosx ]]; then
  args+=(--entitlements Native/VoiceWorker.entitlements)
fi
codesign --sign "${EXPANDED_CODE_SIGN_IDENTITY:--}" "${args[@]}" "$contents/Helpers/RavenVoice"
