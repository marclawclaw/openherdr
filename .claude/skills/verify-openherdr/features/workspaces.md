# Workspaces

The board lists every workspace, tab and pane of the connected server, with the agents that need the person on top. They
can open, create, rename and close these from the phone, and the computer keeps its own focus.

## Sub-features

- `board-live` follows changes made on the computer.
- `board-needs-you` lists blocked agents first.
- `board-fold` folds a workspace or a tab when its name is tapped.
- `board-fold-all` folds every workspace and worktree at once, and unfolds them with their tabs.
- `board-compact` lowers every card, name and count so that more fit, and stays that way after a restart.
- `board-filter` shows only the sessions that match what the person types, in every field or in the one they choose.
- `board-status` shows only the agents that need the person, work or are done, by tapping those counts.
- `session-unread` makes a finished session blue again, as Done, until it is opened or the agent works again.
- `board-worktree` puts a git worktree's workspace under its main checkout.
- `workspace-create`, `tab-create`, `pane-create` start a shell or a command.
- `workspace-rename`, `tab-rename`, `pane-rename` change a name.
- `workspace-close`, `tab-close`, `pane-close` end what they hold, after a confirmation that lists it.

## How to get to it (user POV)

- The board is the **Workspaces** tab.
- Collapse all: the button beside the filter field.
- Compact list: the switch in the **Settings** tab, under **Display**.
- New workspace: the plus button at the top.
- New tab, rename, close: the three dots beside the workspace, "Workspace demo actions".
- New pane, rename, close: the three dots beside the tab, "Tab Tab 1 actions".
- Rename or close one pane, or mark its session as unread: open it, then "Pane actions".

## Driving it with drive

Preconditions:

- The board from the baseline is on screen.

- **Create.** `drive tap "New workspace"`, `drive tap Terminal`, `drive fill "Name=from phone" "Directory=~/demo"`,
  `drive tap Create`. The new pane opens. `drive herdr workspace list` has "from phone" and still has the old workspace focused.
- **Live.** `drive key back`, then `drive herdr workspace create --label "from computer" --no-focus`. `drive reveal "from computer"`
  finds it.
- **Rename.** `drive tap "Workspace demo actions"`, `drive tap "Rename workspace"`, fill in "Name", `drive tap Rename`.
  `drive herdr workspace list` has the new name.
- **Close.** `drive tap "Workspace from phone actions" --nth 0`, `drive tap "Close workspace…"`. The dialog lists what ends.
  `drive tap Close`. The row goes, and `drive herdr workspace list` no longer has it.
- **Filter.** `drive tap "Filter sessions"`, `drive type shell`. The board keeps the plain shells and drops `claude`. `drive tap
  "Clear filter"` brings everything back.
- **Compact.** `drive tap Settings`, `drive tap "Compact list"`, `drive tap Workspaces`. Each card is at most two lines, and still
  says its status in words. The same steps again bring the tall cards back. Close the app and open it again: the list is as it was left.
- **Collapse all.** `drive tap "Collapse all"`. Below the counts and "Needs you" only the workspace names stay, and the button
  now reads "Expand all". `drive tap desk` shows the sessions of `desk` at once, and the button reads "Collapse all" again.
  After one more "Collapse all", `drive tap "Expand all"` opens everything, tabs included. The button is gone while a filter
  is typed.
- **Filter one field.** The chips `All`, `Name`, `Workspace`, `Tab`, `Agent` and `Directory` appear below the filter while it
  has focus, text or a chosen field. `drive tap "Filter sessions"`, `drive type demo`, `drive tap Name`. The text stays, and
  the board shows only sessions with `demo` in their name, or `No sessions match “demo” in Name`. `drive tap Workspace` brings
  the sessions of `demo` back. "Clear filter" keeps the field. Tapping the chosen chip again returns to `All`.
- **Filter by status.** `drive tap Working`. Without a working agent the board says `No sessions match Working`. `drive herdr
  pane send-text w1:p1 approve` and `drive herdr pane send-keys w1:p1 enter`, then `drive tap "Need you"`: `claude` appears,
  the plain shells stay away. A second tap turns a status off. Several can be on, and they combine with the text.
- **Worktree.** `drive sh "cd demo && git init -q . && git -c user.name=a -c user.email=a@example.com commit -q --allow-empty -m a"`,
  then `drive herdr worktree create --workspace w1 --branch fix-login --no-focus`. `fix-login` appears under `demo`, further in.
- **Mark as unread.** `drive tap claude`, `drive tap "Pane actions"`, `drive tap "Mark as unread"`. The board comes back with
  `claude` as Done, in blue, and `drive notifications` has no new one. The mark is still there after the app is closed and
  opened. Open `claude` and go back: it is Idle. Mark it once more, then `drive herdr pane send-text w1:p1 hello` and
  `drive herdr pane send-keys w1:p1 enter`: it turns Working. A plain shell has no such action. For a terminal of Herdr
  desktop, `drive core get t1` shows `herdr.seen` one below `turn`.
- **Needs you.** `drive herdr pane send-text w1:p1 approve` and `drive herdr pane send-keys w1:p1 enter`. "Needs you" appears with
  the agent below it.
- **Proof.** Shots of the board before and after, and `drive herdr workspace list` for each change.

## Gotchas

- A swipe that starts on the name of a workspace or tab can fold it. `drive tap` on the name unfolds it.
- The board is longer than the screen, and the tab bar covers its last rows. Use `drive reveal` before `drive tap`.
