# Troubleshooting

| Symptom | What to check |
| --- | --- |
| App asks for notification access | Enable app notifications in Android Settings and return. On newer Android versions, check each reminder channel and sound separately. |
| No reminder or sound | Check the scheduled time, relevant notification channels, Do Not Disturb, battery restrictions, and exact alarm access where the app requests it. Verify on the phone after a reboot if relying on it. |
| Punch is missing or swipe did not save | Wait for Home to load, check History and the work date, and complete the swipe. Use the accessible confirmation if needed. Do not repeat a saved punch. |
| A late punch still says “late” | An allowance can cover an arrival without making it on time. Check its time band, remaining count, and whether departure also meets the shift rule. |
| Device is offline or cloud data looks stale | Confirm local history, reconnect, sign in with the correct cloud account, and review pending or conflicting changes in Profile. |
| PDF saves but cannot open | Use **Open saved PDF** (formerly **View PDF**), or open the file from the folder you chose in Android Files. A compatible viewer is needed. |
| Excel or PDF export fails | Try a writable local folder, confirm free space, and repeat with the intended period selected. Do not share a screenshot containing private attendance data when reporting it. |
| New daily notice does not appear | A previous notice may already have shown today (IST). Open Home with internet after onboarding. This is not the APK update popup. |
| New release does not appear in the app | Compare the installed version with the signed [latest release](https://github.com/nandurpm/on-time/releases/latest) and retry online. A workflow start or candidate artifact is not a public release. |
| Installer reports a signature conflict | Do not uninstall before exporting a backup. Debug and public release keys differ; the same signing identity is required for an in-place update. |

Report an ordinary reproducible issue with your app version, Android version, steps, and what you expected. Remove names, locations and record IDs. For security and privacy issues, see the [security guide](https://github.com/nandurpm/on-time/blob/main/SECURITY.md).
