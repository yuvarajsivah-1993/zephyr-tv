#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export ANDROID_USER_HOME="${ANDROID_USER_HOME:-$HOME/.android}"
export KEYSTORE="$ANDROID_USER_HOME/debug.keystore"
mkdir -p dist
(cd apps/launcher && ./gradlew --no-daemon --max-workers=2 -PonePlusTv=true assembleRelease testReleaseUnitTest "$@")
bash apps/jiotv/build.sh "$@"
bash apps/castroom/build.sh tv
cp apps/launcher/app/build/outputs/apk/release/app-release.apk dist/Zephyr.apk
cp apps/jiotv/android/app/build/outputs/apk/release/app-release.apk dist/JioTV.apk
cp apps/castroom/dist/Castroom.apk dist/Castroom.apk
(cd dist && shasum -a 256 Zephyr.apk JioTV.apk Castroom.apk > SHA256SUMS)
