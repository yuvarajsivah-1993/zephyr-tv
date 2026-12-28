# Remote guide

| Screen | Action | Result |
| --- | --- | --- |
| Home | Arrows and OK | Move focus and launch a tile |
| Home | Hold OK on a tile | Open app actions |
| Home | Menu on a configured OnePlus remote | Open the control centre, including Castroom and JioTV+ when installed |
| JioTV+ | Left | Open the guide |
| JioTV+ | Up or Down during playback | Change channel |
| JioTV+ | Right | Open settings |
| JioTV+ | OK | Toggle playback information |
| Castroom | Left or Right | Skip 10 seconds. Hold to scan. |
| Castroom | OK | Pause or resume |
| Castroom | Down twice | Open speed, audio and caption options |
| Castroom library | Right or Left | Queue or remove a title |

Remote mappings vary by firmware. System-wide shortcuts may need manual accessibility setup. Review each permission on the TV.

## Optional computer remote

Install androidtvremote2 in a Python virtual environment. Run `python3 tools/remote/pair.py HOST` and enter the code shown on the TV locally. It stores a private key and certificate beside the script. Pairing also tests a volume step and attempts to restore it. Check the volume afterward. The optional `python3 tools/remote/focus-motion.py HOST` moves focus left and right, so run it only on Home. Never share the pairing files.
