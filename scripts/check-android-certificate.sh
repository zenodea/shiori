#!/usr/bin/env bash
# Fails unless the APK has one signer and, when EXPECTED is not empty, its certificate has that SHA-256 fingerprint.
# Usage: EXPECTED=ab12… check-android-certificate.sh <apksigner> <apk>
set -euo pipefail
hex() { tr -d ': \t\r\n' | tr 'A-F' 'a-f'; }
found="$("$1" verify --print-certs "$2" | sed -n 's/.*certificate SHA-256 digest: //p' | sort -u)"
found="$(printf '%s' "$found" | tr '\n' ' ' | sed 's/ $//')"
[[ "$found" =~ ^[0-9a-f]{64}$ ]] || { echo "Expected one signing certificate, found: ${found:-none}"; exit 1; }
expected="$(printf '%s' "${EXPECTED:-}" | hex)"
if [[ -z "$expected" ]]; then
  echo "::warning::No expected certificate is set, so it was not compared. This one is $found"
elif [[ "$found" != "$expected" ]]; then
  echo "::error::The APK is signed with another certificate: $found instead of $expected"
  exit 1
else
  echo "Signed with the expected certificate $found"
fi
