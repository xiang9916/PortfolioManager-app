#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ANDROID_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
REPO_ROOT="$(cd "${ANDROID_ROOT}/.." && pwd)"

resolve_java_home() {
  if [[ -n "${JAVA_HOME:-}" && -x "${JAVA_HOME}/bin/java" ]]; then
    printf "%s\n" "${JAVA_HOME}"
    return 0
  fi
  local candidate
  for candidate in /opt/homebrew/opt/openjdk@17 /usr/local/opt/openjdk@17; do
    if [[ -x "${candidate}/bin/java" ]]; then
      printf "%s\n" "${candidate}"
      return 0
    fi
  done
  return 1
}

resolve_android_home() {
  if [[ -n "${ANDROID_HOME:-}" && -d "${ANDROID_HOME}/platforms" ]]; then
    printf "%s\n" "${ANDROID_HOME}"
    return 0
  fi
  local candidate
  for candidate in "${REPO_ROOT}/../android-sdk" "${ANDROID_ROOT}/../android-sdk"; do
    if [[ -d "${candidate}/platforms" ]]; then
      (cd "${candidate}" && pwd)
      return 0
    fi
  done
  return 1
}

JAVA_HOME="$(resolve_java_home)" || {
  echo "JDK 17 not found. Set JAVA_HOME." >&2
  exit 1
}
ANDROID_HOME="$(resolve_android_home)" || {
  echo "Android SDK not found. Set ANDROID_HOME." >&2
  exit 1
}
export JAVA_HOME ANDROID_HOME
export ANDROID_SDK_ROOT="${ANDROID_HOME}"
export PATH="${JAVA_HOME}/bin:${PATH}"

cd "${ANDROID_ROOT}"
if [[ "$#" -gt 0 ]]; then
  exec ./gradlew "$@"
fi

./gradlew testDebugUnitTest assembleRelease
APK_PATH="${ANDROID_ROOT}/app/build/outputs/apk/release/app-release.apk"
if [[ ! -f "${APK_PATH}" ]]; then
  echo "Release APK not found: ${APK_PATH}" >&2
  exit 1
fi
APK_BYTES="$(wc -c < "${APK_PATH}" | tr -d ' ')"
APK_SIZE="$(du -h "${APK_PATH}" | awk '{print $1}')"
printf 'Release APK: %s\nSize: %s (%s bytes)\n' "${APK_PATH}" "${APK_SIZE}" "${APK_BYTES}"
