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
  for candidate in "${REPO_ROOT}/../android-sdk" "${ANDROID_ROOT}/../android-sdk" "${HOME}/Library/Android/sdk" "/opt/homebrew/share/android-commandlinetools"; do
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

verify_apk_entry() {
  local apk="$1"
  local entry="$2"
  local source="$3"
  local tmp
  if ! unzip -Z1 "${apk}" | grep -Fx "${entry}" >/dev/null; then
    echo "FAIL: ${apk} 缺少 ${entry}" >&2
    return 1
  fi
  tmp="$(mktemp "${TMPDIR:-/tmp}/pm-apk-verify.XXXXXX")"
  if ! unzip -p "${apk}" "${entry}" >"${tmp}" || ! cmp -s "${tmp}" "${source}"; then
    rm -f "${tmp}"
    echo "FAIL: ${apk} 中的 ${entry} 与根目录 ${source##*/} 不一致" >&2
    return 1
  fi
  rm -f "${tmp}"
}

verify_apk() {
  local apk="$1"
  local label="$2"
  if [[ ! -f "${apk}" ]]; then
    echo "FAIL: ${label} APK 不存在: ${apk}" >&2
    return 1
  fi
  echo "==> verifying notices in ${apk}"
  verify_apk_entry "${apk}" "assets/LICENSE" "${REPO_ROOT}/LICENSE" || return 1
  verify_apk_entry "${apk}" "assets/CLAUDE.md" "${REPO_ROOT}/CLAUDE.md" || return 1
  echo "    OK: assets/LICENSE, assets/CLAUDE.md"
  local bytes size
  bytes="$(wc -c < "${apk}" | tr -d ' ')"
  size="$(du -h "${apk}" | awk '{print $1}')"
  printf '%s APK: %s\nSize: %s (%s bytes)\n' "${label}" "${apk}" "${size}" "${bytes}"
}

cd "${ANDROID_ROOT}"
DEBUG_APK="${ANDROID_ROOT}/app/build/outputs/apk/debug/app-debug.apk"
RELEASE_APK="${ANDROID_ROOT}/app/build/outputs/apk/release/app-release.apk"
VERIFY_DEBUG=0
VERIFY_RELEASE=0
if [[ "$#" -gt 0 ]]; then
  ./gradlew "$@"
  for arg in "$@"; do
    case "${arg}" in
      *assembleDebug*) VERIFY_DEBUG=1 ;;
      *assembleRelease*) VERIFY_RELEASE=1 ;;
      *assemble|*build) VERIFY_DEBUG=1; VERIFY_RELEASE=1 ;;
    esac
  done
else
  ./gradlew testDebugUnitTest assembleRelease
  VERIFY_RELEASE=1
fi

if [[ "${VERIFY_DEBUG}" -eq 1 ]]; then
  verify_apk "${DEBUG_APK}" "Debug" || exit 1
fi
if [[ "${VERIFY_RELEASE}" -eq 1 ]]; then
  verify_apk "${RELEASE_APK}" "Release" || exit 1
fi
if [[ "${VERIFY_DEBUG}" -eq 0 && "${VERIFY_RELEASE}" -eq 0 ]]; then
  echo "未请求 assemble APK 任务；跳过 APK 声明校验"
fi
