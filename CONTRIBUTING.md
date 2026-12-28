# Contributing

Start with the [build and test guide](docs/development.md). Pick a single change, create a branch and open a pull request with the problem, expected result, device model, Android version and checks performed. Separate device observations from simulator or unit tests.

For a device profile, include model and device codes, Android API level, the optional function each package provides and instructions to restore its original state. Test with existing disabled packages and an interrupted run. Never disable launchers, setup, system UI, account services, input, network, updates or recovery components. Keep audit read-only and changes opt-in.

For interface changes, test long labels, remote focus, Back, launch and resume. Use synthetic sample media. Remove identifiers, addresses, codes and personal recommendations from examples. Do not submit private signing files, account state, channel streams or captures of personal media.
