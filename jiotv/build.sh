#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
lib=android/app/src/main/jniLibs/armeabi-v7a
mkdir -p "$lib"
(cd server && CGO_ENABLED=0 GOOS=linux GOARCH=arm GOARM=7 go build -trimpath -ldflags "-s -w" -o "../$lib/libjiotvgo.so" .)
cd android
./gradlew --no-daemon --max-workers=2 assembleRelease "$@"
