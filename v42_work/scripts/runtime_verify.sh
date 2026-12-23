#!/usr/bin/env bash
set -euo pipefail

# APK Forge Pro V36 — host-side runtime verification.
# Safety: this script will not touch a device unless the caller explicitly sets
# APK_FORGE_ALLOW_DEVICE_TEST=1.

if [[ "${APK_FORGE_ALLOW_DEVICE_TEST:-0}" != "1" ]]; then
  echo "ERROR: Device testing is disabled by default."
  echo "Set APK_FORGE_ALLOW_DEVICE_TEST=1 to explicitly allow install/launch on the selected device."
  exit 2
fi

APK="${1:-}"
SERIAL="${ANDROID_SERIAL:-}"
TIMEOUT="${APK_FORGE_RUNTIME_TIMEOUT:-12}"
ADB="${ADB:-adb}"
OUT_DIR="${APK_FORGE_RUNTIME_OUT_DIR:-$(dirname "$APK")}" 

if [[ -z "$APK" || ! -f "$APK" ]]; then
  echo "Usage: APK_FORGE_ALLOW_DEVICE_TEST=1 $0 <apk>"
  exit 2
fi

if ! command -v "$ADB" >/dev/null 2>&1; then
  echo "ERROR: adb was not found in PATH."
  exit 3
fi

if ! command -v aapt >/dev/null 2>&1 && ! command -v apkanalyzer >/dev/null 2>&1; then
  echo "ERROR: neither aapt nor apkanalyzer is available to identify the APK package."
  exit 3
fi

adb_args=()
if [[ -n "$SERIAL" ]]; then adb_args+=("-s" "$SERIAL"); fi
adb_cmd=("$ADB" "${adb_args[@]}")

if [[ -z "$SERIAL" ]]; then
  DEVICE_COUNT=$("$ADB" devices | awk 'NR>1 && $2=="device" {count++} END {print count+0}')
  if [[ "$DEVICE_COUNT" -eq 0 ]]; then
    echo "ERROR: no usable Android device/emulator is connected."
    exit 4
  elif [[ "$DEVICE_COUNT" -gt 1 ]]; then
    echo "ERROR: multiple devices detected. Set ANDROID_SERIAL to select one."
    exit 4
  fi
fi
if ! "${adb_cmd[@]}" get-state >/dev/null 2>&1; then
  echo "ERROR: selected Android device/emulator is not ready."
  exit 4
fi

if command -v aapt >/dev/null 2>&1; then
  BADGING="$(aapt dump badging "$APK" 2>/dev/null || true)"
  PACKAGE="$(printf '%s\n' "$BADGING" | sed -n "s/^package: name='\([^']*\)'.*/\1/p" | head -n1)"
  ACTIVITY="$(printf '%s\n' "$BADGING" | sed -n "s/^launchable-activity: name='\([^']*\)'.*/\1/p" | head -n1)"
else
  PACKAGE="$(apkanalyzer manifest application-id "$APK" 2>/dev/null | head -n1 | tr -d '\r')"
  ACTIVITY=""
fi

if [[ -z "$PACKAGE" ]]; then
  echo "ERROR: could not determine APK package name."
  exit 5
fi

if [[ -z "$ACTIVITY" ]]; then
  ACTIVITY=""
fi

STAMP="$(date +%Y%m%d_%H%M%S)"
SAFE_PACKAGE="$(printf '%s' "$PACKAGE" | tr -c 'A-Za-z0-9._-' '_')"
REPORT="$OUT_DIR/runtime_verification_${SAFE_PACKAGE}_${STAMP}.txt"
mkdir -p "$OUT_DIR"

status="FAIL"
install_status="FAIL"
launch_status="FAIL"
process_status="UNKNOWN"
crash_status="UNKNOWN"

log() { printf '%s\n' "$*"; }

{
  echo "APK FORGE PRO — RUNTIME VERIFICATION"
  echo "TIMESTAMP=$STAMP"
  echo "APK=$(cd "$(dirname "$APK")" && pwd)/$(basename "$APK")"
  echo "SERIAL=${SERIAL:-default}"
  echo "PACKAGE=$PACKAGE"
  echo "ACTIVITY=${ACTIVITY:-AUTO}"
  echo "TIMEOUT_SECONDS=$TIMEOUT"
  echo
} > "$REPORT"

log "[1/5] Installing APK: $PACKAGE"
if "${adb_cmd[@]}" install -r "$APK" >>"$REPORT" 2>&1; then
  install_status="PASS"
  log "PASS install"
else
  log "FAIL install — see $REPORT"
  echo "STATUS=FAIL" >> "$REPORT"
  exit 10
fi

echo "INSTALL=PASS" >> "$REPORT"
"${adb_cmd[@]}" shell am force-stop "$PACKAGE" >/dev/null 2>&1 || true

if [[ -z "$ACTIVITY" ]]; then
  RESOLVED="$("${adb_cmd[@]}" shell cmd package resolve-activity --brief "$PACKAGE" 2>/dev/null | tr -d '\r' | tail -n1 || true)"
  if [[ "$RESOLVED" == */* ]]; then
    ACTIVITY="${RESOLVED#*/}"
  fi
fi

echo "RESOLVED_ACTIVITY=${ACTIVITY:-NONE}" >> "$REPORT"

"${adb_cmd[@]}" logcat -c >/dev/null 2>&1 || true

log "[2/5] Launching application"
if [[ -n "$ACTIVITY" ]]; then
  if "${adb_cmd[@]}" shell am start -W -n "$PACKAGE/$ACTIVITY" >>"$REPORT" 2>&1; then
    launch_status="PASS"
  fi
else
  if "${adb_cmd[@]}" shell monkey -p "$PACKAGE" -c android.intent.category.LAUNCHER 1 >>"$REPORT" 2>&1; then
    launch_status="PASS"
  fi
fi

if [[ "$launch_status" != "PASS" ]]; then
  log "FAIL launch — see $REPORT"
  echo "LAUNCH=FAIL" >> "$REPORT"
  echo "STATUS=FAIL" >> "$REPORT"
  exit 11
fi

echo "LAUNCH=PASS" >> "$REPORT"

log "[3/5] Waiting ${TIMEOUT}s for runtime stabilization"
sleep "$TIMEOUT"

PID="$("${adb_cmd[@]}" shell pidof "$PACKAGE" 2>/dev/null | tr -d '\r' | awk '{print $1}')"
if [[ -n "$PID" ]]; then
  process_status="PASS"
  echo "PID=$PID" >> "$REPORT"
  echo "PROCESS=PASS" >> "$REPORT"
else
  process_status="FAIL"
  echo "PID=" >> "$REPORT"
  echo "PROCESS=FAIL" >> "$REPORT"
fi

log "[4/5] Scanning logcat for fatal runtime errors"
LOGTMP="$(mktemp)"
trap 'rm -f "$LOGTMP"' EXIT
"${adb_cmd[@]}" logcat -d -v brief > "$LOGTMP" 2>/dev/null || true

APPLOGTMP="$(mktemp)"
trap 'rm -f "$LOGTMP" "$APPLOGTMP"' EXIT
grep -E "($PACKAGE|AndroidRuntime|ActivityTaskManager)" "$LOGTMP" > "$APPLOGTMP" || true
if grep -Eiq 'FATAL EXCEPTION|AndroidRuntime.*FATAL|ANR in |Application Not Responding' "$APPLOGTMP"; then
  crash_status="FAIL"
  echo "RUNTIME_CRASH=FAIL" >> "$REPORT"
  {
    echo "--- APP-SCOPED FATAL LOG EXCERPT ---"
    grep -Ei -A8 -B3 'FATAL EXCEPTION|AndroidRuntime.*FATAL|ANR in |Application Not Responding' "$APPLOGTMP" | head -n 120
    echo "--- END APP-SCOPED FATAL LOG EXCERPT ---"
  } >> "$REPORT"
else
  crash_status="PASS"
  echo "RUNTIME_CRASH=PASS" >> "$REPORT"
fi

log "[5/5] Producing final runtime verdict"
if [[ "$install_status" == "PASS" && "$launch_status" == "PASS" && "$process_status" == "PASS" && "$crash_status" == "PASS" ]]; then
  status="PASS"
else
  status="FAIL"
fi

if command -v sha256sum >/dev/null 2>&1; then
  echo "APK_SHA256=$(sha256sum "$APK" | awk '{print $1}')" >> "$REPORT"
elif command -v shasum >/dev/null 2>&1; then
  echo "APK_SHA256=$(shasum -a 256 "$APK" | awk '{print $1}')" >> "$REPORT"
fi

echo "DEVICE_MODEL=$("${adb_cmd[@]}" shell getprop ro.product.model 2>/dev/null | tr -d "\r")" >> "$REPORT"
echo "ANDROID_VERSION=$("${adb_cmd[@]}" shell getprop ro.build.version.release 2>/dev/null | tr -d "\r")" >> "$REPORT"
echo "STATUS=$status" >> "$REPORT"
echo "REPORT=$REPORT" >> "$REPORT"

if [[ "$status" == "PASS" ]]; then
  log "RUNTIME VERIFIED: PASS"
  log "Evidence: $REPORT"
  exit 0
else
  log "RUNTIME VERIFIED: FAIL"
  log "Evidence: $REPORT"
  exit 12
fi
