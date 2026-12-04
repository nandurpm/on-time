# Verification and release readiness

## Build

Use JDK 17 with Android SDK Platform 35 and Build Tools 35.0.0. Run these commands from the repository root:

```sh
./gradlew testDebugUnitTest assembleDebug lintDebug
./gradlew connectedDebugAndroidTest
```

The local default debug APK uses package ID `dev.ontime`, version `5.0.2` and minimum Android 8.0; CI can inject release version metadata. It uses an Android debug certificate. A release signed with the production identity requires a separate installation if the debug build is already installed. Export a backup before removing the debug build.

## Specification review

| Original sections | Implementation and verification |
| --- | --- |
| 1–3, 13, 17, 21–24 | Native Compose screens, local onboarding, Room with a durable outbox, build wrapper and GitHub workflows. JVM coverage includes attendance boundaries, reminders and workbook structure. Android coverage exercises Room operations and PDF rendering. |
| 4–8, 12 | Attendance, late bands, early departure, separate permissions, CL, LOP, OT and C-OFF are stored and calculated locally. The 2027 list has 18 enabled holidays and one disabled bank closing date. Saturday OT remains provisional. C-OFF requires a conversion setting. Correction history is retained. Editing OT independently of punch times still needs a dedicated audit action. |
| 9–11 | Device biometrics, manual fallback, optional location and offline reminder scheduling are implemented. Verify real fingerprint success, actual GPS fixes and denied permissions, reboot delivery and exact-alarm permission on physical hardware before release. |
| 14–16, 20 | The dedicated Supabase schema is deployed. The correction quota is five per India-time month and the server now enforces the receipt month to prevent client backdating. SQL regression coverage includes isolation, duplicate retries, stale-write preservation, the quota, and backdating; run it only on an isolated test project. Live GitHub login and cross-device retry and conflict scenarios require two configured devices. The conflict screen applies the cloud copy and archives local proposals. If the cloud has no record, the rejected edit can be archived explicitly. |
| 18 | Release workflow publishes an APK and checksum. The updater checks version, checksum, package and signing identity before invoking Android's installer. A signed update over an earlier production build still requires the persistent signing identity and two signed releases. |
| 19 | Reports use local records and provide monthly and yearly views and PDF/XLSX exports. Validate the Android save and share pickers with the intended recipient apps on a phone. Restore requires a fresh database and a cloud-linked backup can sync only to its original account. |

## Owner setup

Follow [cloud setup](cloud.md) to enable GitHub and allow the app redirect. Use two disposable GitHub identities on two devices to check account isolation, offline reconnect, concurrent edits, manual resolution and account deletion. The SQL regression tests use synthetic identities in transactions and leave no test rows.

For production signing, create the GitHub environment `release` and add `SIGNING_KEYSTORE_BASE64`, `SIGNING_STORE_PASSWORD`, `SIGNING_ALIAS` and `SIGNING_KEY_PASSWORD`. Keep the keystore and credentials private and reuse the same production signing identity for every update.


## Signed-update release gate

Run **Signed release** against `main`, select a newer version (for example `v0.1.2`), and leave **Publish** unchecked to build a same-key candidate without changing the public update feed. Android build codes are derived from the version tag, with a reserved base of 100000 above early pilot APK codes. Verify that the candidate code is higher than installed pilot builds.

On a test phone or emulator, install the prior signed APK and create a sample local attendance record. After the candidate is checked, publish from the same main commit and version. Reopen the prior app, check the banner (or use the manual check when testing an older app), download the update, and approve the Android installer. Reopen Home and History to confirm the new version and the preserved record. A successful GitHub build alone does not verify this flow.


## 0.1.3 physical-device checks

- Start on the previous signed release, save a disposable attendance record, then use the in-app update to install the new version and reopen History.
- On an Android 13+ phone, test notifications allowed and blocked, the **Attendance reminders** and **Urgent reminders** channels, exact-alarm permission, battery saver, airplane mode and reboot. A delayed morning alert may be promoted to one late reminder within 60 minutes of shift start when no punch exists.
- On a small screen with large text, verify the swipe track stays usable. Confirm a tap or partly completed swipe does not save a punch. With TalkBack, try the custom action and its confirmation. Check the Half Day / Second Shift choice after 10:30 and before 12:30, an 11:40 arrival with 17:00 and 19:55 departures, and the calculated second-shift reminder. Confirm the Home header reflects saved name/company and History explains a half-day. Repeat with operating-system dark mode and verify Settings, History and Reports.

## Update policy in 4.0.1

The release workflow includes `update.json` and its production-key signature `update.json.sig` alongside the signed APK and the legacy SHA-256 asset. Minor and patch releases are optional unless the release environment sets `FORCE_UPDATE` or raises `MINIMUM_SUPPORTED_VERSION`. A release under a higher major version normally requires an update. The app verifies the APK against the published checksum, its installed package and signing certificate, its Android compatibility, and its increasing version code before storing a required update locally. The fallback opens the exact verified release page. If a check fails before verification, attendance remains available.

On a disposable installation, verify an optional patch release and a signed higher-major release from a controlled feed. Test restart, Android Back, cancellation of installation, removal of the downloaded APK followed by an offline retry, and recovery after reconnect. Test incorrect checksums, lower version codes and mismatching package signatures before exercising the installer. Use a test account or local records to check whether pending writes and backup contents survive upgrade. Keep any test feed and APKs separate from the production release.
