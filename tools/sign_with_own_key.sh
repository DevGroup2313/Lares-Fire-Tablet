#!/bin/bash
# LARES  |  Copyright (c) 2026 Yannie D. Forest. All rights reserved.
# NO LICENCE IS GRANTED. See LICENCE.txt.
#
# Signs the app with the owner's own key (from 0.12). The key is made by the
# owner, on the owner's own computer, and reaches the cloud build only as two
# of this repository's secrets; SIGNING.md has the steps. The key is written to
# a file only while the app is signed, and is never printed.
#   LARES_ANDROID_KEYSTORE   the key file, as text (base64)
#   LARES_ANDROID_PASSWORD   the key file's password
#   tools/sign_with_own_key.sh <app.apk>
set -euo pipefail
APK="$1"
[ -f "$APK" ] || { echo "::error::there is no app to sign"; exit 1; }
[ -n "${LARES_ANDROID_KEYSTORE:-}" ] && [ -n "${LARES_ANDROID_PASSWORD:-}" ] \
  || { echo "::error::the owner's key needs both of its secrets: LARES_ANDROID_KEYSTORE and LARES_ANDROID_PASSWORD"; exit 1; }
SIGNER="${APKSIGNER:-}"
if [ -z "$SIGNER" ]; then SIGNER="$(ls -d "${ANDROID_HOME:?}"/build-tools/*/apksigner | sort -V | tail -1)"; fi
umask 077
DIR="$(mktemp -d)"
trap 'rm -rf "$DIR"' EXIT
printf '%s' "$LARES_ANDROID_KEYSTORE" | tr -d ' \r\n' | base64 -d > "$DIR/own.keystore" 2>/dev/null \
  || { echo "::error::LARES_ANDROID_KEYSTORE is not the key file as base64 text"; exit 1; }
unset LARES_ANDROID_KEYSTORE
"$SIGNER" sign --ks "$DIR/own.keystore" --ks-key-alias lares --ks-pass env:LARES_ANDROID_PASSWORD --out "$DIR/signed.apk" "$APK" \
  || { echo "::error::the app could not be signed with the owner's key (is the password right, and is the key named lares?)"; exit 1; }
"$SIGNER" verify "$DIR/signed.apk"
cp "$DIR/signed.apk" "$APK"
echo "Signed with the owner's own key."
