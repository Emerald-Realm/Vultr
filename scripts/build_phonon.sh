#!/bin/bash
# Builds Phonon's CPU library (libptts_ffi.so) from gradium-ai/xn-ptts at a pinned commit and
# copies it into features/ebook/src/main/jniLibs. Needs Rust, cargo-ndk and the Android NDK.
# Without the library, Raven still builds and runs; Phonon voices then say they are missing.
set -euo pipefail
cd "$(dirname "$0")/.."
# v0.10.2
COMMIT=17250de1522f56e047f6ea9517011ab74c2481f8
export PATH="$HOME/.cargo/bin:$PATH"
: "${ANDROID_NDK_HOME:=${ANDROID_HOME:-$HOME/Library/Android/sdk}/ndk/27.1.12297006}"
export ANDROID_NDK_HOME
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
git clone -q https://github.com/gradium-ai/xn-ptts.git "$work/xn-ptts"
git -C "$work/xn-ptts" checkout -q "$COMMIT"
# Lets several readers share one loaded model.
git -C "$work/xn-ptts" apply "$PWD/scripts/phonon-shared-model.patch"
command -v cargo-ndk >/dev/null || cargo install cargo-ndk --locked
"$work/xn-ptts/android/build.sh"
mkdir -p features/ebook/src/main/jniLibs
cp -R "$work/xn-ptts/android/jniLibs/." features/ebook/src/main/jniLibs/
ls -l features/ebook/src/main/jniLibs/*/libptts_ffi.so
