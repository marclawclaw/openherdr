#!/bin/sh
# Runs the installer and the hook against a stand-in herdr-core in a temporary home.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
HOME=$(mktemp -d); export HOME
trap 'rm -rf "$HOME"' EXIT
unset CLAUDE_CONFIG_DIR HC_TERMINAL_SOCKET
mkdir -p "$HOME/.local/bin" "$HOME/.claude"
printf '#!/bin/sh\necho "$*" >>"$HOME/calls"\n' >"$HOME/.local/bin/herdr-core"
chmod +x "$HOME/.local/bin/herdr-core"

run() { # terminal, entrypoint, hook input
    : >"$HOME/calls"
    printf '%s' "$3" | HC_TERMINAL_ID=$1 CLAUDE_CODE_ENTRYPOINT=$2 sh "$here/openherdr-session.sh" >"$HOME/out"
    [ ! -s "$HOME/out" ] || { echo "FAIL: the hook printed output"; exit 1; }
}
is() { [ "$2" = "$3" ] || { printf 'FAIL: %s\n  want: %s\n  got:  %s\n' "$1" "$2" "$3"; exit 1; }; echo "ok: $1"; }

start='{"hook_event_name":"SessionStart","transcript_path":"/home/me/a b.jsonl"}'
run t1 cli "$start"
is 'start labels the terminal' 'label t1 openherdr.session.kind=claude openherdr.session.value=/home/me/a b.jsonl' "$(cat "$HOME/calls")"
run t1 cli '{"hook_event_name":"SessionEnd","reason":"prompt_input_exit"}'
is 'exit clears the labels' 'label t1 openherdr.session.kind= openherdr.session.value=' "$(cat "$HOME/calls")"
run t1 cli '{"hook_event_name":"SessionEnd","reason":"clear"}'
is '/clear leaves the labels to the next session' '' "$(cat "$HOME/calls")"
run t1 sdk-cli "$start"
is 'claude -p is ignored' '' "$(cat "$HOME/calls")"
run '' cli "$start"
is 'nothing happens outside Herdr desktop' '' "$(cat "$HOME/calls")"

echo '{"model":"opus","hooks":{"SessionStart":[{"hooks":[{"type":"command","command":"mine"}]}]}}' >"$HOME/.claude/settings.json"
sh "$here/install.sh" >/dev/null
sh "$here/install.sh" >/dev/null
is 'installing twice adds one entry and keeps other settings' 'opus 2 1 mine' \
    "$(jq -r '"\(.model) \(.hooks.SessionStart|length) \(.hooks.SessionEnd|length) \(.hooks.SessionStart[0].hooks[0].command)"' "$HOME/.claude/settings.json")"
is 'the first settings are kept' 1 "$(jq '.hooks.SessionStart | length' "$HOME/.claude/settings.json.before-openherdr")"
