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

Arrivals from 08:31 through 11:29 and from 11:31 through 12:30 count as half-days. The 11:30 exception still requires a punch-out strictly after 16:00, and a new punch-out before the scheduled shift end also requires a valid permission to count as a full day. The ordinary punch-in cutoff is 12:30 inclusive. For new punch-outs, leaving before the scheduled shift end makes an otherwise eligible day a half-day unless a valid early-departure permission covers the shortfall. An earned half-day C-OFF can be recorded against a half-day worked as separate leave credit; it does not change recorded times. Previously completed days retain their saved attendance policy. One-hour and two-hour permissions are separate monthly entitlements and apply only to early departure. Working until 18:00 on a weekday meets the one-hour overtime minimum. Saturday overtime at 15:30 with a one-hour minimum is provisional. C-OFF conversion needs a user-defined policy.

## Device acceptance
On a test phone, verify persistence after force-stop and restart in airplane mode, duplicate-punch prevention, biometric success/cancel/fallback, permission-denied GPS behavior, reminder delivery across reboot, calendar boundary dates, opening and sharing both report formats, and signed update installation over an earlier release. Verify authentication and delayed multi-device synchronization using two devices and isolated test accounts before relying on cloud backup.
