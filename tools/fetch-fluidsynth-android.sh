#!/bin/sh
# Puts FluidSynth's official Android libraries (LGPL-2.1), at a pinned version and checked, into
# app/native/, with the C++ runtime they need from the Android NDK. Not kept in git.
# The NDK: sdkmanager "ndk/28.2.13676358" (or set ANDROID_NDK_HOME).
set -eu
VERSION=2.6.4
SHA256=cad75bcb19fc0d4f8cf3cf64401496e4486ae78730ae2bc48ce6e1115f1ed127
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/app/native"
SDK="${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' "$ROOT/local.properties" 2>/dev/null || true)}"
NDK="${ANDROID_NDK_HOME:-$(ls -d "$SDK"/ndk/* 2>/dev/null | sort -V | tail -1)}"
CXX="$(ls -d "$NDK"/toolchains/llvm/prebuilt/*/sysroot/usr/lib 2>/dev/null | head -1)"
[ -n "$CXX" ] || { echo "No Android NDK found." >&2; exit 1; }

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
curl -fL --max-time 600 -o "$TMP/fs.zip" \
    "https://github.com/FluidSynth/fluidsynth/releases/download/v$VERSION/fluidsynth-v$VERSION-android24.zip"
echo "$SHA256  $TMP/fs.zip" | sha256sum -c --status || { echo "Checksum mismatch: not installed." >&2; exit 1; }
unzip -q "$TMP/fs.zip" 'lib/*/*.so' -d "$TMP"
for pair in arm64-v8a:aarch64-linux-android armeabi-v7a:arm-linux-androideabi x86_64:x86_64-linux-android; do
    abi="${pair%%:*}"
    mkdir -p "$OUT/$abi"
    for lib in fluidsynth oboe sndfile vorbisenc vorbis ogg FLAC opus; do
        cp "$TMP/lib/$abi/lib$lib.so" "$OUT/$abi/"
    done
    cp "$CXX/${pair#*:}/libc++_shared.so" "$OUT/$abi/"
done
echo "Installed: $OUT"
