#!/usr/bin/env bash
set -euo pipefail

ROOT="${1:-.}"
FAIL=0

check() {
  local label="$1"; shift
  if "$@"; then echo "PASS $label"; else echo "FAIL $label"; FAIL=1; fi
}

# Never ship obvious plaintext provider keys in source/resources.
if grep -RIEq --exclude-dir=.git --exclude='*.zip' '(sk-[A-Za-z0-9_-]{20,}|sk-ant-[A-Za-z0-9_-]{20,}|xai-[A-Za-z0-9_-]{20,})' "$ROOT" 2>/dev/null; then
  echo "FAIL possible plaintext API key pattern detected"; FAIL=1
else
  echo "PASS no obvious plaintext API key pattern"
fi

MANIFEST="$ROOT/app/src/main/AndroidManifest.xml"
if grep -q 'android:usesCleartextTraffic="false"' "$MANIFEST"; then
  echo "PASS cleartext HTTP disabled"
else
  echo "FAIL cleartext HTTP is not explicitly disabled"; FAIL=1
fi

if grep -q 'android:allowBackup="false"' "$MANIFEST"; then
  echo "PASS Android backup disabled"
else
  echo "FAIL Android backup is not disabled"; FAIL=1
fi

if [[ "$FAIL" -eq 0 ]]; then echo "SECURITY PREFLIGHT: PASS"; exit 0; fi
echo "SECURITY PREFLIGHT: FAIL"; exit 1
