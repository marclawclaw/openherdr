---
name: verify-openherdr
description: Use OpenHerdr as a person would, in an Android emulator connected over SSH to a private herdr and herdr-core, with taps, typing, screenshots and video. Use after changing the app, to prove a feature works, or to reproduce a bug in it.
---

# Verify OpenHerdr

OpenHerdr is an Android app that controls herdr on a computer over SSH. `drive.py` runs the real app in an emulator and
gives it a real server: a throwaway `sshd`, herdr TUI session and herdr-core, with a scripted agent in one pane. No
model, account or phone is involved.

Use this to explore a change and to collect proof. It does not replace the unit tests or `scripts/run-it.sh`.

Run every command from the repository root. `drive` below stands for `.claude/skills/verify-openherdr/drive.py`.

## Launch

1. Install what is missing. `drive start` names the first missing tool. It needs Linux, Python 3.11, a JDK, FFmpeg,
   `sshd`, `herdr` and `herdr-core`, and an Android SDK in `ANDROID_HOME` with the emulator and a system image.

   ```sh
   sudo dnf install openssh-server ffmpeg-free java-21-openjdk-devel   # Fedora
   apt-get install -y openssh-server ffmpeg                            # Ubuntu, such as a cloud container
   curl -fsSL https://herdr.dev/install.sh | sh
   curl -fsSL https://releases.herdr.dev/core/install.sh | sh
   sdkmanager emulator platform-tools "system-images;android-36;aosp_atd;x86_64"
   ```

2. Build the app after every change. The release build is what users install, and it runs faster than a debug build.
   `-PwithX86` is for an Intel computer, whose emulator refuses the phone-only APK with `INSTALL_FAILED_NO_MATCHING_ABIS`.

   ```sh
   scripts/fetch-sherpa.sh                                                  # once
   OPENHERDR_KEYSTORE_PROPERTIES=/none ./gradlew :app:assembleRelease -PwithX86
   ```

3. Start:

   ```sh
   drive start
   drive doctor
   drive connect
   ```

   `start` boots the emulator, starts the fixture, installs the newest APK with no data, and returns when the first-run
   screen shows. `connect` does what a new user does, by taps and typing: it opens **Add server**, authorizes the key
   shown there, fills in the form, compares the host key and trusts it. It returns when the workspaces show. Skip
   `connect` when the change is in those screens, and follow [`features/connect.md`](features/connect.md).

Each run has its own emulator, home folder, herdr and ports. For a second one beside it, add `--run NAME` before the
command: `drive --run other start`. `--serial emulator-5554` uses an emulator that already runs, and clears OpenHerdr's
data in it. The driver refuses a phone, because clearing the data deletes the phone's device key.

After a rebuild, run `drive start` and `drive connect` again. The emulator stays up between them.

### Without KVM

Without a writable `/dev/kvm`, as in most cloud containers, the first `drive start` takes 10 to 15 minutes, a later one
about 90 seconds, and a tap 2 to 10 seconds. Run `drive start` in the background or with a long timeout. If it stops
waiting, run it again. Slowness is not a bug in the app.

If Gradle gets HTTP 429 from Maven Central in a container, wait, or point an init script in `~/.gradle/init.d` at
`https://maven-central.storage-download.googleapis.com/maven2/`, the copy that Google hosts.

## Doctor

`drive doctor` changes nothing. It exits 1 and names what failed: the emulator, whether the installed APK is the newest
build, whether a source file is newer than that build, whether the app is running, in front and free of crashes, and
whether `sshd`, herdr and herdr-core answer. Run it first when something looks wrong, then `drive logs`.

## Drive

| Command | What it does |
|---|---|
| `drive screen` | lists the labels on screen, with positions and states |
| `drive tap "LABEL"` | taps the control with exactly this label or description, in the same case. Waits for it to appear. `--partial` matches part of a label, `--nth N` picks one of several, from 0 |
| `drive fill "LABEL=TEXT" …` | fills in text fields by label and checks that the text arrived |
| `drive type "TEXT"` | types into the focused field. Tap the field first. `--live` types straight into a desktop terminal, after a tap on it |
| `drive key back` | presses a key of the phone: `back`, `home`, `enter` |
| `drive reveal "LABEL"` | scrolls down, then up, until the label is in view and clear of the tab bar |
| `drive swipe "LABEL" left` | drags from the label: `left`, `right`, `up` or `down`. For a row of keys that runs off the screen |
| `drive wait "TEXT" [SECS]` | waits until part of a label matches the text. `--gone` waits until none does |
| `drive tap-at X Y` | taps a point. Only for a control with no label, and report that control: a screen reader cannot use it either |
| `drive open` | brings the app back to the front |
| `drive notifications` | lists the app's notifications |
| `drive herdr …`, `drive core …` | runs the herdr or herdr-core CLI inside the fixture |
| `drive sh "…"` | runs a shell command in the fixture's home folder |

`tap` refuses a control that is disabled, covered by the floating tab bar, or one of several with the same label.

Pick the recipe from [`features/README.md`](features/README.md), and drive every entry point there that your change can
affect. Do the user's actions with `tap`, `fill`, `type` and `key`. Use `drive herdr`, `drive core` and `drive sh` to look
at the result, or to play the person at the computer, never in place of a tap.

The agent in pane `claude` is [`stand-in-claude.py`](stand-in-claude.py). A prompt with the word "approve" makes it ask
for permission, one with "choose" makes it ask a question, one with "code" makes it reply with code blocks, and it
answers any other prompt after four seconds.

## Evidence

```sh
drive record start
drive shot before-send
…the user's actions…
drive shot after-send
drive record stop send-prompt
```

`shot` saves a numbered PNG with a `.txt` of the labels on it. `record stop` saves an MP4 and a `.txt` of its steps. The
video marks each tap, names each action below the picture, and speeds up the waits. The seconds in its captions are
real. One recording lasts 15 minutes at most.

Everything goes to `captures/verify-openherdr/<time>-<run>/`, which git ignores, beside `transcript.log` with every
command and its result. `start` and `stop` print or keep that path and never delete it.

A proof has all of these:

- A shot before the action and one after it. Open both images and look at them. The labels can say a text is there
  while the picture shows it cut off.
- The action, made by tap and typing, in the video. Check a few frames of it:
  `ffmpeg -i VIDEO -vf "fps=1/3,scale=240:-1,tile=6x3" -frames:v 1 sheet.png`.
- The effect in the fixture for anything the app sends or changes, such as `drive herdr pane list`.
- A passing `drive doctor` at the end.
- For a bug fix, the same recipe failing on a build without the fix.

Say when the proof used the stand-in agent, and that animations were off. Report a step you could not run with its
command and error.

## Cleanup

`drive stop` ends the emulator, `sshd`, herdr and herdr-core of this run and deletes their data. It keeps the evidence.
Run it after every attempt, failed ones included. `drive stop --keep-emulator` saves the next boot. It ends only
processes that carry this run's own folder in their environment or command line. Never end an emulator or a herdr by
name: they can be someone's.
