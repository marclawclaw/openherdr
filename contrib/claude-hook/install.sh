#!/bin/sh
# Adds openherdr-session.sh to Claude Code's hooks. Safe to run again.
# Run from a checkout it installs the copy beside it. Piped from curl it downloads that file.
set -eu
url=https://raw.githubusercontent.com/marclawclaw/openherdr/main/contrib/claude-hook/openherdr-session.sh

# A function, so a download that is cut short runs nothing.
main() {
    command -v jq >/dev/null || { echo "jq is missing. Run: sudo dnf install jq" >&2; exit 1; }
    dir=${CLAUDE_CONFIG_DIR:-$HOME/.claude}
    settings=$dir/settings.json
    hook=$dir/hooks/openherdr-session.sh
    mkdir -p "$dir/hooks"
    case $0 in
    *install.sh) install -m 755 "$(dirname "$0")/openherdr-session.sh" "$hook" ;;
    *)
        tmp=$(mktemp)
        trap 'rm -f "$tmp"' EXIT
        curl -fsSL "$url" -o "$tmp"
        install -m 755 "$tmp" "$hook"
        ;;
    esac
    [ -s "$settings" ] || echo '{}' >"$settings"
    new=$(jq --arg c "'$hook'" '
      def add(e): .hooks[e] = ([.hooks[e][]? | select(any(.hooks[]?; .command == $c) | not)]
        + [{hooks: [{type: "command", command: $c, timeout: 5}]}]);
      add("SessionStart") | add("SessionEnd")' "$settings")
    [ -e "$settings.before-openherdr" ] || cp -p "$settings" "$settings.before-openherdr"
    printf '%s\n' "$new" >"$settings"
    echo "Installed. Restart Claude in each Herdr terminal."
}

main
