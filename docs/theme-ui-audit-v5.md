# ON TIME v5.0.0 theme and UI audit

## Scope and evidence

Audited the latest `main` source at the v4.0.2 tag before implementation. Reviewed the Gradle configuration, Compose screens, theme, navigation, onboarding/notice flow, punch control, Room/store paths, updater, tests, release workflow, and existing audit/verification notes. The supplied UI images were treated as visual guidance, not static content.

## Existing implementation

- **Framework/rendering:** Kotlin Android app, native Jetpack Compose, Material 3, Android activity host (`FragmentActivity`), Room + KSP persistence, WorkManager scheduling, Supabase sync, and a durable local outbox.
- **Material version:** Material 3 APIs supplied through the Compose BOM (`2025.04.01`).
- **Theme architecture:** Centralized `OnTimeTheme` and `OnTimePalette` in `ui/Theme.kt`, with explicit light/dark palettes, optional Android 12+ dynamic colours, system/light/dark appearance selection, and shared components such as `Section`, `MetricTile`, `StatusPill`, `SettingsSection`, `BrandHeader`, and `PeriodControl`.
- **Palette:** Light ink `#14213D`, primary blue approximately `#2563EB`, muted blue-grey `#42586E`, background `#F4F6FA`, white surface, green `#126E43`, orange `#92520A`, purple `#6D28D9`, rose `#B91C1C`. Dark background `#0B1120`, card `#172235`, light blue primary, and adjusted semantic colours for contrast.
- **Typography:** Material 3 default typography with local weight overrides; no custom font family is bundled. Headings use bold/extra-bold, body and labels use Material defaults.
- **Shapes/elevation:** Reusable rounded cards are generally 14–20 dp, with 20 dp sections and 16 dp metric tiles. Light cards use thin borders and low elevation; dark cards avoid strong shadows.
- **Spacing/layout:** Screens use 16 dp padding, 8–12 dp vertical rhythm, `widthIn(max = 720.dp)`, `BoxWithConstraints`, font-scale checks, and responsive one/two/three-column metric layouts.
- **Components and icons:** Material outlined icons plus small custom Canvas icons for brand and reports. Punching uses a custom swipe track, visible progress, haptic threshold feedback, and a screen-reader/tap confirmation alternative.
- **Navigation:** Four-tab `NavigationBar` (Home, History, Reports, Profile), Compose `Crossfade`, `rememberSaveableStateHolder`, retained tab state, Android back handling, and a persistent full-screen mandatory updater gate.
- **System bars:** Window background and light/dark status/navigation icon appearance follow the active theme, with compatibility handling for older Android versions.
- **Business/data architecture:** Attendance rules remain in the domain/store layer; local records, corrections, leave, offline changes and sync state are preserved. Updater verifies HTTPS GitHub release assets, checksum, package, signing identity, version name/code and policy signature.

## Findings

### Strengths to retain

1. Material 3 and central palette are already suitable; a competing design system would create unnecessary risk.
2. The four-destination navigation and saveable tab state are appropriate for the supplied references.
3. Swipe punching, accessible tap fallback, haptics, loading state and duplicate guards are already present.
4. The local-first attendance store, correction history, offline outbox, backup/restore and signed updater are important reliability features and must not be replaced during visual work.
5. Existing responsive handling for narrow screens and large font scales is better than a fixed mockup implementation.

### Problems and risks

1. The first-launch path currently shows sign-in/device setup directly; the supplied 4:5 welcome asset is only consumed by the recurring daily notice mechanism. This does not meet the first-launch welcome requirement.
2. The daily notice and first-launch introduction are separate concepts but share similar image presentation; the first-launch flow needs its own acknowledgement state and native Continue action.
3. The source fallback version is still 4.0.1 even though the repository is at v4.0.2 and the requested target is v5.0.0. Release CI injects versions, but local/default metadata is misleading.
4. Some dashboard technical details (verification/reminders/cloud sync) are still visible on the home screen; these are useful but should remain secondary and collapsible rather than compete with the punch action.
5. Physical-device, emulator, signed-upgrade, notification, provider-picker, and live Supabase checks cannot be inferred from source review alone.
6. Production signing credentials and Android SDK availability are environment/repository prerequisites; a local build cannot be called a signed production release without them.

## Recommended v5 design system

Evolve the existing Material 3 system rather than replace it: keep the established ON TIME navy/blue identity, use `#2563EB` as primary, semantic green/red/orange/purple states, `#F4F6FA`/white light surfaces and `#0B1120`/`#172235` dark surfaces. Keep 16 dp screen padding, 16–20 dp cards, 48 dp minimum touch targets, central tokens, accessible labels, and restrained borders/elevation. Use the supplied references for hierarchy: live clock first, one state-dependent punch action, compact metrics, clear calendar/list/report sections, and dedicated settings subpages.

## Implementation plan after audit

- Add a bundled 4:5 first-launch welcome screen with native Continue outside the image; acknowledge once and preserve acknowledgement for upgrades.
- Align default source version metadata and release marker to v5.0.0 while leaving CI's explicit version injection intact.
- Preserve all attendance calculations, sync, updater verification, and existing working UI components.
- Run available tests/build/lint; report environment blockers and unexecuted physical/release checks explicitly.

## Implementation status

- **Completed:** Bundled first-launch 4:5 welcome screen with native Get started action and persistent acknowledgement; existing-user upgrade preservation; Profile → Support → Welcome information revisit path.
- **Completed:** History summary metrics were changed from status-only pills to compact Present/Late/Leave cards. Attendance entry rows now use reference-style date blocks, status pills, duration state, punch times and a details chevron.
- **Completed:** Reports now use the reference subtitle and six compact metrics covering late days, half days, working hours, overtime, CL and C-OFF.
- **Completed:** Material 3 shape tokens were centralized at 8/12/16/20/24 dp while retaining the existing palette and component architecture.
- **Retained:** Home live clock, dynamic attendance data, state-dependent swipe punching, haptic feedback, accessible confirmation, local persistence, offline outbox, synchronization, backups, reports and signed updater checks.
- **Source validation:** `git diff --check` passed and the bundled welcome asset was verified at 1122 × 1402 pixels (approximately 4:5).
- **Blocked/unverified:** Android build, unit/instrumentation tests, lint, emulator screenshots, physical-device accessibility checks, signed APK generation, upgrade installation and GitHub publication require an Android SDK, emulator/device and production release credentials. These are not claimed as passed.

This document is the audit baseline plus implementation status; a final production sign-off still requires the release-environment verification listed above.
