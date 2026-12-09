# ON TIME

ON TIME is a **local-first Android attendance and punch tracker**. Record an IN and OUT punch, see how the configured schedule classifies the day, and export a personal attendance report. It is a personal reference, not an employer payroll or attendance system.

[Download the current signed Android release](https://github.com/nandurpm/on-time/releases/latest) · [User and maintainer handbook](docs/wiki/Home.md) · [Changelog](CHANGELOG.md)

## What you can do

| Area | What it covers |
| --- | --- |
| **Home** | Swipe to punch IN or OUT, see saved times and today's status, and track remaining late allowances. A confirmed accessibility action is available. |
| **History** | Review attendance and missing punches, request corrections with a reason, and record eligible leave. |
| **Reports** | View monthly or yearly totals, then save or share PDF and Excel reports. |
| **Profile** | Edit personal details, work rules, reminders, appearance, location, backups, and optional cloud sign-in. |

ON TIME supports Android 8.0 (API 26) and newer. Attendance is saved on the device first. Optional Supabase sign-in provides account-scoped sync; the app does not need a cloud account for local punching.

## Start here

1. Download **ON-TIME.apk** from the official [Releases](https://github.com/nandurpm/on-time/releases/latest) page. Update an existing signed installation in place; do not uninstall it first.
2. Allow app notifications and check the work schedule in Profile. Check Android reminder permissions if you rely on alerts.
3. Open **Home** and swipe to punch. Use **History** to confirm the saved record and **Reports** to export it.

See [installation and updates](docs/wiki/Getting-Started.md), [attendance rules and examples](docs/wiki/Attendance-Rules.md), [daily attendance and exports](docs/wiki/Daily-Use-and-Reports.md), or [troubleshooting](docs/wiki/Troubleshooting.md).

## Develop and maintain

Use JDK 17, Android SDK Platform 35 and Build Tools 35.0.0. The checked-in Gradle 8.14.4 wrapper verifies its distribution.

```sh
./tools/check-android-environment.sh
./gradlew testDebugUnitTest lintDebug assembleDebug
./gradlew connectedDebugAndroidTest
```

On Windows PowerShell, run the same tasks with `.\gradlew.bat`. Device tests require an emulator or connected test device. The debug APK is `app/build/outputs/apk/debug/app-debug.apk`; GitHub Actions also uploads the **ON-TIME-debug** artifact. Debug and production builds use different signing identities.

See the [development guide](docs/wiki/Development.md), [cloud setup](docs/cloud.md), [release guide](docs/wiki/Release-Guide.md), [contributing guide](CONTRIBUTING.md), and [security guide](SECURITY.md). Published behavior depends on the version installed. A merge into `main` does not by itself make the change available to users.
