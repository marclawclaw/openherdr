# OpenHerdr verification map

One file per feature: what a user can do, every way to reach it, how to drive it, and what proves it. Read this index,
then the file for the feature you changed.

## Baseline

Every recipe starts here unless its preconditions say otherwise:

```
drive start && drive doctor && drive connect
```

The fixture then holds:

| Where | What |
|---|---|
| Terminal, workspace `demo`, tab 1 | pane `claude`: the stand-in for Claude Code, idle, one exchange in its chat |
| Terminal, workspace `demo`, tab 1 | pane `shell`: a plain `sh` in `~/demo` |
| Desktop, workspace `desk`, tab `Shell` | one plain `sh` in `~/demo` |

## Conventions

- `drive` stands for `.claude/skills/verify-openherdr/drive.py`.
- Labels are what the screen shows, or what a screen reader says for an icon. `drive screen` lists them.
- Check the result twice: on the phone's screen, and in the fixture with `drive herdr`, `drive core` or `drive sh`.
- Report a path you could not reach with the command and its error. Never report it as verified through another path.

## Features

- [Connect to a server](./connect.md): device key, server form, host key trust, disconnect, a refused sign-in.
- [Chat with an agent](./chat.md): read, send, answer a permission prompt or a question, notifications.
- [Workspaces](./workspaces.md): the board, and creating, renaming and closing workspaces, tabs and panes.
- [Terminal view](./terminal.md): read a pane, run a command, send keys, interrupt.
- [Shortcut buttons](./shortcuts.md): choose the keys, texts and commands in the row above the message field.
- [Herdr desktop](./desktop.md): the same for terminals of herdr-core.
- [Voice model](./voice.md): download and install the speech model, and turn a recording into text.

Speaking into the microphone is not mapped, because the emulator starts without audio. Attachments are not mapped
either: the emulator image may have no photo or file picker.

## Adding a feature

Copy the shape of a file here: a title, a paragraph from the user's side, then the four sections `Sub-features`, `How to
get to it (user POV)`, `Driving it with drive` and `Gotchas`. Run every command once before you write it down.
