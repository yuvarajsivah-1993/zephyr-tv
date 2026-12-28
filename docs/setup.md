# Setup and restore

## Before changing the TV

1. Record the original Home app and make sure you can still open TV Settings. Leave the stock launcher enabled.
2. Connect one TV, authorize your computer and run `adb devices`. Replace SERIAL below with its exact identifier.
3. Run `python3 tools/tv.py SERIAL audit`. Check the model, device, Android API level, CPU support and current Home. Default means the package uses the firmware's original enablement setting.
4. [Build the APKs](development.md). Use the same private signing key for later updates. If a signature differs, Android will reject the update. Keep the installed app and its data until you have a migration plan.

## Install

```sh
python3 tools/tv.py SERIAL install
python3 tools/tv.py SERIAL install --apply
```

To install just one component, add `--apps launcher`, `--apps jiotv` or `--apps castroom`. The installer checks for all requested files and ARM support before starting. Updates are sequential. An error stops subsequent installations and leaves earlier successful updates in place.

## Try Home

```sh
adb -s SERIAL shell am start -n com.gathin.tvhome/.MainActivity
```

Confirm the dock, Settings and remote navigation work. Check both app shortcuts. If you want Zephyr as default on a matching OnePlus profile, run the preview and then apply it.

```sh
python3 tools/tv.py SERIAL home
python3 tools/tv.py SERIAL home --apply
```

The helper checks that Zephyr takes focus and saves the previous Home before switching. If the firmware ignores the selection, use TV Settings to choose Home. The helper leaves both launchers installed.

## Optional cleanup

Only three optional items are available on the OnePlus C00 profile.

| Item | What you lose while disabled |
| --- | --- |
| feedback | Google feedback reporting |
| guide | OnePlus user guide |
| relax | Relaxation app |

```sh
python3 tools/tv.py SERIAL clean --items guide relax
python3 tools/tv.py SERIAL clean --items guide relax --apply
```

The tool skips absent and already-disabled packages. It saves prior states in the local .tv-state directory before making changes. Keep that directory private and retain it for recovery. After each batch test Home, Settings, HDMI, Wi-Fi, Bluetooth, playback and standby. Stop if any function changes unexpectedly.

## Undo

```sh
python3 tools/tv.py SERIAL restore
python3 tools/tv.py SERIAL restore --apply
python3 tools/tv.py SERIAL audit
```

Restore uses the saved package states and Home for the same device and firmware. It cannot undo changes made before this tool, recover a deleted state file or downgrade APKs. If firmware changes, review the saved record and use Settings to restore the affected apps manually. If the screen is blank, use the still-authorized computer to open Settings with `adb -s SERIAL shell am start -a android.settings.SETTINGS`. Choose the original Home under default apps.

Disconnect ADB and turn off debugging when finished. Keep a way to reach Settings before disconnecting.
