#!/bin/sh
# Adds openherdr-session.sh to Claude Code's hooks. Safe to run again.
set -eu
command -v jq >/dev/null || { echo "jq is missing. Run: sudo dnf install jq" >&2; exit 1; }
dir=${CLAUDE_CONFIG_DIR:-$HOME/.claude}
settings=$dir/settings.json
hook=$dir/hooks/openherdr-session.sh
mkdir -p "$dir/hooks"
install -m 755 "$(dirname "$0")/openherdr-session.sh" "$hook"
[ -s "$settings" ] || echo '{}' >"$settings"
new=$(jq --arg c "'$hook'" '
  def add(e): .hooks[e] = ([.hooks[e][]? | select(any(.hooks[]?; .command == $c) | not)]
    + [{hooks: [{type: "command", command: $c, timeout: 5}]}]);
  add("SessionStart") | add("SessionEnd")' "$settings")
[ -e "$settings.before-openherdr" ] || cp -p "$settings" "$settings.before-openherdr"
printf '%s\n' "$new" >"$settings"
echo "Installed. Restart Claude in each Herdr terminal."
