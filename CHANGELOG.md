# Changelog

## 7.0.6

- Protect automatic backups across shared folders and configuration changes (#59).

## 7.0.5

- Require notification setup reliably and show a Christmas image greeting.

## 7.0.4

- Private signed-upgrade verification workflow (#57). (Same commit as 7.0.3.)

## 7.0.3

- Major-update policy and default profile avatar (#56).

## Audit follow-up

- Include a saved designation in PDF and Excel summaries.
- Match local build versions to the repository release marker.
- Extend tests for attendance boundaries, month replay, offline daily notices, and PDF rendering.

## Unreleased

## 7.0.2

- Keep local attendance records readable offline after cloud-account deletion.
- Reject malformed backup mutations and punch events before restoring them.
- Ignore mock, stale, and low-accuracy location fixes used for attendance punches.
- Add Android SDK/JDK preflight checks to local development and CI.

- Group report actions into PDF and Excel cards with a visible date range and separate Save, Share, and Open actions.
- Clarify PDF report summaries and tables. Add readable Excel summaries, filters, frozen headers, and formatted numeric cells.
- Make Profile schedule settings easier to find and clarify what accepting a cloud conflict will change.

- Remove fingerprint and face verification from attendance punches and settings.
- Require Android notifications before opening the attendance app, with a direct Settings path if access is off.

- Keep the punch swipe handle responsive while dragging and animate partial swipes back into place.
- Open correction time pickers at the saved or configured shift times when no punch time is available.
- Home: remove the duplicate Quick actions row and the announcement card that repeated the punch status; show the saved Punch In and Punch Out times at all times; move a missing Punch Out above today's card; wait for the saved day to load before offering a punch.
- History: correct "1.0 days" and "2 hour" wording, stop labelling past days "Scheduled", add a filtered empty state with a way out, and lay out the leave-type chips in a wrapping row.
- Reports: remove the repeated Half days, CL and C-OFF figures, add a Loss of pay tile, give loading and export errors proper states.
- Profile: the Second Shift help text now follows the real rule (after 08:30, up to the Punch In cutoff) instead of a stale 10:30 AM; Appearance is a single segmented control; holiday switches are labelled for TalkBack; sync conflict and archive times use the work time zone.
- Attendance rules, permissions, Second Shift handling, storage, sync, backups and exports are unchanged.

## 5.0.3

- Harden encrypted backup retention with persisted folder read/write access, document-ID-based pruning, and filename timestamp fallback when providers omit modification times.
- Report retention cleanup failures without marking a successfully written backup as failed; add JVM regression coverage for duplicate names and failed deletion.

## 5.0.2

- Keep Home punch recording swipe-only; route the accessible fallback through explicit confirmation and add Compose regression coverage for that flow and switch semantics.
- Preserve remote attendance-removal conflicts for deliberate review, enforce correction quotas using trusted server receipt months, and add a regression case for client backdating.
- Run the first encrypted daily backup immediately, surface backup health and retry controls, and retain only the five newest successfully written backup files.
- Improve narrow-screen History guidance, large-text wrapping, settings/report transitions, and the Profile backup status layout.

## 5.0.1

- Added dynamic Home announcements for punch-out reminders, holidays, and punch-in availability.
- Replaced Home quick-action text buttons with compact accessible icon cards for History, Profile, Punch In/Out, and Attendance.

## 5.0.0

- Added a one-time first-launch welcome introduction using the supplied 4:5 ON TIME branding asset, with an accessible native Get started action outside the image.
- Preserved the existing Material 3 theme, local-first attendance rules, swipe punching, offline outbox, synchronization, backups and signed update verification while aligning local build defaults with v5.0.0.
- Added the pre-implementation theme/UI audit at `docs/theme-ui-audit-v5.md`.
- Production signing, device upgrade verification and publication remain CI/release-environment checks and are not claimed by a local source build.

## 4.0.1

- Redesigned the dashboard, attendance calendar and entries, analytics, and profile settings.
- Added light, dark and system appearance settings, separate punch actions, confirmation feedback, and clearer in-progress and missing-punch labels.
- Added signed-release metadata and a persistent update screen for verified major releases and explicitly required updates.
- Preserved existing attendance rules, records, corrections, backup and restore, account controls, and Supabase synchronization.


## 3.1.0

- Sync audited removals of mistakenly recorded open punches without deleting newer or unsent punches.
- Use green for Punch In and red for Punch Out in both themes. Labels and accessible confirmation remain available.
- Build and test the unsigned APK on a separate runner before handing it to the signing job.

- Encrypt new manual and daily backups with a portable passphrase. Older JSON backups can still be restored. Re-enable daily backups with a passphrase after upgrading.
- Isolate release signing after the unsigned build and pin GitHub Actions.
- Limit attendance sync writes per account without pruning change history.
- Preserve tab state and improve narrow-screen layouts, large text, History targets, and export feedback.

## 2.0.1
- Keep both punches when offline devices claim the same monthly permission. The earliest eligible work date takes precedence.
- Flag overlapping leave in History and reports. Cancel the leave from History to restore its balance without changing punches.
- Open the most recent missing Punch Out directly from Home. Move report exports ahead of the charts and label unfinished attendance percentages as provisional.
- Include the swipe, shift choice, punch cutoff, and backup fixes merged since v0.1.5.

## 0.1.4
- Raise the monthly punch-correction limit from three to five on Android and Supabase. Existing corrections still count, and the quota resets at the start of the month in India time.
- Count unapproved departure before the scheduled shift end as a half-day on new punch-outs. Prior closed days keep their recorded policy.
- Show early departure and half-day C-OFF separately in History; apply available C-OFF explicitly without changing the punch times.
- Move the punch action into Today’s status and add a movable swipe handle, inline summary, and an accessible tap fallback.

## 0.1.3
- A single full-width punch action, optional swipe with tap fallback, and clearer saved times.
- Device dark theme, adaptive Home metrics, and more accessible attendance and report labels.
- Correction history shows the remaining three-per-month quota and uses time pickers; the month follows the same India-time rule as the sync server.
- Reminder times are validated, delayed mornings have a grace window, and blocked Android notifications are visible.
- Signed releases must retain the previous public APK’s certificate and increase its Android version code.

## 0.1.0 development
Initial Android implementation of the ON TIME personal attendance tracker.
