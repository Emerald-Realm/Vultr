#!/bin/bash
# Builds Phonon's CPU library (libptts_ffi.so) from gradium-ai/xn-ptts at a pinned commit and
# copies it into features/ebook/src/main/jniLibs. Needs Rust, cargo-ndk and the Android NDK.
# Without the library, Raven still builds and runs; Phonon voices then say they are missing.
set -euo pipefail
cd "$(dirname "$0")/.."
COMMIT=c81eca41564989995c2a931c9a778e6dd6b1e66c
: "${ANDROID_NDK_HOME:=$HOME/Library/Android/sdk/ndk/27.1.12297006}"
export ANDROID_NDK_HOME
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
git clone -q https://github.com/gradium-ai/xn-ptts.git "$work/xn-ptts"
git -C "$work/xn-ptts" checkout -q "$COMMIT"
command -v cargo-ndk >/dev/null || cargo install cargo-ndk --locked
"$work/xn-ptts/android/build.sh"
mkdir -p features/ebook/src/main/jniLibs
cp -R "$work/xn-ptts/android/jniLibs/." features/ebook/src/main/jniLibs/
ls -l features/ebook/src/main/jniLibs/*/libptts_ffi.so
