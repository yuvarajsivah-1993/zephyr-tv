# Zephyr Home

The Android TV launcher handles the dock, folders, recent apps, controls and remote shortcuts.

- [Default apps and appearance](app/src/main/res/values/config.xml)
- [Launcher code](app/src/main/java/com/gathin/tvhome/)
- [Device manifest](app/src/oneplus/AndroidManifest.xml)
- [Unit tests](app/src/test/)

From this directory, run `./gradlew -PonePlusTv=true assembleRelease testReleaseUnitTest`. The OnePlus option enables device-specific startup and control centre behaviour.

[Try Home and restore your previous launcher](../../docs/setup.md) · [Remote controls](../../docs/remote.md)
