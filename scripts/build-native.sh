#!/usr/bin/env bash
# Reproducibly cross-compiles native arm64-v8a shared libraries from open-source upstreams:
#   - libghostty.so     (MIT Ghostty libghostty-vt + app/src/main/cpp/ghostty_jni.c)
#   - libhc_whisper.so  (MIT whisper.cpp v1.7.6 + app/src/main/cpp/whisper_jni.cpp)
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
export ANDROID_HOME="${ANDROID_HOME:-/data00/tc/sdk}"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/29.0.14206865}"
ZIG="${ZIG:-zig}"
WORK="${WORK:-/tmp/hc-native-build}"
OUT_DIR="$ROOT/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$WORK" "$OUT_DIR"

NDK_BIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
CC="$NDK_BIN/aarch64-linux-android30-clang"
CXX="$NDK_BIN/aarch64-linux-android30-clang++"
STRIP="$NDK_BIN/llvm-strip"

# 1. Build libghostty.so from open-source Ghostty
GHOSTTY_SRC="${GHOSTTY_SRC:-/data00/codes/herdr-app/vendor/ghostty}"
if [ ! -d "$GHOSTTY_SRC" ]; then
  git clone --depth 1 https://github.com/ghostty-org/ghostty.git "$WORK/ghostty"
  GHOSTTY_SRC="$WORK/ghostty"
fi
(cd "$GHOSTTY_SRC" && "$ZIG" build -Demit-lib-vt -Demit-xcframework=false -Doptimize=ReleaseFast \
  -Dtarget=aarch64-linux-android -Dsimd=false \
  --prefix "$WORK/ghostty-out" --cache-dir "$WORK/zig-cache")

"$CC" -shared -fPIC -O2 \
  -I"$WORK/ghostty-out/include" \
  "$ROOT/app/src/main/cpp/ghostty_jni.c" \
  "$WORK/ghostty-out/lib/libghostty-vt.a" \
  -Wl,-soname,libghostty.so -llog -lm -ldl \
  -o "$OUT_DIR/libghostty.so"
"$STRIP" --strip-unneeded "$OUT_DIR/libghostty.so"

# 2. Build libhc_whisper.so from open-source whisper.cpp
WHISPER_SRC="${WHISPER_SRC:-$WORK/whisper.cpp}"
if [ ! -d "$WHISPER_SRC" ]; then
  git clone --depth 1 --branch v1.7.6 https://github.com/ggml-org/whisper.cpp.git "$WHISPER_SRC"
fi
cmake -S "$WHISPER_SRC" -B "$WORK/whisper-android-arm64" \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-30 -DCMAKE_BUILD_TYPE=Release \
  -DBUILD_SHARED_LIBS=OFF -DWHISPER_BUILD_EXAMPLES=OFF -DWHISPER_BUILD_TESTS=OFF \
  -DWHISPER_BUILD_SERVER=OFF -DGGML_OPENMP=OFF
cmake --build "$WORK/whisper-android-arm64" -j"$(nproc)"

"$CXX" -shared -fPIC -O2 -std=c++17 -static-libstdc++ \
  -I"$WHISPER_SRC/include" -I"$WHISPER_SRC/ggml/include" \
  "$ROOT/app/src/main/cpp/whisper_jni.cpp" \
  "$WORK/whisper-android-arm64/src/libwhisper.a" \
  "$WORK/whisper-android-arm64/ggml/src/libggml.a" \
  "$WORK/whisper-android-arm64/ggml/src/libggml-cpu.a" \
  "$WORK/whisper-android-arm64/ggml/src/libggml-base.a" \
  -Wl,-soname,libhc_whisper.so -llog -lm -ldl \
  -o "$OUT_DIR/libhc_whisper.so"
"$STRIP" --strip-unneeded "$OUT_DIR/libhc_whisper.so"

ls -lh "$OUT_DIR"
