# Herdr desktop

A person whose computer runs Herdr desktop as well as the herdr TUI sees both on one board. Desktop terminals are marked
"Desktop" and open as live terminals, in colour and at the phone's size, that take typing and taps. New ones appear on
the desktop when its window is open.

## Sub-features

- `desktop-board` lists desktop spaces beside the TUI's workspaces.
- `desktop-type` types straight into a desktop terminal, from the phone's keyboard and the key row.
- `desktop-tap` clicks what a program draws, such as a button.
- `desktop-run` sends a whole line from the text field.
- `desktop-select` copies text from a terminal.
- `desktop-size` shares a terminal with the computer, whose window has another size.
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
- **Type.** `drive tap desk-shell`, `drive tap "Show keyboard"`, `drive type --live "ls --color=always /"`, `drive tap Enter`.
  The colours show. The emulator image has no keyboard to show, so its keys arrive as those of a hardware keyboard.
- **Tap.** `drive core run --bg --no-parent --name htop htop`, open `htop` from the board and `drive tap-at` a row: htop
  selects it. A drag scrolls its list. Buttons that a program draws with a background have a label: `drive tap "q Quit"`.
- **Keyboard.** It opens only from **Show keyboard**, or a tap in a program that does not take the mouse. Open `htop`, press
  home, and open the app again from its icon: the keyboard stays closed, also after a tap at once. To see this the emulator
  needs a keyboard app, and `adb shell settings put secure show_ime_with_hard_keyboard 1`.
- **Select.** Hold a finger on the text, or `drive tap "Pane actions"` and `drive tap "Select text"`. Then **Copy all**, **Done**.
- **Copy.** `drive type --live "printf '\033]52;c;aGVsbG8=\007'"` and Enter put "hello" on the phone's clipboard. Paste it
  in the text field: `drive tap "Show text field"`, `drive tap "Run a command"`, `adb shell input keyevent 279`.
- **Size.** `stty size` typed on the phone prints the phone's size. After the phone leaves the terminal, or while the computer
  types in it, it prints the computer's, and the phone offers **Use it here**.
- **Run.** `drive tap desk-shell`, `drive tap "Show text field"`, `drive tap "Run a command"`, `drive type "echo hi > desk.txt; cat desk.txt"`, `drive tap Send`.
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
- Renaming and splits belong to the TUI. Their absence here is not a bug.
