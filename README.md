# OnePlus TV

A custom Android TV home screen, live TV, local streaming and reversible cleanup in one repository.

**[Download the source](https://github.com/yuvarajsivah-1993/oneplus-tv/archive/refs/heads/main.zip)** · [Setup and restore](docs/setup.md) · [Assisted setup](PROMPT.md) · [Remote controls](docs/remote.md) · [Build and test](docs/development.md) · [Contribute](CONTRIBUTING.md)

## What you can do

| Component | Features |
| --- | --- |
| [Zephyr](launcher/) | Start on a lightweight dock, pin apps, navigate folders, browse recent apps, switch apps, adjust sound, manage sleep and open the control centre. |
| [JioTV+](jiotv/) | Browse a guide, search channels, save favourites and watch live TV with your own eligible account. |
| [Castroom](castroom/) | Stream movies, present photo slideshows or mirror a Mac window or display with optional stereo audio. Includes the Android TV receiver and Mac, iPhone and iPad sender sources. |
| [TV setup](tools/tv.py) | Identify the device, check installed apps, preview a cleanup plan and restore changes saved by this tool. |
| [Remote utilities](remote/) | Pair a computer to the TV and test directional navigation. |

The launcher puts Castroom and JioTV+ first on a fresh dock and opens both from the control centre when installed. The three Android apps have separate package identities so you can update one at a time. A saved dock or theme can override the initial order.

## Quick start

Start with a read-only check. Enable Android debugging on the TV, use a trusted local network and approve the connection on the TV. Install Android platform tools and Python 3.9 or newer on your computer.

```sh
git clone https://github.com/yuvarajsivah-1993/oneplus-tv.git
cd oneplus-tv
adb devices
# For network debugging, connect using the address and port shown on the TV.
# adb connect HOST:PORT
python3 tools/tv.py SERIAL audit
```

Replace SERIAL with the exact entry from adb devices. The [build guide](docs/development.md) covers JDK 17, Go 1.26 and Android SDK 34. With those installed, build and preview the installation.

```sh
bash build.sh
python3 tools/tv.py SERIAL install
```

Add `--apply` to install. [Try the launcher before switching Home](docs/setup.md). Cleanup is optional and requires a separate command. No setup step silently uninstalls apps, disables the factory launcher or grants accessibility access.

## Compatibility

| Device | Support |
| --- | --- |
| OnePlus Y1S C00, Cebu, Android 11 | Device profile for Home and optional cleanup. Read-only audit verified on hardware. |
| Other Android TVs | Audit available. APK compatibility varies. Home changes and cleanup are blocked. |
| JioTV+ | Current native build requires 32-bit ARM support. Requires your own sign-in and access to the service. |
| Castroom | Android TV 8+, macOS 12+ for files, macOS 14+ for mirroring, iOS 17+ for the mobile sender. |

The individual apps have been used on a OnePlus TV. The combined source build and new launcher shortcuts still need a fresh hardware run. Mirroring targets up to 1080p at 30 fps. We observed audio buffering on Wi-Fi. Use direct file playback for movies. Keep the sender awake and use a trusted LAN because local streaming is unencrypted.

## Help and participation

[Report an issue](https://github.com/yuvarajsivah-1993/oneplus-tv/issues/new/choose) · [Security](SECURITY.md) · [License](LICENSE) · [Component notices](NOTICE.md)

This is an independent community project. It does not include subscriptions, account credentials or channel content. Product names belong to their respective owners.
