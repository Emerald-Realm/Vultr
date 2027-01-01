#!/bin/bash
# Builds the helper that reads aloud, from the same voice engine and model files as Android.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build/voices
cd build/voices
export PATH="$HOME/.cargo/bin:$PATH"
export MACOSX_DEPLOYMENT_TARGET=14.0
# v0.10.2, the same as scripts/build_phonon.sh
commit=17250de1522f56e047f6ea9517011ab74c2481f8
patch=../../../scripts/phonon-shared-model.patch
ready="phonon/.raven-$commit-$(shasum -a 256 "$patch" | cut -c1-12)"
if [[ ! -d phonon/.git ]]; then
  git clone -q https://github.com/gradium-ai/xn-ptts.git phonon
fi
if [[ ! -f "$ready" ]]; then
  git -C phonon cat-file -e "$commit^{commit}" 2>/dev/null || git -C phonon fetch -q origin "$commit"
  git -C phonon checkout -q -f "$commit"
  git -C phonon apply "$(cd "$(dirname "$patch")" && pwd)/$(basename "$patch")"
  # On a Mac the engine expects exported Core ML files. Select its CPU code, which reads the
  # same model files as Android.
  sed -i '' '/^#\[cfg(target_vendor = "apple")\]/d; /^mod coreml;/d; /^use coreml::Engine;/d; /^#\[cfg(not(target_vendor = "apple"))\]/d' phonon/ptts-ffi/src/lib.rs
  touch "$ready"
fi
(cd phonon && cargo build --locked --release -p ptts-ffi)
if [[ ! -x RavenVoice || ../../Native/VoiceWorker.cpp -nt RavenVoice || ../../scripts/build-voices.sh -nt RavenVoice || phonon/target/release/libptts_ffi.a -nt RavenVoice ]]; then
  xcrun clang++ -std=c++17 -O2 -arch arm64 -Iphonon/ptts-ffi/include ../../Native/VoiceWorker.cpp \
    phonon/target/release/libptts_ffi.a -Wl,-dead_strip -framework Accelerate -framework Foundation \
    -framework CoreML -framework SystemConfiguration -framework Security -framework CoreFoundation \
    -lz -liconv -o RavenVoice
fi
