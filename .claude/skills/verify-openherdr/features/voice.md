# Voice model

Dictation needs a 490 MB speech model. A person gets it with one tap, watches the progress or leaves the app, and then
speaks a prompt.

## Sub-features

- `offer` says that the model is missing, on the microphone and in Settings.
- `download` shows progress, can be cancelled, and goes on while the app is closed.
- `install` unpacks and checks the files, then shows "Ready".
- `transcribe` turns a recording into text in the prompt.

## How to get to it (user POV)

- **Settings** tab > **Voice** > **Download speech model**.
- The microphone in an agent's prompt > **Download 489 MB**.

## Driving it with drive

Preconditions: the baseline. The emulator needs to reach github.com. `adb` stands for `adb -s SERIAL`, with the serial
that `drive doctor` prints.

- **Offer.** `drive tap claude`, `drive tap Dictate`, then `drive tap "Download 489 MB"` at once: the offer goes away
  after 10 seconds, and `drive shot` can take that long without KVM.
- **Progress.** `drive tap Back`, `drive tap Settings`. "Downloading the speech model, N of 489 MB" counts up.
- **Cancel.** `drive tap Cancel`. "Download speech model" returns, and
  `adb shell content query --uri content://downloads/all_downloads` lists nothing.
- **App closed.** During the download, `drive key home`, then, as root,
  `adb shell 'kill -9 $(pidof io.github.marclaw.openherdr)'`. Android's notification keeps counting. After `drive open`
  Settings shows a higher number than before.
- **Install.** "Installing the speech model, N%" follows by itself, then "Ready". Without KVM it takes about half an hour.
- **Transcribe.** There is no microphone, so leave a recording as a closed app would. With 16 kHz mono PCM16 in
  `take.pcm`, end the app, put it in `/data/data/io.github.marclaw.openherdr/files/dictation/` with a `take.tag` that
  holds the pane's draft key, both owned by the app's user, and open the app. The pane offers to try again. After that tap
  the spoken words are in the prompt.
- **Proof.** Shots of the offer, the progress, "Ready" and the transcribed prompt.

## Gotchas

- Two recipes need `adb root`. It ends the driver's screen reader and port forwarding. Run it before `drive start`.
- A download that stays at 0 MB waits for a network that Android considers working. Where Google's check is blocked:
  `adb shell settings put global captive_portal_mode 0`, then turn mobile data off and on.
- `drive start` clears the app's data, the installed model included.
