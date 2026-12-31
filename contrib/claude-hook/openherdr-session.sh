#!/bin/sh
# Claude Code hook for Herdr desktop: labels the terminal Claude runs in with
# its session file, so OpenHerdr can show that session as a chat.
# Runs on SessionStart and SessionEnd. Does nothing outside Herdr desktop.
[ -n "$HC_TERMINAL_ID" ] || exit 0

# A `claude -p` started inside the session inherits the terminal's ID and must
# not replace the label of the session the terminal is showing.
[ "$CLAUDE_CODE_ENTRYPOINT" = cli ] || exit 0

PATH="$HOME/.local/bin:$PATH"
hc=$(command -v herdr-core || command -v hc) || exit 0
[ -z "$HC_TERMINAL_SOCKET" ] || export HC_SOCKET="$HC_TERMINAL_SOCKET"

input=$(cat)
field() { printf '%s' "$input" | tr -d '\n' | sed -n "s/.*\"$1\" *: *\"\([^\"\\\\]*\)\".*/\1/p"; }

case $(field hook_event_name) in
SessionStart) kind=claude file=$(field transcript_path) ;;
SessionEnd)
    # /clear and /resume start another session straight away; let it relabel.
    case $(field reason) in clear | resume) exit 0 ;; esac
    kind='' file='' ;;
*) exit 0 ;;
esac

# SessionStart output is added to Claude's context, so print nothing.
"$hc" label "$HC_TERMINAL_ID" "openherdr.session.kind=$kind" "openherdr.session.value=$file" >/dev/null 2>&1
exit 0
