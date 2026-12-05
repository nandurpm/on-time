# Contributing to ON TIME

Use an issue to explain the problem or desired change. For bugs, include Android and installed app versions, a short reproduction, expected and actual behavior, and whether cloud sync, a reminder, or a custom schedule is involved. Use synthetic punches and redact identity, precise location and account information.

1. Branch from current `main` and keep the change focused.
2. For rules, add boundary cases with exact dates, local times, workday type and balances. Preserve historical policy snapshots unless a deliberate migration is reviewed.
3. Run `./gradlew testDebugUnitTest lintDebug assembleDebug` and run device checks for punch controls, notifications, reports, update or cloud changes.
4. Open a PR with the change, test results and anything not verified. Do not modify the release marker or push a release tag just to open a PR.

See the [development guide](docs/wiki/Development.md), [release guide](docs/wiki/Release-Guide.md), [changelog](CHANGELOG.md) and [security policy](SECURITY.md).
