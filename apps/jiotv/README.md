# JioTV+

Use the TV remote to browse channels, open the guide and manage favourites. Sign in on your TV with an eligible account.

| Directory | Responsibility |
| --- | --- |
| [android](android/) | Kotlin activity, media playback and remote keys |
| [server](server/) | Local service and programme data |
| [server/web/static/tv](server/web/static/tv/) | Guide, channel search, preferences and sign-in screens |

From this directory, run `bash build.sh` to build the ARMv7 service and package it into the Android app. Use `(cd server && go test ./...)` to run service tests.

[Build requirements](../../docs/development.md) · [Remote controls](../../docs/remote.md)
