# Terminal view

A person opens a plain shell, or switches an agent from its chat to its terminal, reads the output with its colours, runs
a command, and presses keys that a phone keyboard lacks.

## Sub-features

- `terminal-read` shows the pane's output and follows it.
- `terminal-run` sends a command and Enter.
- `terminal-keys` sends keys from the row above the field.
- `terminal-interrupt` sends Ctrl+C after a confirmation.
- `terminal-hidden` hides what the person types when the pane asks for a password.
- `terminal-hide-toggle` hides and shows the text in the field without clearing it.

## How to get to it (user POV)

- Tap a plain shell on the board.
- Open an agent and tap **Terminal** at the top.
- Tap **Other answer in terminal** on a question in the chat.

## Driving it with drive

Preconditions:

- The board from the baseline is on screen.

- **Read.** `drive tap shell`. The view shows the shell's prompt.
- **Run.** `drive tap "Run a command"`, `drive type "echo hi from phone > note.txt; cat note.txt"`, `drive tap Send`. The view
  shows "hi from phone", and `drive sh "cat demo/note.txt"` prints it.
- **Output from the computer.** `drive herdr pane run w1:p2 "echo hi from the computer"`. The text appears within seconds.
- **Interrupt.** Run `sleep 600` from the phone. Ctrl+C is the last key of the row: `drive swipe 2 left` and
  `drive swipe Tab left` bring it in, and `drive screen` shows how far you are. Then `drive tap "Ctrl+C"` and
  `drive tap Interrupt`. The prompt returns, and `drive herdr pane process-info --pane w1:p2` shows no `sleep`.
- **Hidden text.** `drive herdr pane run w1:p2 "printf 'Password: '; stty -echo; read p; stty echo; echo; echo got \${#p}"`.
  The field turns to "Hidden text, such as a password". Tap it, `drive type hunter2`: it shows seven dots. After
  `drive tap Send` the pane prints "got 7" and the field returns to "Run a command".
- **Hide and show.** `drive tap "Run a command"`, `drive type "echo kept"`, `drive tap "Hide text"`: nine dots. `drive tap
  "Stop hiding text"`: the command is back. Hide it again, type more, and show it: all of the text is there. `drive tap
  Send` runs it, and the field is empty after.
- **Proof.** A shot of the output, and the same text from `drive herdr pane read w1:p2`.

## Gotchas

- `drive wait` finds the text of the command as well as its output. Wait for text that only the output has.
