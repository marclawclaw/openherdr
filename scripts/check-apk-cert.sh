#!/usr/bin/env sh
# Fails unless the APK has exactly one signer and its certificate SHA-256 is the one the README publishes.
# Usage: scripts/check-apk-cert.sh <apk>   (needs ANDROID_HOME with build-tools 37.0.0)
set -eu
README="$(dirname "$0")/../README.md"
CERTS=$("$ANDROID_HOME/build-tools/37.0.0/apksigner" verify --print-certs "$1")
DIGEST=$(printf '%s\n' "$CERTS" | sed -n 's/.*certificate SHA-256 digest: //p' | sort -u)
if ! printf '%s' "$DIGEST" | grep -Eqx '[0-9a-f]{64}' || [ "$(printf '%s\n' "$DIGEST" | wc -l)" -ne 1 ]; then
  echo "expected one signing certificate, got: $DIGEST" >&2
  exit 1
fi
HASH=$(printf '%s' "$DIGEST" | tr 'a-f' 'A-F' | sed 's/../&:/g; s/:$//')
if ! grep -Fqx "$HASH" "$README"; then
  echo "certificate $HASH is not the one in README.md" >&2
  exit 1
fi
echo "signed with $HASH, as published in README.md"
