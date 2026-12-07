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
