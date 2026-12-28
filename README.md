# Zephyr TV

**A home screen, live TV and local streaming for Android TV.**

Pin the apps you use most, browse live channels with your remote and play a movie straight from your Mac. Install the three apps together or choose only the ones you want.

[![Checks](https://github.com/yuvarajsivah-1993/zephyr-tv/actions/workflows/checks.yml/badge.svg)](https://github.com/yuvarajsivah-1993/zephyr-tv/actions/workflows/checks.yml)

[Download source](https://github.com/yuvarajsivah-1993/zephyr-tv/archive/refs/heads/main.zip) · [Castroom downloads](https://github.com/yuvarajsivah-1993/zephyr-tv/releases/tag/castroom-v1.3.0) · [Install and restore](docs/setup.md) · [Remote guide](docs/remote.md) · [Build from source](docs/development.md)

## Choose your apps

| App | What you can do |
| --- | --- |
| [Zephyr Home](apps/launcher/) | Start on a lightweight dock. Organize apps into folders, switch between recent apps and open the control centre for sound, sleep and device settings. |
| [Castroom](apps/castroom/) | Stream videos and slideshows from a Mac, iPhone or iPad. Mirror a Mac window or display with optional stereo audio. |
| [JioTV+](apps/jiotv/) | Browse the programme guide, find channels and save favourites with your own eligible account. |

On a fresh setup, Zephyr puts Castroom and JioTV+ first in the dock when installed. You can also open them from the control centre. Each app updates independently.

## Get started

You need a computer with Python 3.9+, Android platform tools and a TV authorized for debugging. Connect the TV over USB or use the debugging address and port shown on the TV.

```sh
git clone https://github.com/yuvarajsivah-1993/zephyr-tv.git
cd zephyr-tv
adb devices
```

Replace `SERIAL` with the TV identifier from that list. Start with a read-only check.

```sh
python3 tools/tv.py SERIAL audit
```

Follow the [build guide](docs/development.md) to set up JDK 17, Go 1.26 and Android SDK 34. Then build the APKs and preview the installation.

```sh
bash build.sh
python3 tools/tv.py SERIAL install
```

Add `--apply` to install. The [setup guide](docs/setup.md) explains how to try Zephyr before making it Home, disable selected optional apps and restore your previous setup. Cleanup is a separate choice. The factory launcher stays installed.

## Compatibility

| Feature | Requirements |
| --- | --- |
| Home switching and reversible cleanup | OnePlus Y1S C00, Cebu, Android 11. Other TVs can run the audit. |
| Live TV | Android TV 8+ with 32-bit ARM support and a valid account. |
| Media sharing | Android TV 8+, macOS 12+ or an iOS 17+ sender built with Xcode. |
| Screen mirroring | macOS 14+ and a matching receiver. Targets up to 1080p at 30 fps. |

The individual apps have run on a OnePlus TV. The combined build and new control centre shortcuts still need a hardware test. Mirroring can experience audio delays on Wi-Fi. For movies, choose the file directly. Local streams are unencrypted, so use a trusted network.

## Explore the project

- [Apps](apps/) contains the launcher, receiver, senders and live TV player.
- [Tools](tools/) contains device setup, cleanup, rollback and computer remote utilities.
- [Guides](docs/) covers installation, assisted setup, controls and development.
- [Tests](tests/) checks device safeguards and integration without changing a TV.

[Contribute](CONTRIBUTING.md) · [Report a problem](https://github.com/yuvarajsivah-1993/zephyr-tv/issues/new/choose) · [Security](SECURITY.md) · [License](LICENSE) · [Component notices](NOTICE.md)

Zephyr TV is an independent community project. No subscriptions, credentials or channel content are included.
