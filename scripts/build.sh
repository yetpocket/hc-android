#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

export JAVA_HOME="${JAVA_HOME:-/data00/tc/jdk-21.0.13.1+2}"
export ANDROID_HOME="${ANDROID_HOME:-/data00/tc/sdk}"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-/data00/tc/gradle}"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"

CMD="${1:-debug}"
case "$CMD" in
  test)
    ./gradlew :core:herdr:test :core:terminal:test :core:transport:testDebugUnitTest :app:testDebugUnitTest --offline
    ;;
  e2e)
    echo "==> Running full headless E2E integration suite (wire + VT + live sshd + UI journey + release APK verification)"
    ./gradlew :core:herdr:test :core:terminal:test :core:transport:testDebugUnitTest :app:testDebugUnitTest --rerun-tasks --offline
    ./gradlew :app:assembleRelease -PhcSkipGradleSign=true --offline
    TMP_KS="$(mktemp -d /tmp/hc-e2e-sign-XXXXXX)"
    trap 'rm -rf "$TMP_KS"' EXIT
    keytool -genkeypair -keystore "$TMP_KS/e2e.p12" \
      -storetype PKCS12 -keyalg RSA -sigalg SHA256withRSA -keysize 2048 -validity 10000 \
      -alias cert -storepass "herdr-release-ks" -keypass "herdr-release-ks" \
      -dname "CN=Herdr Android, OU=Release, O=Herdr, L=Internet, S=Net, C=US" >/dev/null 2>&1
    "$ANDROID_HOME/build-tools/37.0.0/zipalign" -P 16 -f 4 \
      "$ROOT/app/build/outputs/apk/release/app-release-unsigned.apk" "$TMP_KS/aligned.apk"
    "$ANDROID_HOME/build-tools/37.0.0/apksigner" sign \
      --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
      --v1-signer-name CERT --min-sdk-version 21 \
      --ks "$TMP_KS/e2e.p12" --ks-key-alias cert \
      --ks-pass pass:herdr-release-ks --key-pass pass:herdr-release-ks \
      --out "$TMP_KS/signed-release.apk" "$TMP_KS/aligned.apk"
    "$ROOT/scripts/verify-apk.sh" "$TMP_KS/signed-release.apk"
    ;;
  debug|apk)
    ./gradlew :app:assembleDebug --offline
    echo "APK: $ROOT/app/build/outputs/apk/debug/app-debug.apk"
    ;;
  release)
    ./gradlew :app:assembleRelease --offline
    echo "APK: $ROOT/app/build/outputs/apk/release/app-release.apk"
    ;;
  check)
    ./gradlew :core:herdr:test :core:terminal:test :core:transport:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease --offline
    ;;
  *)
    ./gradlew "$@" --offline
    ;;
esac
