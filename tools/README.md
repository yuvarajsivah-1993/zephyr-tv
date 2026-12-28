# TV tools

Run commands from the project root. Use the exact serial from `adb devices`.

| Command | Purpose |
| --- | --- |
| `python3 tools/tv.py SERIAL audit` | Inspect compatibility and current app states. |
| `python3 tools/tv.py SERIAL install` | Preview the apps that will be installed. |
| `python3 tools/tv.py SERIAL home` | Preview the Home change. |
| `python3 tools/tv.py SERIAL clean --items guide` | Preview disabling the user guide. |
| `python3 tools/tv.py SERIAL restore` | Preview restoring saved settings. |

Changes require `--apply`. Keep the local `.tv-state/` directory for recovery. Read the [setup guide](../docs/setup.md) before applying anything.

[Remote utilities](remote/) use separate pairing. See the [remote guide](../docs/remote.md) for their effects.
