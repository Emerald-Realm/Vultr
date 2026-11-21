#!/bin/bash
# Downloads the sherpa-onnx Android library (Piper voices), which is not on Maven Central,
# and checks it against the SHA-256 published with the v2.0.2 release.
set -euo pipefail
cd "$(dirname "$0")/.."
target=features/ebook/libs/sherpa-onnx-2.0.2.aar
expected=6420cfb86c2ef8462dadd77b2202b7430487bdfb2bc715e9ce2864871209a80e
if [ ! -f "$target" ] || [ "$(shasum -a 256 "$target" | cut -d' ' -f1)" != "$expected" ]; then
  curl -fL -o "$target" https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.2/sherpa-onnx-2.0.2.aar
fi
actual=$(shasum -a 256 "$target" | cut -d' ' -f1)
if [ "$actual" != "$expected" ]; then
  echo "Checksum mismatch for $target" >&2
  rm -f "$target"
  exit 1
fi
echo "sherpa-onnx library ready"
