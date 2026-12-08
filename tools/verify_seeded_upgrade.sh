#!/usr/bin/env bash
set -euo pipefail

package=dev.ontime
fixture_dir=$(mktemp -d)
trap 'rm -rf "$fixture_dir"' EXIT

git fetch --depth=1 origin refs/tags/v7.0.0
test "$(git rev-parse FETCH_HEAD)" = 99b5096bcecc37c8fbdff072911e848149e02355ea5b78e2f3d3a815ff2e6729
git archive FETCH_HEAD | tar -x -C "$fixture_dir"
./gradlew --stop
(
    cd "$fixture_dir"
    VERSION_CODE=7100000 VERSION_NAME=7.0.0 ./gradlew --no-daemon assembleDebug
)
ONTIME_UPGRADE_FIXTURE=true VERSION_CODE=7100001 VERSION_NAME=7.0.1 ./gradlew assembleDebug assembleDebugAndroidTest

baseline="$fixture_dir/app/build/outputs/apk/debug/app-debug.apk"
candidate=app/build/outputs/apk/debug/app-debug.apk
signer="$ANDROID_HOME/build-tools/35.0.0/apksigner"
certificate() {
    "$signer" verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'
}
previous_certificate=$(certificate "$baseline")
test -n "$previous_certificate"
test "$previous_certificate" = "$(certificate "$candidate")"

python3 tools/seed_upgrade_fixture.py "$fixture_dir/app/schemas/dev.ontime.data.LocalDb/1.json" "$fixture_dir/seed.db"
adb install "$baseline"
adb shell "run-as $package mkdir -p databases"
adb push "$fixture_dir/seed.db" /data/local/tmp/ontime-seed.db
adb shell "run-as $package cp /data/local/tmp/ontime-seed.db databases/on-time.db"
adb shell "run-as $package test -s databases/on-time.db"
adb shell am start -W -n "$package/.ui.MainActivity"
adb shell am force-stop "$package"
adb install -r "$candidate"
adb install app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e seededUpgrade true \
    -e class dev.ontime.data.LocalLedgerIsolationTest#seededUpgradePreservesAttendanceAndPendingEdits \
    "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$fixture_dir/result.txt"
grep -F 'OK (1 test)' "$fixture_dir/result.txt"
