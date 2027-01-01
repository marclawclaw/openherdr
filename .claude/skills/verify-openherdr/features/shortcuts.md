# Shortcut buttons

A person chooses which buttons stand in the row above the message field, and in which order. A button is a key, or a whole
text or command. One row serves every server.

## Sub-features

- `shortcuts-add` adds a named key, or a typed letter, digit or symbol, with or without Ctrl, Alt or Shift.
- `shortcuts-text` adds or edits a text or command, sent at once or put in the message field to be finished.
- `shortcuts-arrange` moves and removes a button.
- `shortcuts-restore` brings the default row back after a confirmation.
- `shortcuts-use` sends the chosen key or text from the terminal view or the chat.

## How to get to it (user POV)

- **Settings** tab > **Shortcut buttons**.
- The row itself: any terminal view, or **Show keys** in a chat.

## Driving it with drive

Preconditions:

- The board from the baseline is on screen.

- **Open.** `drive tap Settings`, `drive tap "Shortcut buttons"`.
- **Add.** `drive tap Ctrl`, `drive tap "Letter, digit or symbol"`, `drive type r`, `drive tap Add`. The field says
  "Ctrl+R is in your buttons." and Ctrl+R is the last of **Your buttons**, selected.
- **Add a command.** `drive tap "Add text or command"`, `drive fill "Text or command=git status"`, `drive tap Save`. It is
  the last of **Your buttons**, selected, with **Edit** beside the other actions.
- **Add a text to finish.** The same with `drive fill "Text or command=git commit -m " "Name (optional)=Commit"` and
  `drive tap "Send right away"` before **Save**. The button reads "Commit…".
- **Edit.** `drive tap Edit` opens the same form, filled in. The button keeps its place. With the same text, name and
  switch as another button the form says "You already have this button." and **Save** is disabled.
- **Arrange.** `drive tap "Move left"` puts it before Ctrl+C. `drive tap y`, then `drive tap Remove`: y is gone.
- **Refuse.** `drive tap None`, then type `!` in the field. It says "This cannot be added." and **Add** is disabled.
- **Use.** Go back twice, open `shell`, and run `cat -v` from the phone. Tap the new button. The pane shows `^R`.
- **Use a text.** In `shell`, swipe the row left and tap `git status`: the pane shows the command and its output, and a
  draft in the message field stays. Tap `Commit…`: the field holds `git commit -m ` with the cursor behind it, and the pane
  is unchanged. `drive type "'try'"` continues it. In `claude`, tap **Show keys** first.
- **Kept.** `drive sh` cannot see the phone. End the app with `adb shell am force-stop`, then `drive open`: the row is the same.
- **Restore.** `drive swipe F6 up`, `drive tap "Restore default"`, `drive tap Restore`. The row is Enter to Ctrl+C again, and the button is
  disabled.
- **Proof.** A shot of the edited row in Settings and in the terminal view, and the pane text from `drive herdr pane read`.

## Gotchas

- `drive reveal "Restore default"` does not find it: the button never leaves the lowest part of the screen. Swipe instead.
- Two controls can share a label, such as Tab in the row and Tab among the keys to add. `--nth 0` is the one in the row.
