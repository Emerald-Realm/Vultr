#!/bin/bash
# Build the native worker for the same checkpoints and speaker IDs as Android.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build/voices
cd build/voices
export PATH="$HOME/.cargo/bin:$PATH"
export MACOSX_DEPLOYMENT_TARGET=14.0
commit=c81eca41564989995c2a931c9a778e6dd6b1e66c
sherpa=sherpa-onnx-v1.13.8-osx-arm64-static-lib
fetch() {
  if ! echo "$2  $1" | shasum -a 256 -c --status 2>/dev/null; then
    curl -fLsS --retry 3 --proto '=https' "$3" -o "$1.part"
    echo "$2  $1.part" | shasum -a 256 -c -
    mv "$1.part" "$1"
  fi
}
fetch sherpa.tar.bz2 9091bf160dc7fdacedbc906b212badf53c2993f4e5277a0e03998e96c31d60da \
  "https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.13.8/$sherpa.tar.bz2"
fetch c-api.h 2a1b95084be8fd1deb3228fcad2fd3f7f0258b64582f7402281ec174c7b7f4ce \
  https://raw.githubusercontent.com/k2-fsa/sherpa-onnx/v1.13.8/sherpa-onnx/c-api/c-api.h
[[ -d "$sherpa/lib" ]] || tar xjf sherpa.tar.bz2
if [[ ! -d phonon/.git ]]; then
  git clone -q https://github.com/gradium-ai/xn-ptts.git phonon
fi
if [[ ! -f phonon/.raven-cpu-v2-$commit ]]; then
  git -C phonon checkout -q "$commit"
  # The Apple FFI defaults to exported Core ML bundles. Select the upstream
  # CPU engine so the mobile GGUF and safetensors files work unchanged.
  git -C phonon show "$commit:ptts-ffi/src/lib.rs" | sed '/^#\[cfg(target_vendor = "apple")\]/d; /^mod coreml;/d; /^use coreml::Engine;/d; /^#\[cfg(not(target_vendor = "apple"))\]/d' > phonon/ptts-ffi/src/lib.rs
  touch phonon/.raven-cpu-v2-$commit
fi
(cd phonon && cargo build --locked --release -p ptts-ffi)
if [[ ! -x RavenVoice || ../../Native/VoiceWorker.cpp -nt RavenVoice || ../../scripts/build-voices.sh -nt RavenVoice || phonon/target/release/libptts_ffi.a -nt RavenVoice ]]; then
  xcrun clang++ -std=c++17 -O2 -arch arm64 -I. -Iphonon/ptts-ffi/include ../../Native/VoiceWorker.cpp \
    phonon/target/release/libptts_ffi.a "$sherpa"/lib/*.a -framework Accelerate -framework Foundation \
    -framework CoreML -framework SystemConfiguration -framework Security -framework CoreAudio \
    -framework AudioToolbox -framework CoreFoundation -lz -liconv -o RavenVoice
fi
