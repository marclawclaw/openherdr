# Shortcut buttons

A person chooses which keys stand in the row above the message field, and in which order. One row serves every server.

## Sub-features

- `shortcuts-add` adds a named key, or a typed letter, digit or symbol, with or without Ctrl, Alt or Shift.
- `shortcuts-arrange` moves and removes a button.
- `shortcuts-restore` brings the default row back after a confirmation.
- `shortcuts-use` sends the chosen key from the terminal view or the chat.

## How to get to it (user POV)

- **Settings** tab > **Shortcut buttons**.
- The row itself: any terminal view, or **Show keys** in a chat.

## Driving it with drive

Preconditions:

- The board from the baseline is on screen.

- **Open.** `drive tap Settings`, `drive tap "Shortcut buttons"`.
- **Add.** `drive tap Ctrl`, `drive tap "Letter, digit or symbol"`, `drive type r`, `drive tap Add`. The field says
  "Ctrl+R is in your buttons." and Ctrl+R is the last of **Your buttons**, selected.
- **Arrange.** `drive tap "Move left"` puts it before Ctrl+C. `drive tap y`, then `drive tap Remove`: y is gone.
- **Refuse.** `drive tap None`, then type `!` in the field. It says "This cannot be added." and **Add** is disabled.
- **Use.** Go back twice, open `shell`, and run `cat -v` from the phone. Tap the new button. The pane shows `^R`.
- **Kept.** `drive sh` cannot see the phone. End the app with `adb shell am force-stop`, then `drive open`: the row is the same.
- **Restore.** `drive swipe F6 up`, `drive tap "Restore default"`, `drive tap Restore`. The row is Enter to Ctrl+C again, and the button is
  disabled.
- **Proof.** A shot of the edited row in Settings and in the terminal view, and the pane text from `drive herdr pane read`.

## Gotchas

- `drive reveal "Restore default"` does not find it: the button never leaves the lowest part of the screen. Swipe instead.
- Two controls can share a label, such as Tab in the row and Tab among the keys to add. `--nth 0` is the one in the row.
