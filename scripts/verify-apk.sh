#!/usr/bin/env bash
set -euo pipefail

# Headless APK packaging, alignment, signature, ELF 16KB, and Android 15 PackageParser verifier.
# Usage: ./scripts/verify-apk.sh <path-to-apk>

APK="${1:?Usage: $0 <path-to-apk>}"
test -f "$APK"

ANDROID_HOME="${ANDROID_HOME:-/data00/tc/sdk}"
BUILD_TOOLS="${ANDROID_HOME}/build-tools/37.0.0"

echo "==> [1/6] ZIP integrity check"
unzip -tq "$APK"

echo "==> [2/6] 4KB & 16KB zipalign verification"
"$BUILD_TOOLS/zipalign" -c -p 4 "$APK"
"$BUILD_TOOLS/zipalign" -c -P 16 4 "$APK"

echo "==> [3/6] apksigner v1+v2+v3 verification (minSdk=21)"
SIG_OUT="$("$BUILD_TOOLS/apksigner" verify --min-sdk-version 21 --verbose --print-certs "$APK" 2>&1)"
echo "$SIG_OUT" | grep -E "Verifies|Verified using v[123] |Number of signers:|Signer:"
echo "$SIG_OUT" | grep -q "Verified using v1 scheme (JAR signing): true"
echo "$SIG_OUT" | grep -q "Verified using v2 scheme (APK Signature Scheme v2): true"
echo "$SIG_OUT" | grep -q "Verified using v3 scheme (APK Signature Scheme v3): true"

echo "==> [4/6] aapt2 badging & standard resource path check"
BADGING="$("$BUILD_TOOLS/aapt2" dump badging "$APK")"
echo "$BADGING" | grep -E "package:|minSdk|targetSdk|launchable-activity:|application-icon-160:|native-code:"
echo "$BADGING" | grep -q "package: name='dev.herdr.android'"
echo "$BADGING" | grep -q "launchable-activity: name='dev.herdr.android.MainActivity'"
echo "$BADGING" | grep -q "application-icon-160:'res/mipmap-anydpi-v26/ic_launcher.xml'"
echo "$BADGING" | grep -q "native-code: 'arm64-v8a'"

echo "==> [5/6] Native .so 16KB ELF LOAD alignment check"
TMPD="$(mktemp -d /tmp/hc-apk-verify-XXXXXX)"
trap 'rm -rf "$TMPD"' EXIT
unzip -q "$APK" "lib/arm64-v8a/*.so" -d "$TMPD"
for so in "$TMPD"/lib/arm64-v8a/*.so; do
  if readelf -lW "$so" | awk '/LOAD/{if ($NF != "0x4000") exit 1}'; then
    echo "  OK 16KB align: $(basename "$so")"
  else
    echo "  FAIL: $(basename "$so") is not 16KB LOAD aligned" >&2
    exit 1
  fi
done

echo "==> [6/6] Headless Android 15 PackageManager.getPackageArchiveInfo() check"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
"$ROOT/scripts/build.sh" :app:testDebugUnitTest --tests dev.herdr.android.ApkPackageVerifyTest "-Dhc.verify.apk=$(realpath "$APK")" --rerun-tasks

echo "ALL 6 APK VERIFICATION GATES PASSED: $APK"
