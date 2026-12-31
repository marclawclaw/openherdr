#!/usr/bin/env python3
"""A scripted agent that looks like Claude Code to herdr and OpenHerdr. It never calls a model.

Usage, inside a pane of the fixture's herdr TUI: stand-in-claude.py HERDR_SESSION SESSION_ID

It writes a Claude session file, draws its screen the way herdr recognises Claude's state, and reads the keyboard:
  a prompt with the word "approve"  -> asks for permission: Enter runs the command, Esc denies it
  a prompt with the word "choose"   -> asks a three-option question
  a prompt with the word "code"     -> replies with code blocks of two lines, one line and three lines
  any other prompt                  -> works for a few seconds, then replies
"""
import json
import os
import re
import select
import subprocess
import sys
import termios
import time
import tty
import uuid
from datetime import datetime, timezone
from pathlib import Path

HERDR, SESSION = sys.argv[1:3]
PANE = os.environ["HERDR_PANE_ID"]
CWD = os.getcwd()
FILE = Path.home() / ".claude/projects" / re.sub(r"[^A-Za-z0-9]", "-", CWD) / f"{SESSION}.jsonl"
WORK_SECONDS = 4
CODE = """Here is the build script:

```bash
OPENHERDR_KEYSTORE_PROPERTIES=/none ./gradlew :app:assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

One line:

```
git status
```

And a plain block:

```
first line

third line
```

Run it from the repository root."""


RULE = "─" * 40
history = ["Stand-in for Claude Code (no model behind it)"]


def draw(title, *below):
    """Redraws everything, as Claude does, so an answered prompt leaves the screen. `herdr agent explain` shows the match."""
    lines = "\n\n".join(history).split("\n") + ["", RULE, *below]
    os.write(1, f"\x1b]2;{title} demo\x07\x1b[2J\x1b[3J\x1b[H{chr(10).join(lines)}".replace("\n", "\r\n").encode())


def draw_working():
    draw("\u2802", "❯ ", RULE)


def record(kind, content):
    line = {"type": kind, "isSidechain": False, "message": {"role": kind, "content": content}, "uuid": str(uuid.uuid4()),
            "sessionId": SESSION, "cwd": CWD, "timestamp": datetime.now(timezone.utc).isoformat()}
    if kind == "user" and isinstance(content, str):
        line["origin"] = {"kind": "human"}
    with FILE.open("a") as f:
        f.write(json.dumps(line) + "\n")


def say(text):
    record("assistant", [{"type": "text", "text": text}])
    history.append(f"● {text}")


def use_tool(name, arguments):
    call = f"toolu_{uuid.uuid4().hex}"
    record("assistant", [{"type": "tool_use", "id": call, "name": name, "input": arguments}])
    return call


def tool_result(call, text, failed=False):
    record("user", [{"type": "tool_result", "tool_use_id": call, "content": text, "is_error": failed}])


def key(unread=bytearray()):
    """One key press: a character, or an escape sequence as a whole. Several can arrive in one read."""
    if not unread:
        unread += os.read(0, 4096)
    if unread == b"\x1b" and select.select([0], [], [], 0.05)[0]:
        unread += os.read(0, 4096)
    press = re.match(rb"\x1b\[[0-9;]*[A-Za-z~]|[\x00-\xff]", unread)[0]
    del unread[:len(press)]
    return press


def read_prompt():
    text = b""
    while True:
        draw("\u2733", f"❯ {text.decode(errors='ignore')}", RULE)
        k = key()
        if k == b"\r":
            if text.strip():
                return text.decode(errors="replace").strip()
        elif k in (b"\x03", b"\x04"):
            raise SystemExit
        elif k == b"\x7f":
            text = text[:-1]
        elif not k.startswith(b"\x1b"):
            text += k


def ask_permission():
    call = use_tool("Bash", {"command": "touch approved.txt", "description": "Create approved.txt"})
    draw("\u2733", " Bash command", "", "   touch approved.txt", "", " Do you want to proceed?", " ❯ 1. Yes", "   2. No", "",
         " Esc to cancel · Tab to amend")
    while (k := key()) not in (b"\r", b"\x1b"):
        pass
    draw_working()
    if k == b"\r":
        Path("approved.txt").touch()
        tool_result(call, "")
        say("Created approved.txt.")
    else:
        tool_result(call, "The user denied this command.", failed=True)
        say("I did not run the command.")


def ask_question():
    options = ["Red", "Green", "Blue"]
    question = "Which colour should the button have?"
    call = use_tool("AskUserQuestion", {"questions": [{
        "question": question, "header": "Colour", "multiSelect": False,
        "options": [{"label": o, "description": f"Make it {o.lower()}"} for o in options]}]})
    chosen = 0
    while True:
        rows = [f"{'❯' if i == chosen else ' '} {i + 1}. {o}" for i, o in enumerate(options)]
        draw("\u2733", question, "", *rows, "", "Enter to select · ↑/↓ to navigate · Esc to cancel")
        k = key()
        if k == b"\r":
            break
        chosen = {b"\x1b[A": max(chosen - 1, 0), b"\x1b[B": min(chosen + 1, 2)}.get(k, chosen)
    draw_working()
    tool_result(call, f'User has answered your questions: "{question}"="{options[chosen]}".')
    say(f"The button is now {options[chosen].lower()}.")


def main():
    FILE.parent.mkdir(parents=True, exist_ok=True)
    record("user", "Is the login page ready?")
    history.append("❯ Is the login page ready?")
    say("Yes. The login page is ready for review.")
    # What herdr's Claude integration sends when a session starts. herdr takes a session from no other source name.
    subprocess.run(["herdr", "--session", HERDR, "pane", "report-agent-session", PANE, "--source", "herdr:claude",
                    "--agent", "claude", "--agent-session-id", SESSION], stdout=subprocess.DEVNULL, check=True)
    while True:
        prompt = read_prompt()
        record("user", prompt)
        history.append(f"❯ {prompt}")
        draw_working()
        time.sleep(WORK_SECONDS)
        if "approve" in prompt.lower():
            ask_permission()
        elif "choose" in prompt.lower():
            ask_question()
        elif "code" in prompt.lower():
            say(CODE)
        else:
            say(f"Finished: {prompt}")


saved = termios.tcgetattr(0)
try:
    tty.setraw(0)
    main()
finally:
    termios.tcsetattr(0, termios.TCSADRAIN, saved)
