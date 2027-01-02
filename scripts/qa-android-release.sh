#!/usr/bin/env bash
# @file qa-android-release.sh
# @brief Protected prerelease gate exercising local and shared TLS gateways.
# @description
#   Installs the exact signed release APK on an emulator, verifies both pinned
#   TLS gateway contracts, drives end-to-end local and shared UI smoke flows,
#   and confirms the installed APK bytes match the published release artifact.

set -euo pipefail
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
SERIAL="${ANDROID_SERIAL:-${OWLY_DEVICE_SERIAL:-emulator-5554}}"
APK="${OWLY_RELEASE_APK:-${REPO_ROOT}/artifacts/android-release/app-release.apk}"
LOG_DIR="${OWLY_RELEASE_ARTIFACT_DIR:-${REPO_ROOT}/artifacts/android-release}"

for name in OWLY_SMOKE_LOCAL_GATEWAY_URL OWLY_SMOKE_LOCAL_PAIRING_CODE OWLY_SMOKE_LOCAL_EXPECTED_REPLY \
    OWLY_SMOKE_SHARED_GATEWAY_URL OWLY_SMOKE_SHARED_PAIRING_CODE OWLY_SMOKE_SHARED_EXPECTED_REPLY; do
    [ -n "${!name:-}" ] || { printf 'owly-release: missing %s\n' "$name" >&2; exit 1; }
done
[ -f "$APK" ] || { printf 'owly-release: APK not found: %s\n' "$APK" >&2; exit 1; }
mkdir -p "$LOG_DIR"

adb -s "$SERIAL" install -r "$APK" > "${LOG_DIR}/install.log"

OWLY_RUN_AUTH_GATE=0 OWLY_BACKEND_URL="${OWLY_SMOKE_LOCAL_HOST_URL:-$OWLY_SMOKE_LOCAL_GATEWAY_URL}" \
    OWLY_GATEWAY_PROFILE=local OWLY_RUN_AUTH_GATE=0 "${SCRIPT_DIR}/backend-tls-gate.sh" > "${LOG_DIR}/tls-local.log"
OWLY_RUN_AUTH_GATE=0 OWLY_BACKEND_URL="${OWLY_SMOKE_SHARED_HOST_URL:-$OWLY_SMOKE_SHARED_GATEWAY_URL}" \
    OWLY_GATEWAY_PROFILE=shared OWLY_RUN_AUTH_GATE=0 "${SCRIPT_DIR}/backend-tls-gate.sh" > "${LOG_DIR}/tls-shared.log"

OWLY_SMOKE_GATEWAY_URL="$OWLY_SMOKE_LOCAL_GATEWAY_URL" \
    OWLY_SMOKE_PAIRING_CODE="$OWLY_SMOKE_LOCAL_PAIRING_CODE" \
    OWLY_SMOKE_EXPECTED_REPLY="$OWLY_SMOKE_LOCAL_EXPECTED_REPLY" \
    ANDROID_SERIAL="$SERIAL" python3 "${SCRIPT_DIR}/smoke-release-flow.py" 2>&1 \
    | tee "${LOG_DIR}/smoke-local.log"

# Sign-out keeps the previous URL as a convenience. Start the shared profile
# with clean app data so the fixture inputs exercise a separate enrollment.
adb -s "$SERIAL" shell pm clear com.owly.mobile >/dev/null
OWLY_SMOKE_GATEWAY_URL="$OWLY_SMOKE_SHARED_GATEWAY_URL" \
    OWLY_SMOKE_PAIRING_CODE="$OWLY_SMOKE_SHARED_PAIRING_CODE" \
    OWLY_SMOKE_EXPECTED_REPLY="$OWLY_SMOKE_SHARED_EXPECTED_REPLY" \
    ANDROID_SERIAL="$SERIAL" python3 "${SCRIPT_DIR}/smoke-release-flow.py" 2>&1 \
    | tee "${LOG_DIR}/smoke-shared.log"

ANDROID_SERIAL="$SERIAL" "${SCRIPT_DIR}/verify-release-apk.sh" \
    --apk "$APK" --serial "$SERIAL" --require-signed > "${LOG_DIR}/installed-artifact.log"
printf '%s\n' "Protected Android release gate passed: ${APK} on ${SERIAL}"
