# Herdr desktop

A person whose computer runs Herdr desktop as well as the herdr TUI sees both on one board. Desktop terminals are marked
"Desktop", open as plain text, and accept commands. New ones appear on the desktop when its window is open.

## Sub-features

- `desktop-board` lists desktop spaces beside the TUI's workspaces.
- `desktop-run` runs a command in a desktop terminal.
- `desktop-create` starts a shell in a desktop space, or a new space.
- `desktop-close` ends a terminal after a confirmation.
- `desktop-offline` keeps the rest of the board working when herdr-core stops.

## How to get to it (user POV)

- Scroll down the board to the spaces marked "Desktop".
- New space: the plus button at the top, then **Desktop** under "Open in".
- New shell: the three dots beside a tab of a desktop space, then **New shell**.

## Driving it with drive

Preconditions:

- The board from the baseline is on screen.

- **Board.** `drive reveal desk-shell`. The space `desk` is marked "Desktop".
- **Run.** `drive tap desk-shell`, `drive tap "Run a command"`, `drive type "echo hi > desk.txt; cat desk.txt"`, `drive tap Send`.
  `drive core read t1` shows the output, and `drive sh "cat demo/desk.txt"` prints "hi".
- **Create.** `drive reveal "Tab Shell actions"`, tap it, `drive tap "New shell"`, `drive tap Create`. The new shell opens, and
  `drive core ls` lists a second terminal.
- **Close.** In the new shell, `drive tap "Pane actions"`, `drive tap "Close pane…"`, `drive tap Close`. `drive core ls` lists one.
- **Offline.** `drive core server stop`. "Part of this server could not be read"
  appears, `desk` goes and `demo` stays. Run `drive start` to get them back.
- **Proof.** Shots of the board and the terminal, and `drive core ls` before and after.

## Gotchas

- The fixture runs herdr-core without the desktop window. Adoption of a new terminal into a space needs the window:
  `scripts/run-it.sh --isolated --desktop` checks that.
- Colours, renaming and splits belong to the TUI. Their absence here is not a bug.
