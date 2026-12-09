#!/usr/bin/env bash
set -euo pipefail

required_java=17
required_platform="android-35"
required_build_tools="35.0.0"

java_version="$(java -version 2>&1 | sed -n 's/.*version "\([0-9][0-9]*\).*/\1/p' | head -1 || true)"
if [[ "${java_version:-}" != "$required_java" ]]; then
  echo "ON TIME requires JDK $required_java; detected ${java_version:-none}." >&2
  exit 1
fi

sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$sdk_root" && -f local.properties ]]; then
  sdk_root="$(sed -n 's/^sdk.dir=//p' local.properties | head -1 | sed 's#\\:#:#g')"
fi
if [[ -z "$sdk_root" || ! -d "$sdk_root" ]]; then
  echo "Android SDK not found. Set ANDROID_HOME/ANDROID_SDK_ROOT or sdk.dir in local.properties." >&2
  exit 1
fi

platform="$sdk_root/platforms/$required_platform"
build_tools="$sdk_root/build-tools/$required_build_tools"
if [[ ! -d "$platform" ]]; then
  echo "Missing Android SDK Platform 35: $platform" >&2
  exit 1
fi
if [[ ! -x "$build_tools/aapt" ]]; then
  echo "Missing Android Build Tools $required_build_tools: $build_tools" >&2
  exit 1
fi

echo "Android environment ready: JDK $java_version, $required_platform, Build Tools $required_build_tools."
