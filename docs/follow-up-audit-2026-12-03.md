# ON TIME follow-up audit

Reviewed main at `78ed0a7` after PR #11. The review covered the paths from swipe and verification through Room, attendance recalculation, reporting, backup, and the sync worker. The newer swipe and shift-choice behavior is the baseline for this review.

## Fixed in this branch

| Area | Finding and change |
| --- | --- |
| Normal Punch In | Choosing Half Day or Second Shift could bypass a configured earlier Last Punch In time. Store now checks that cutoff before accepting either choice. Home explains when normal Punch In has closed or when a full-day leave blocks it. |
| Extra work | The attendance engine applied the normal cutoff before classifying a holiday or weekly off. A 2 PM Sunday punch now follows the OT or C-OFF path. |
| Early departure | Home rounded the time and could show a warning or permission option inconsistent with engine validation. It now uses the same duration boundaries. |
| Backup | The restore picker read oversized files into memory before applying the limit. It now stops reading at the limit. Version-1 backups without a punch-event list can also be restored. |
| Home | The status card distinguishes half-day, extra work, and unavailable Punch In. Swipe actions and the accessible confirmation path remain available when eligible. |

## Remaining findings and improvements

| Priority | Finding | Proposed change |
| --- | --- | --- |
| High | Two devices can use the same monthly permission on different dates while offline. The sync worker applies records by revision, while local recalculation requires every saved permission to be available. The second record can fail recalculation and prevent later changes from downloading. This is a code-path finding pending a two-device reproduction. | Decide how to settle simultaneous permission claims. Enforce the decision at sync and surface the rejected permission while preserving both punch events and the requested permission in the audit history. Add two-device tests before release. |
| High | Half-day leave can be recorded in advance, then a full-day or extra-work punch can be recorded for the same date. The leave editor and correction path enforce overlap constraints that the normal Punch Out path does not enforce. | Preserve the punch. Prompt the user to resolve the leave record and expose unresolved days in History before finalizing reports. |
| Medium | When Punch Out is missed, Home switches to the new date and the open entry needs a correction through History. | Add an actionable link to the unresolved entry. Keep historical corrections explicit and date-scoped. |
| Medium | Home, History, and reports independently derive time labels and attendance descriptions. This makes rule changes harder to ship consistently. | Provide one typed attendance summary from the domain layer. Keep Compose responsible for presentation and navigation. |
| Medium | Reports count the current scheduled day in the attendance denominator while the shift is still open. The percentage can fall temporarily before Punch Out. | Show a provisional label and expose the cut-off used, or offer a completed-days view. Keep exports consistent with the chosen view. |
| UI | The report and settings screens can be scanned faster on small phones. | Put month and export actions within easy reach, keep high-use Profile rows grouped, and collapse rule details. Use real records for charts and retain a text equivalent. |
| UI | Swipe, shift choice, and status details deserve verification at large text sizes and with TalkBack. | Test gesture cancellation, TalkBack activation, font scaling, and dark-theme contrast. Add Compose coverage for the normal and accessible punch paths. |

## Verification

The 14 Kotlin/JVM attendance and shift tests passed with Kotlin 2.1.10 and JUnit 4.13.2. The branch adds Android regression coverage for the configured cutoff and legacy backups. Verify Android build, lint, emulator tests, two-device sync, and production-signed installation before distributing this update.
