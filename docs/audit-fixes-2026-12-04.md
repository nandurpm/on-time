# December 4 attendance audit fixes

The bundled Tamil Nadu packs add missing dates and preserve imported or manually edited rows. The official dates for Ayutha Pooja and Deepavali are October 19 and November 8 in 2026, and October 8 and October 28 in 2027.

- [Tamil Nadu Gazette Extraordinary No. 721, 2025](https://stationeryprinting.tn.gov.in/extraordinary/2025/721_Ex_II_1_2025.pdf)
- [Tamil Nadu Gazette Extraordinary No. 437, 2026](https://stationeryprinting.tn.gov.in/extraordinary/2026/437_Ex_II_1_2026.pdf)

Use Profile → Work calendar to install a pack. CSV import remains available for company calendars and years without a bundled pack.

Room still uses schema version 1. For the first schema change, commit the exported schemas, register an explicit migration from version 1, and add a MigrationTestHelper fixture with an open punch, a pending mutation, and an account binding. Keep the original table and column names in the migration where possible, and verify version-1 JSON backups independently.

Attendance totals that depend on other days in a month are recalculated on each device when a punch or correction is applied. Sending a second derived mutation for each reallocated allowance would introduce unnecessary version conflicts.

For release verification, test the daily backup with the Android document providers the app supports. On two devices, confirm a rejected edit and a concurrent change leave unrelated uploads and downloads working. Use a disposable account to test deletion and relinking. Closing an overnight shift retains the punch-in work date and uses the actual elapsed duration for work time.

Add **ON TIME Punch** in Android’s Quick Settings editor. It opens Home for the regular swipe and verification flow.

Remaining design work includes broader ViewModel and Store refactoring, runtime compatibility tests for the minified build, and physical-device checks for holiday reminder delivery. The holiday reminder appears in Work calendar and can send one notification per year from October onwards.
