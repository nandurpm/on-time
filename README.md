# ON TIME
Personal Attendance & Punch Tracker for Android 8.0 and later. The phone stores daily punches locally. Configure cloud access for GitHub login and multi-device backup. This is a personal reference application.

## Build and test
Install JDK 17, Android SDK platform 35, Android build tools 35.0.0. The checked-in wrapper downloads and verifies Gradle 8.11.1. Open the repository in Android Studio or run from its root:

    ./gradlew testDebugUnitTest assembleDebug lintDebug
    ./gradlew connectedDebugAndroidTest

The debug APK path is `app/build/outputs/apk/debug/app-debug.apk`. GitHub Actions uses the same build command and uploads the result as **ON-TIME-debug**. Download and extract the artifact before opening the APK on Android.

## Configuration
The cloud integration reads SUPABASE_URL and SUPABASE_ANON_KEY from environment variables or Gradle properties. The checked-in public client configuration is a fallback. Only a publishable client key belongs in the APK. See [cloud setup](docs/cloud.md) for migrations, authentication redirects and user isolation.

## Signed releases
Create a GitHub environment named `release` with secrets `SIGNING_KEYSTORE_BASE64`, `SIGNING_STORE_PASSWORD`, `SIGNING_ALIAS` and `SIGNING_KEY_PASSWORD`. Back up the keystore privately and reuse it for all production releases. The tag workflow builds and tests tags of the form `v1.2.3`. Release APKs use a monotonically increasing Android version code derived from the version tag. You can also run **Signed release** from `main` with **Publish** unchecked to verify a signed candidate without changing the public release feed. Releases include ON-TIME.apk and ON-TIME.apk.sha256. Debug and production APKs have different signing identities. Export local records before changing between them.

## Default attendance rules
The work calendar uses Asia/Kolkata. Monday–Friday is 08:15–17:00 and Saturday is 08:15–15:30. Local clock minutes determine the arrival band. The first three late arrivals through 08:20 use the first allowance. Later arrivals through 08:30 can use the second set of three. The second allowance can also cover earlier arrivals after the first set runs out. Allowances reset each calendar month.

Punch corrections require a reason and are limited to five per account per calendar month. The correction quota resets at midnight India time (Asia/Kolkata) on the first of the month.

Swipe to Punch In or Punch Out. A screen-reader action is available with an explicit confirmation. On working days, a punch from 08:31 through 12:30 asks whether to record Half Day or Second Shift. Punch-in closes after 12:30. Second Shift arrivals through 11:30 have a full-day target of 19:45. Arrivals from 11:31 through 12:30 have a full-day target of 20:45. A departure before the normal shift end (17:00 on weekdays, 15:30 on Saturdays) is Absent. A departure at or after the normal shift end earns Half Day until the full-day target is reached. A valid one-hour or two-hour permission reduces the full-day target by that amount. An explicitly selected Half Day cannot use permission. Second Shift reminders use the scheduled full-day target. A new regular punch-out before the scheduled end still counts as a half-day unless covered by a valid permission. An earned half-day C-OFF can be recorded against a half-day worked as separate leave credit; it does not change recorded times. Previously completed days retain their saved attendance policy. One-hour and two-hour permissions are separate monthly entitlements and apply only to early departure. Working until 18:00 on a weekday meets the one-hour overtime minimum. Saturday overtime starts at 15:30 and has a one-hour minimum. New records credit overtime in completed hours. On Sundays that are configured as non-working days and on holidays, choose OT or C-OFF when punching in. If you choose OT, the first hour starts at Punch In. C-OFF uses its configured conversion rules.

## Device acceptance
On a test phone, verify persistence after force-stop and restart in airplane mode, duplicate-punch prevention, swipe-to-punch and accessible confirmation, permission-denied GPS behavior, reminder delivery across reboot, calendar boundary dates, opening and sharing both report formats, and signed update installation over an earlier release. Verify authentication and delayed multi-device synchronization using two devices and isolated test accounts before relying on cloud backup.
