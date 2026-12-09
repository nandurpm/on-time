# Development

Install **JDK 17**, **Android SDK Platform 35**, and **Build Tools 35.0.0**. Open the repository root in Android Studio or use the checked-in Gradle wrapper (8.14.4). Android 8.0/API 26 is the minimum supported device version.

```sh
./tools/check-android-environment.sh
./gradlew testDebugUnitTest lintDebug assembleDebug
./gradlew connectedDebugAndroidTest
```

On Windows PowerShell, substitute `.\gradlew.bat` for `./gradlew`. The second line requires one test device or emulator. The debug APK is `app/build/outputs/apk/debug/app-debug.apk`.

| Path | Responsibility |
| --- | --- |
| `app/src/main/java/dev/ontime/ui` | Compose screens, attendance controls and onboarding. |
| `app/src/main/java/dev/ontime/domain` | Attendance, allowance, leave and duration calculations. |
| `app/src/main/java/dev/ontime/data` | Room records, transactions, backups and durable sync outbox. |
| `app/src/main/java/dev/ontime/reports` | Report summaries, PDF, Excel and export UI. |
| `app/src/main/java/dev/ontime/cloud` | Sign-in, cloud requests and synchronization. |
| `supabase` | Database migrations and isolated test scripts. |
| `.github/workflows` | Android verification and signed release. |

For test cloud setup use an isolated project and disposable identities. Only the Supabase URL and publishable/anon client key are appropriate for the app build. Never include service-role keys, production attendance or OAuth secrets in a branch.

[Project verification checklist](https://github.com/nandurpm/on-time/blob/main/docs/verification.md) · [Cloud setup](https://github.com/nandurpm/on-time/blob/main/docs/cloud.md)
