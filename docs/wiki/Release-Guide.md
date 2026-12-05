# Release guide

A candidate is not a public update. Do not publish until the exact source revision has passed Android verification and the signed candidate is approved.

1. Work on a branch and open a pull request. Run unit tests, lint and the debug build; run emulator checks for device-specific changes.
2. After merge, choose a newer unused tag that starts with **v**, such as `v5.0.11` (example only). Confirm successful non-PR Android verification for the exact `main` commit.
3. In GitHub, open **Actions → Signed release → Run workflow**, choose **main**, enter the tag, and leave **Publish** unchecked. Confirm the signed candidate succeeded. Inspect the Actions artifact and test the prior-to-candidate in-place upgrade on a test device.
4. Once approved, confirm `main` is still on the same tested commit. Run with the same tag and **Publish** checked. Watch the sign and upgrade-verification jobs and the publication result.
5. Verify the public release has **ON-TIME.apk**, **ON-TIME.apk.sha256**, **update.json** and **update.json.sig**. Verify the update path from the previous signed release; do not rely on the workflow request banner alone.

The workflow injects version metadata from the tag. Reuse the same production signing identity and keep GitHub's `release` environment secrets private. Changing `.github/release-version` on main or pushing a matching version tag can trigger publication; do not do either for a candidate. Do not reuse or move a public version tag. If a release is faulty, prepare a new higher version.

[Terminal commands in the signed release workflow](https://github.com/nandurpm/on-time/blob/main/.github/workflows/release.yml) · [GitHub release page](https://github.com/nandurpm/on-time/releases/latest)
