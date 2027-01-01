# Connect to a server

A person installs OpenHerdr and adds their computer as a server. The form first shows the phone's public key, which they
put on the computer. They check its host key once and see their workspaces. Later they connect with one tap, and
disconnect when done.

## Sub-features

- `key-step` shows the phone's public key with `Copy` and `Share` at the top of **Add server**, before the first connection.
- `device-key` shows the same key in Settings, with its fingerprint and protection, and can replace it.
- `server-form` validates and saves a server, and edits or deletes it.
- `trust` shows the host key on the first connection only.
- `sign-in-refused` explains a server that does not accept the key.
- `disconnect` ends the connection from the board.

## How to get to it (user POV)

- Key step: **Add server**, under "1. Let this phone in". **Edit server** does not have it.
- Device key: **Settings** tab > **Device key**. Also **Show device key** on the "Could not sign in" screen.
- New server: **Add server** on the first-run screen, on an empty **Servers** tab, or the plus button there.
- Connect: tap the server on the **Workspaces** or the **Servers** tab.
- Disconnect: the power button at the top of the board, or **Disconnect** in the connection notification.

## Driving it with drive

Preconditions:

- `drive start` has returned and `drive connect` has not run. The app shows "Add your first server".

- **Whole path.** `drive connect` runs `key-step`, `server-form` and `trust` in order, and stops at the first screen
  that differs. It compares the fingerprint in the dialog with the server's own key. The board shows `demo`.
- **One key everywhere.** `drive connect` authorizes the line on **Add server**. After it, run `drive tap Settings`,
  `drive tap "Device key"` and `drive authorize`, which adds the line on screen only if it is new.
  `drive sh "wc -l < ../authorized_keys"` still prints 1. Then `drive tap Back`, `drive tap Servers`,
  `drive tap "Edit Fixture"` and `drive wait "Edit server"`. `drive wait ecdsa-sha2 --gone` passes at once.
- **Sign-in refused.** Connect with no key on the server. After `drive connect`, run `drive tap Disconnect` and
  `drive sh "cp ../authorized_keys ../saved && : > ../authorized_keys"`, then `drive tap Fixture`. "Could not sign in"
  appears with **Show device key** and **Try again**. Restore with `drive sh "cp ../saved ../authorized_keys"`, then
  `drive tap "Try again"`. The board returns.
- **Trust is asked once.** After `drive connect`, run `drive tap Disconnect` and `drive tap Fixture`. The board shows `demo`
  with no "Trust this server?" dialog.
- **Form errors.** `drive tap Servers`, `drive tap "Add server"`, `drive reveal User`, then
  `drive fill "Host=a b" "User=me"`. After `drive reveal Save`, "Host has invalid characters" shows, and
  `drive tap Save` is refused because the button is disabled.
- **Proof.** Shots of the dialog and of the board, and `drive sh "tail -3 ../sshd.log"`, which has "Accepted publickey".

## Gotchas

- Always fill in "Herdr desktop socket". When it is empty, the app looks for `/run/user/<uid>/herdr-core/default.sock`,
  which is the real Herdr desktop of the person whose computer runs the fixture.
- The host is `127.0.0.1` because adb carries the fixture's port into the emulator. `10.0.2.2` fails without KVM.
- On an empty **Servers** tab two controls are labelled "Add server". Use `--nth 0` for the plus button.
- `drive start` clears the app's data, so the phone gets a new device key and the old line no longer signs in.
