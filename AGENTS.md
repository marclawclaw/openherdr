# OpenHerdr — agent guide

Native Android client (Kotlin, Jetpack Compose, Material 3 Expressive) for the herdr socket API, over SSH.
Apache-2.0. Code package `dev.cambraia.openherdr` (as upstream); application ID
`io.github.marclaw.openherdr`. Single Gradle module `:app`.

## Commands

```sh
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64   # JDK 17 with javac; the local JDK 21 is a JRE
scripts/fetch-sherpa.sh                              # once: sherpa-onnx AAR into app/libs (SHA-256 pinned, not committed)
./gradlew :app:testDebugUnitTest                     # integration tests are skipped without OPENHERDR_IT_* env
./gradlew :app:assembleRelease                       # R8 + baseline profiles; debug builds stutter in Compose
adb install -r app/build/outputs/apk/release/app-release.apk
```

The APK runs on 64-bit ARM phones only. For an emulator on an Intel computer, add `-PwithX86` to the build.

Release signing reads `~/.config/openherdr-release/keystore.properties` (or `$OPENHERDR_KEYSTORE_PROPERTIES`); never
commit it. Without that file the release build is signed with the debug key. Android refuses to update an app across
signing keys, and reinstalling deletes the Keystore device key, so a phone running a debug-signed build keeps getting
debug-signed builds: `OPENHERDR_KEYSTORE_PROPERTIES=/none ./gradlew :app:assembleRelease`.

To release, bump `versionCode` and `versionName` on `main`, then start the Release workflow there (Actions > Release >
Run workflow), which creates the `v<versionName>` tag, or push that tag. `.github/workflows/release.yml` signs with
the `RELEASE_KEYSTORE_BASE64` and `RELEASE_KEYSTORE_PASSWORD` secrets and publishes the APK that Obtainium installs.
Only release when the user asks for it. `scripts/check-apk-cert.sh` fails the release if the APK's certificate is not
the one in the README. The key cannot be replaced: losing it ends updates for installed apps.

### Speech model (dictation)

Parakeet TDT 0.6B v3 int8 is not bundled. Settings > Voice downloads it (490 MB) from the sherpa-onnx `asr-models`
release. That release can change under the same URL: on 2026-12-25 the encoder's weights moved to a file of their own.
So `ModelArchive.Parakeet` pins the size and SHA-256 of each file. When upstream changes a file, the download ends with
"The published model changed", and the fix is new pins here in a new version of the app.

To skip the download on a test phone, open the app once, then push all six files that `ModelArchive.Parakeet` lists to
`/sdcard/Android/data/io.github.marclaw.openherdr/files/models/parakeet-tdt-0.6b-v3-int8/`. Directories created by
`adb` are `drwxrws---` owned by `shell`, which the app cannot enter: `chmod 771` them afterwards.

### Integration tests (real sshd, TUI and herdr-core)

```sh
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 scripts/run-it.sh --isolated
```

The harness creates a private SFTP home, host and client authorization files, a named TUI session and
an isolated core with explicit `HC_SESSION`, `HC_SOCKET` and XDG directories. It seeds an empty desktop
tab, uses its explicit scratch core path and named TUI socket on one pinned connection and removes its daemons and state on exit.
Set `OPENHERDR_IT_PORT` to use a different loopback port. Always pass the scratch session explicitly to
TUI CLI calls, including commands from the fake agent. Never send test input to either user's default server.
Add `--desktop` after `--isolated` to check adoption, concurrent edits and `herdr-app ls` using the installed
herdr-app, xvfb-run and dbus-run-session in a private app home and virtual display.

### Using the app as a person would

After a change that a user can see, drive the real app and keep screenshots and a video of it:
`.claude/skills/verify-openherdr/SKILL.md`. It runs the app in an emulator against a private sshd, herdr and herdr-core.
A change to a screen's labels or steps also changes its recipe in `features/` there.

## Architecture

- `protocol/` — pure Kotlin. `HerdrProtocol` (NDJSON codec, protocol 22), `HerdrClient` (one request per connection;
  `events.subscribe` is the only long-lived connection). `CoreClient` speaks generation 1 plain JSON-RPC,
  validates the core instance on each new connection and treats snapshots, events and missed notifications as invalidations. `Ansi` parses SGR for TUI color reads.
  `TerminalLink` speaks the framed side of `terminal.attach`, `TerminalEmulator` turns a program's output into a screen,
  and `TerminalInput` turns keys, clicks and pastes into the bytes that the program's own modes ask for.
- `ssh/` — JSch (`com.github.mwiede:jsch`). `SshSession` opens `direct-streamlocal@openssh.com` channels to the herdr
  sockets. SFTP home identifies the TUI path. Core uses the profile's absolute socket path when supplied.
  Otherwise discovery probes the home owner's runtime path and the state fallback. Remote core config stays unread. SSH open failures
  distinguish forwarding policy from an unavailable socket. No remote shell commands run. `PinnedHostKeys` is TOFU
  pinning per `host` / `[host]:port`. `EcdsaIdentity` turns JCA DER signatures into SSH ECDSA blobs.
- `data/` — `ConnectionManager` (connect, subscribe, refresh on events, reconnect with backoff), `AgentAlerts` (pure
  transition diff for notifications), `AppStore` (profiles + pins in one atomic JSON file), `DeviceKey` (Keystore P-256).
- `data/Topology` — pure workspace → tab → pane tree from `workspace.list`, `tab.list`, `pane.list` and, for panes
  without an agent, `pane.process_info` (foreground command, null at the shell prompt). Plain terminals are first-class:
  they open in the same terminal view and accept commands (send_text + Enter, which is all `herdr pane run` does).
  A linked git worktree (`worktree` in `workspace.list`) nests in its main checkout's node; `panes` stays the node's own.
  Herdr desktop stores no worktree information and asks git, so `Checkouts` reads `.git` and `commondir` over SFTP for
  the server's own spaces, apart from the refresh; spaces on forwarded machines stay ungrouped.
  `TerminalBackend` adapts TUI and core to that shared snapshot. Each backend refreshes, subscribes
  and reconnects independently on one pinned SSH transport. IDs include profile, backend, instance and object type.
  `CoreTopology` joins live terminal addresses to machine-local `herdr-app` layout documents, keeps unmatched
  terminals under Unplaced, and derives attention from the program report, turn and shared `herdr.seen`.
  Only a fresh terminal-view read of the displayed core turn can advance seen. "Mark as unread" sets it one turn back,
  which Herdr desktop shows too. Herdr TUI has no request for that, so its marks stay on the phone (`UnreadStore`) until
  the agent's next state change or until the session is opened in the app. Core shell creation
  labels the request so a lost reply can be reconciled before another create. The desktop adopts labeled terminals into unnamed spaces and tabs when its window is open.
  OpenHerdr only reads the desktop document. Pending creates survive phone process loss and are checked by request ID on the original backend.
  Core also supports confirmed terminal kills. Group rename, group close, directional splits and ANSI reads are TUI capabilities.
  TUI creates use `focus: false` so the PC keeps its focus; closes always go through a confirmation that lists what ends.
- `data/LiveTerminal` + `ui/LiveTerminalView` — a core terminal as a viewer attached to it, in colour and at the phone's
  size. Typing goes to the program key by key, also while it is blocked, and a tap is a mouse click when the program
  asked for the mouse. Nothing here knows which program runs: what a program needs, it asks for with terminal modes, and
  a fix that only helps one program belongs in that program. The program takes the size of the viewer that was used last.
  A new size attaches again and then closes the old link; the CLOSE frame gives the computer its size back at once.
  A program can put text on the phone's clipboard (OSC 52) while its terminal is on screen, and never read it.
  Typing for a link that is gone is dropped, not sent to the next one. TUI panes and older cores keep the polled text.
- `transcript/` — chat view of agent sessions. herdr integrations report `agent_session` (Claude Code and Codex: an
  id; Pi: a path). `TranscriptLocator` finds the JSONL over SFTP (Claude: `~/.claude/projects/<cwd with
  non-alphanumerics as '-'>/<id>.jsonl`; Codex: UUIDv7 id → `~/.codex/sessions/YYYY/MM/DD/rollout-*-<id>.jsonl`).
  Core transcripts use explicit `openherdr.session.kind` and `openherdr.session.value` labels on terminals with
  accessible session files. Unlabeled core terminals open in the terminal view.
  `TranscriptTail` follows it, `ChatLog` parses each format. Fixtures are real lines with text replaced.
- `voice/` — `Dictation`: AudioRecord 16 kHz PCM16 appended to `filesDir/dictation/take.pcm` as it is recorded, so a
  take survives a killed process; pause/resume extend the same take, capped at 10 minutes. `finish` cuts it at pauses
  into ~30 s pieces (`AudioSegments.split`) for the sherpa-onnx `OfflineRecognizer` (`nemo_transducer`). A take that
  fails stays on disk as `Failed` (retry, save as WAV, discard); audio is deleted only after its text was delivered.
  The recognizer loads while the user speaks and is released on `TRIM_MEMORY_UI_HIDDEN`.
  `ModelSetup` downloads the model with Android's DownloadManager and unpacks it into `filesDir/models`. It stores no
  state of its own: it reads the installed files and Android's list of downloads, so it continues after the app was closed.
- `data/Drafts` — one unsent prompt per scoped pane ID in SharedPreferences. Dictation appends to it; it is
  cleared only after the server accepted the send. Attachments are uploaded over SFTP to `/tmp/openherdr-<user>/`
  (0700, files 0600) and referenced in the draft by path. Machine-qualified core terminals use `terminal.put` on their destination.
- `ui/` — Compose screens. `HomeScreen` hosts three tabs (Workspaces, Servers, Settings) under a floating `GlassTabBar`
  (Kyant Backdrop: lens + blur on API 33+, blur on 31–32, solid below). `NavViewModel` is a tiny back stack over it.
  Leaving the Workspaces tab or the app does not disconnect; only the power button or the notification does.
  `ConnectionService` is a `specialUse` foreground service that keeps the link alive while connected.

## Conventions

- herdr facts come from the installed binary: `herdr api schema --json`, `herdr --help`. Fixtures in tests are real
  captured lines; keep them real.
- Events are invalidation signals followed by authoritative reads (`agent.list`, `workspace.list`, `tab.list`,
  `pane.list`), never replayed onto state. `ConnectionManager.change {}` refreshes right after the app's own changes.
- Claude Code records a prompt typed mid-turn only as `attachment.type = "queued_command"` (`origin.kind = "human"`),
  never as a `user` line; `ChatLog` shows those and skips `task-notification` ones.
- `pane.agent_status_changed` needs a `pane_id`, so the subscription is reopened when the pane set changes.
- Never add server-side components, OTA updates, telemetry or cloud services. The one request outside SSH is the speech
  model's download, which only the user starts. Never weaken host key checks.
- Key names for `pane.send_keys`: `enter esc tab shift+tab up down left right backspace ctrl+c` (no `pageup`).
  `data/Shortcut.kt` holds the ones a user can put in the shortcut row, which also takes whole texts and commands.
  Herdr and herdr-core differ on others (core refuses `!`, herdr refuses `home`), so try a key on both before offering it.
- Material 3 is pinned to 1.5.0-beta01 above the Compose BOM for the Expressive APIs (`MaterialShapes`,
  `LoadingIndicator`, button `shapes`). In 1.5, `RoundedPolygon.toShape()` is `@Composable`; do not wrap it in `remember`.
- Visual identity "Graphite" (`ui/Theme.kt`): always dark, near-white primary, color only for agent status,
  in the colors of Herdr desktop's dark theme. Green (`good`) is no status: it marks what works, such as a live link. The
  neutrals are one OKLCH hue (270) at chroma 0.006, stepped in lightness only (page L 0.205, each surface ~0.035
  lighter); every text color keeps WCAG AA (4.5:1) on the surfaces it sits on. Derive new steps in OKLCH, not by eye.
- Home hierarchy: tabs are the prominent sections, the workspace is a quiet label above them; both fold. A linked
  worktree's workspace sits on its main checkout's rail and folds with it. New panes are `pane.split`
  on the tab's last pane with `focus: false`. The filter (`Topology.matching`) searches every `FilterField` or a chosen one,
  keeps the statuses toggled in the summary, and only picks which panes show; headers and their actions keep the full nodes, so Close lists all it ends.
  Every measure that differs between the normal and the compact board is in `BoardSize`. "Collapse all" folds workspaces and
  worktrees and leaves tab folds alone.
- Session files hold whole messages, so the chat cannot stream: new replies wipe in (`Modifier.reveal`) and a
  "Working" row shows while the agent's status is working. Unbounded for headings, Geist for text, Geist Mono for code (bundled, OFL, `licenses/`).
- Tests ship with the code. Run the mutation spot-checks for security-relevant logic (pinning, signatures).
