#!/usr/bin/env bash
# Build the Android caption engine. The app downloads the models separately.
set -euo pipefail
cd "$(dirname "$0")/.."
export PATH="$HOME/.cargo/bin:$PATH"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-${ANDROID_HOME:-$HOME/Library/Android/sdk}/ndk/27.1.12297006}"
commit=c2e03f26442ab2e4b9e14c3919a85eede2f86d84
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
git -C "$work" init -q
git -C "$work" remote add origin https://github.com/dkaraush/tinyasr.git
git -C "$work" sparse-checkout init --cone
git -C "$work" sparse-checkout set src include
git -C "$work" fetch -q --depth=1 --filter=blob:none origin "$commit"
git -C "$work" checkout -q --detach "$commit"
# Upstream ships a static library. JNA loads a shared library.
sed 's/^crate-type = .*/crate-type = ["cdylib"]/' "$work/Cargo.toml" > "$work/Android.toml"
mv "$work/Android.toml" "$work/Cargo.toml"
command -v cargo-ndk >/dev/null || cargo install cargo-ndk --locked
rustup target add aarch64-linux-android
out="$PWD/features/ebook/src/main/jniLibs"
(
  cd "$work"
  export RUSTFLAGS="-C strip=symbols -C link-arg=-Wl,-z,max-page-size=16384"
  cargo ndk -t arm64-v8a -o "$out" build --release --features c-api
)
test -s "$out/arm64-v8a/libtinyasr.so"
