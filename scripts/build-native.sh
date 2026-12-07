#!/usr/bin/env bash
# Reproducibly cross-compiles native arm64-v8a shared libraries from official open-source upstreams:
#   1. libghostty.so     (MIT Ghostty libghostty-vt + app/src/main/cpp/ghostty_jni.c)
#   2. libhc_whisper.so  (MIT whisper.cpp v1.7.6 + app/src/main/cpp/whisper_jni.cpp)
#   3. libhc_mosh.so     (GPLv3+OpenSSL-exception mobile-shell/mosh + official OpenSSL EVP_aes_128_ocb + Protobuf v21.12 + app/src/main/cpp/mosh_jni.cpp)
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
export ANDROID_HOME="${ANDROID_HOME:-/data00/tc/sdk}"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/29.0.14206865}"
export ANDROID_NDK_ROOT="$ANDROID_NDK_HOME"
ZIG="${ZIG:-zig}"
WORK="${WORK:-/tmp/hc-native-build}"
OUT_DIR="$ROOT/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$WORK" "$OUT_DIR"

NDK_BIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
export PATH="$NDK_BIN:$PATH"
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

# 3. Build libhc_mosh.so from official mobile-shell/mosh + OpenSSL (ocb_openssl.cc) + Protobuf v21.12
OPENSSL_SRC="${OPENSSL_SRC:-/data00/codes/openssl}"
if [ ! -f "$WORK/openssl-install/lib/libcrypto.a" ]; then
  mkdir -p "$WORK/openssl-build" "$WORK/openssl-install"
  (cd "$WORK/openssl-build" && \
    "$OPENSSL_SRC/Configure" android-arm64 -D__ANDROID_API__=30 \
      no-shared no-tests no-apps no-docs no-ssl3 no-tls1 no-tls1_1 no-comp no-engine no-quic \
      "-I$OPENSSL_SRC/crypto" --prefix="$WORK/openssl-install" && \
    make -j"$(nproc)" build_libs && make install_dev)
fi

PROTOBUF_SRC="${PROTOBUF_SRC:-$WORK/protobuf}"
if [ ! -d "$PROTOBUF_SRC" ]; then
  git clone --depth 1 --branch v21.12 --filter=blob:none --sparse \
    https://github.com/protocolbuffers/protobuf.git "$PROTOBUF_SRC"
  (cd "$PROTOBUF_SRC" && git sparse-checkout set src cmake third_party)
fi
if [ ! -f "$WORK/protobuf-android-arm64/libprotobuf-lite.a" ]; then
  cmake -S "$PROTOBUF_SRC" -B "$WORK/protobuf-android-arm64" \
    -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-30 -DCMAKE_BUILD_TYPE=Release \
    -Dprotobuf_BUILD_TESTS=OFF -Dprotobuf_BUILD_PROTOC_BINARIES=OFF -Dprotobuf_BUILD_LIBPROTOC=OFF \
    -Dprotobuf_WITH_ZLIB=OFF -DBUILD_SHARED_LIBS=OFF
  cmake --build "$WORK/protobuf-android-arm64" --target libprotobuf-lite -j"$(nproc)"
fi

MOSH_SRC="${MOSH_SRC:-$WORK/mosh}"
if [ ! -d "$MOSH_SRC" ]; then
  git clone --depth 1 https://github.com/mobile-shell/mosh.git "$MOSH_SRC"
fi
GEN_DIR="$WORK/mosh-android-gen"
OBJ_DIR="$WORK/mosh-android-obj"
rm -rf "$GEN_DIR" "$OBJ_DIR"
mkdir -p "$GEN_DIR/src/include" "$GEN_DIR/src/protobufs" "$OBJ_DIR"

protoc --cpp_out="$GEN_DIR/src/protobufs" -I"$MOSH_SRC/src/protobufs" \
  "$MOSH_SRC/src/protobufs/userinput.proto" \
  "$MOSH_SRC/src/protobufs/hostinput.proto" \
  "$MOSH_SRC/src/protobufs/transportinstruction.proto"

cat > "$GEN_DIR/src/include/config.h" <<'EOF'
#pragma once
#define PACKAGE_NAME "mosh"
#define PACKAGE_VERSION "1.4.0"
#define USE_AES_OCB_FROM_OPENSSL 1
#define USE_OPENSSL_AES 1
#define HAVE_CLOCK_GETTIME 1
#define HAVE_GETTIMEOFDAY 1
#define HAVE_ENDIAN_H 1
#define HAVE_HTOBE64 1
#define HAVE_BE64TOH 1
#define HAVE_PPOLL 1
#define HAVE_PSELECT 1
#define HAVE_SYS_UIO_H 1
#define HAVE_LANGINFO_H 1
#define HAVE_POSIX_MEMALIGN 1
#define HAVE_MEMORY 1
#define HAVE_TR1_MEMORY 0
#define HAVE_DECL_MEMRCHR 1
#define HAVE_IP_MTU_DISCOVER 1
#define HAVE_IP_RECVTOS 1
#define HAVE_DECL_BE64TOH 1
#define HAVE_DECL_HTOBE64 1
#define HAVE_PLEDGE 0
#define HAVE_FORKPTY 1
#define HAVE_PTY_H 1
#define STDC_HEADERS 1
EOF
printf '#pragma once\n#define BUILD_VERSION "1.4.0-android"\n' > "$GEN_DIR/src/include/version.h"

MOSH_INCLUDES=(
  "-I$GEN_DIR" "-I$GEN_DIR/src/include" "-I$GEN_DIR/src/protobufs"
  "-I$MOSH_SRC" "-I$MOSH_SRC/src/include" "-I$MOSH_SRC/src/crypto"
  "-I$MOSH_SRC/src/network" "-I$MOSH_SRC/src/statesync" "-I$MOSH_SRC/src/terminal"
  "-I$MOSH_SRC/src/util" "-I$MOSH_SRC/src/frontend"
  "-I$WORK/openssl-install/include" "-I$PROTOBUF_SRC/src"
)
MOSH_SRCS=(
  "$GEN_DIR/src/protobufs/userinput.pb.cc" "$GEN_DIR/src/protobufs/hostinput.pb.cc"
  "$GEN_DIR/src/protobufs/transportinstruction.pb.cc"
  "$MOSH_SRC/src/crypto/ocb_openssl.cc" "$MOSH_SRC/src/crypto/base64.cc" "$MOSH_SRC/src/crypto/crypto.cc"
  "$MOSH_SRC/src/network/network.cc" "$MOSH_SRC/src/network/transportfragment.cc" "$MOSH_SRC/src/network/compressor.cc"
  "$MOSH_SRC/src/statesync/completeterminal.cc" "$MOSH_SRC/src/statesync/user.cc"
  "$MOSH_SRC/src/terminal/parseraction.cc" "$MOSH_SRC/src/terminal/parser.cc" "$MOSH_SRC/src/terminal/parserstate.cc"
  "$MOSH_SRC/src/terminal/terminal.cc" "$MOSH_SRC/src/terminal/terminaldispatcher.cc"
  "$MOSH_SRC/src/terminal/terminaldisplay.cc" "$MOSH_SRC/src/terminal/terminalframebuffer.cc"
  "$MOSH_SRC/src/terminal/terminalfunctions.cc" "$MOSH_SRC/src/terminal/terminaluserinput.cc"
  "$MOSH_SRC/src/util/locale_utils.cc" "$MOSH_SRC/src/util/swrite.cc"
  "$MOSH_SRC/src/util/select.cc" "$MOSH_SRC/src/util/timestamp.cc"
  "$MOSH_SRC/src/frontend/terminaloverlay.cc"
  "$ROOT/app/src/main/cpp/mosh_jni.cpp"
)
MOSH_OBJS=()
for src in "${MOSH_SRCS[@]}"; do
  obj="$OBJ_DIR/$(basename "$src").o"
  "$CXX" -std=c++17 -fPIC -O2 -DNDEBUG -Wno-deprecated-declarations "${MOSH_INCLUDES[@]}" -c "$src" -o "$obj"
  MOSH_OBJS+=("$obj")
done

"$CXX" -shared -fPIC -O2 -std=c++17 -static-libstdc++ \
  "${MOSH_OBJS[@]}" \
  "$WORK/protobuf-android-arm64/libprotobuf-lite.a" \
  "$WORK/openssl-install/lib/libcrypto.a" \
  -Wl,-soname,libhc_mosh.so -lz -llog -lm -ldl \
  -o "$OUT_DIR/libhc_mosh.so"
"$STRIP" --strip-unneeded "$OUT_DIR/libhc_mosh.so"

ls -lh "$OUT_DIR"
