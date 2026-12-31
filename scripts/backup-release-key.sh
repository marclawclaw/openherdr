#!/usr/bin/env bash
# Saves the release signing key in Bitwarden as one login item: the keystore password as the password and the
# keystore, base64-encoded, in the notes (attachments need a paid plan). Reads it back to check the copy.
# Usage: scripts/backup-release-key.sh [folder with release.p12 and keystore.properties]
# Needs bw (logged in) and jq. Restore the keystore with:
#   bw get notes "OpenHerdr release signing key" | base64 -d > release.p12
set -euo pipefail
NAME="OpenHerdr release signing key"
DIR="${1:-$HOME/.config/openherdr-release}"
KEYSTORE="$DIR/release.p12"
PROPS="$DIR/keystore.properties"

for tool in bw jq; do
  command -v "$tool" > /dev/null || { echo "$tool is not installed" >&2; exit 1; }
done
for file in "$KEYSTORE" "$PROPS"; do
  [ -s "$file" ] || { echo "$file is missing or empty" >&2; exit 1; }
done

grep -q '^storePassword=.' "$PROPS" || { echo "no storePassword in $PROPS" >&2; exit 1; }

case "$(bw status | jq -r .status)" in
  unauthenticated) echo "run 'bw login' first" >&2; exit 1 ;;
  locked) BW_SESSION=$(bw unlock --raw); export BW_SESSION ;;
esac
bw sync > /dev/null

EXISTING=$(bw list items --search "$NAME" | jq --arg name "$NAME" '[.[] | select(.name == $name)] | length')
if [ "$EXISTING" -ne 0 ]; then
  echo "Bitwarden already has \"$NAME\"; nothing was changed. Rename or delete it to save again." >&2
  exit 1
fi

# Secrets go through pipes, never through command arguments, which other processes can read.
ID=$(jq -n --arg name "$NAME" \
  --rawfile keystore <(base64 < "$KEYSTORE" | tr -d '\n') \
  --rawfile password <(sed -n 's/^storePassword=//p' "$PROPS" | tr -d '\n') \
  '{type: 1, name: $name, notes: $keystore, favorite: false, fields: [], organizationId: null, folderId: null,
    login: {username: "openherdr", password: $password, uris: [], totp: null}}' \
  | bw encode | bw create item | jq -r .id)

bw sync > /dev/null
SAVED=$(bw get item "$ID")
if ! cmp -s "$KEYSTORE" <(jq -r .notes <<< "$SAVED" | base64 -d) ||
  ! cmp -s <(sed -n 's/^storePassword=//p' "$PROPS") <(jq -r .login.password <<< "$SAVED"); then
  echo "the copy in Bitwarden (item $ID) does not match the key; do not rely on it" >&2
  exit 1
fi
echo "Saved and checked: \"$NAME\" (item $ID)"
