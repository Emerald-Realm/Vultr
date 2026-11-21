#!/bin/bash
# Downloads the sherpa-onnx Android library (Piper voices), which is not on Maven Central,
# and checks it against the SHA-256 published with the v1.13.8 release.
# 1.13.8 is the last version with the espeak-ng front end built in; 2.x needs an external
# phonemizer, so Piper voices produce no audio with it.
set -euo pipefail
cd "$(dirname "$0")/.."
target=features/ebook/libs/sherpa-onnx-1.13.8.aar
expected=633c24321e06b1fe79feafa03ea16cbc0f8a286641e2da3559bac91bdb13bd96
if [ ! -f "$target" ] || [ "$(shasum -a 256 "$target" | cut -d' ' -f1)" != "$expected" ]; then
  curl -fL -o "$target" https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.13.8/sherpa-onnx-1.13.8.aar
fi
actual=$(shasum -a 256 "$target" | cut -d' ' -f1)
if [ "$actual" != "$expected" ]; then
  echo "Checksum mismatch for $target" >&2
  rm -f "$target"
  exit 1
fi
echo "sherpa-onnx library ready"
