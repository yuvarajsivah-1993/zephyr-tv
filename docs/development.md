# Build and test

Install JDK 17, Go 1.26, Android SDK platform 34, build-tools 34.0.0 and platform tools. Set JAVA_HOME and ANDROID_HOME. Use an absolute SDK path. The first Gradle and Go builds fetch dependencies. The verified build host is macOS.

```sh
bash build.sh
(cd dist && shasum -a 256 -c SHA256SUMS)
python3 -m unittest discover -s tests
(cd jiotv/server && go test ./...)
node --check jiotv/server/web/static/tv/tv.js
```

The root build produces Zephyr.apk, JioTV.apk and Castroom.apk in dist. It runs the launcher unit tests and uses a local Android development key. Set ANDROID_USER_HOME to a private directory if you need a separate key. Keep this directory for future updates. Never distribute it. For cached builds pass `--offline` to Gradle via the root build script.

## Source map

| Location | Purpose |
| --- | --- |
| launcher/app/src/main | Launcher screens, control centre, navigation and defaults in res/values/config.xml |
| launcher/app/src/oneplus | Direct Boot manifest overlay enabled by -PonePlusTv=true |
| launcher/app/src/test | JVM tests for remote behaviour, app order and UI state |
| jiotv/android | Kotlin activity, Android media playback, loopback server lifecycle and remote bridge |
| jiotv/server | Go backend, embedded frontend and tests. The Android interface is in web/static/tv. |
| castroom/tv | Receiver, queue, subtitles, H.264 surface and audio playback |
| castroom/mac and castroom/ios | Native senders and shared transport |
| tools and tests | Device audit, setup, rollback and simulated TV tests |

For individual builds run `(cd launcher && ./gradlew -PonePlusTv=true assembleRelease testReleaseUnitTest)`, `bash jiotv/build.sh` or `bash castroom/build.sh tv`. The JioTV build cross-compiles its Go executable for ARMv7 before packaging it. No stored account is required to compile.

For the Mac sender run `cd castroom`, then `bash build.sh mac` and `python3 tests/stream.py`. Build the receiver before using `bash package.sh`. See the [sender guide](../castroom/README.md) for iOS signing, mirroring and streaming tests.

Before releasing, test on a spare Android TV. Verify launch from the dock, default Home and rollback, sign-in, live playback, pause and resume, the Mac picker, sound and reconnection. Never run a device mutation in CI.
