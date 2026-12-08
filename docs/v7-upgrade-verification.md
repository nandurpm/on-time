# ON TIME 7.0.0 upgrade verification

The supported upgrade starts at public v6.1.2. Do not uninstall the existing app. The work calendar, attendance breakdown and reminder controls are presentation changes; keep the Android package, signing certificate, Room schema, attendance calculations, dated swap precedence, punch workflows and recorded data unchanged.

## What to verify

- **Work calendar (Profile → Work calendar):** Move between months, select an ordinary weekday and Saturday, a weekly off day, and both ends of an existing holiday swap. Verify that a Saturday extension appears only on the affected date, and the Sunday shift and company holiday match the existing schedule. Do not create test swaps in a real account.
- **Attendance breakdown (History):** Use a fictional month with a completed full day, a half day, a late full day, a current open punch, a past missing punch-out, and recorded overtime. Compare each category with the underlying entries. A late day can also be a full or half day. A missing or open punch must not be presented as completed attendance.
- **Reminder controls (Profile → Notifications & reminders):** Check app permission, individual Android channels, and exact-alarm availability. Toggle a reminder in a test profile, return from Android Settings and verify the refreshed state. An inexact alarm is not a guarantee of delivery; verify an actual qualifying lunch reminder separately on a test device. Do not send a Firebase campaign for this check.
- **Regression:** Record an ordinary punch-in/out in a fictional account; check the update prompt, History corrections, report exports and the existing lunch/holiday policies. Verify readability on a narrow screen and at large text size.

## Candidate and release gates

1. Run Android unit, lint, build and emulator verification on the exact candidate source.
2. Build v7.0.0 (version code 7100000) with the existing signing setup only after signing is approved. The release workflow injects the version; do not change the release marker on main to create a test candidate.
3. In a disposable test device, install public v6.1.2, seed fictional records, preferences and a dated swap, then install the signed v7.0.0 candidate over it. Verify the seeded data, calendar, notification preferences, exports and punch flows. Keep a copy of the sanitized results, not device data.
4. Keep the update optional. Publish only after approval, then verify the public APK checksum, version, signed feed and unchanged minimum supported version.
