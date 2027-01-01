#!/usr/bin/env python3
"""Runs OpenHerdr in an Android emulator against a private herdr, and uses it as a person would.

Run it without arguments for the commands. SKILL.md explains how to use them for a proof. Linux only, standard library only.
"""
import argparse
import getpass
import hashlib
import json
import os
import re
import shlex
import shutil
import signal
import socket
import struct
import subprocess
import sys
import tempfile
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[2]
APP = "io.github.marclaw.openherdr"
APKS = REPO / "app/build/outputs/apk"
CACHE = Path(os.environ.get("XDG_CACHE_HOME", Path.home() / ".cache")) / "openherdr-verify"
SESSION = "verify"
SERVER = "Fixture"
HOST = "127.0.0.1"  # adb carries the port into the emulator, whose own network can be missing without KVM
STEP = 120  # seconds to wait for a screen; an emulator without KVM needs most of it
RECORD_LIMIT = 900
STILL = 1.5  # a video stays this many seconds on an unchanged screen,
STEP_SHOWN = 5  # and speeds up what follows one action to fit in this many
FONT = REPO / "app/src/main/res/font/geist.ttf"


class Problem(Exception):
    pass


class Unusable(Problem):
    """The control is on screen, but a person could not tap it."""


# --- run state -------------------------------------------------------------------------------------------------------

class Run:
    """What one named run owns. Everything here survives between commands in state.json."""

    def __init__(self, name):
        if not re.fullmatch(r"[a-z0-9-]{1,20}", name):
            raise Problem("--run takes up to 20 lower-case letters, digits and dashes")
        self.name = name
        self.dir = CACHE / name
        self.file = self.dir / "state.json"
        self.state = json.loads(self.file.read_text()) if self.file.exists() else {}

    @property
    def evidence(self):
        return Path(self["evidence"])

    def save(self, **changes):
        self.state.update(changes)
        self.dir.mkdir(parents=True, exist_ok=True)
        self.file.write_text(json.dumps(self.state, indent=1))

    def __getitem__(self, key):
        if key not in self.state:
            raise Problem(f"run '{self.name}' is not started (no {key}); run: drive start")
        return self.state[key]

    def log(self, line):
        if "evidence" in self.state:
            with (self.evidence / "transcript.log").open("a") as f:
                f.write(f"{time.strftime('%H:%M:%S')} {line}\n")


def say(text):
    print(text, flush=True)
    RUN.log("  " + text.replace("\n", "\n           "))


def sdk():
    for path in (os.environ.get("ANDROID_HOME"), Path.home() / "Android/Sdk", "/opt/android-sdk"):
        if path and (Path(path) / "platform-tools/adb").exists():
            return Path(path)
    raise Problem("no Android SDK with platform-tools; set ANDROID_HOME")


def tool(name, hint):
    found = shutil.which(name) or shutil.which(name, path=f"/usr/sbin:{Path.home()}/.local/bin")
    if not found:
        raise Problem(f"{name} is missing. {hint}")
    return found


def free_port(first, last, step=1, width=1):
    for port in range(first, last, step):
        try:
            for p in range(port, port + width):
                with socket.socket() as s:
                    s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
                    s.bind(("127.0.0.1", p))
            return port
        except OSError:
            continue
    raise Problem(f"no free port between {first} and {last}")


def wait_for(what, check, seconds, pause=0.5):
    end = time.monotonic() + seconds
    while True:
        result = check()
        if result:
            return result
        if time.monotonic() > end:
            raise Problem(f"waited {seconds} s for {what}")
        time.sleep(pause)


# --- processes this run owns -----------------------------------------------------------------------------------------

def owned(marker):
    """Processes that carry `marker` in their environment. Only what this driver started has it."""
    pids = []
    for proc in Path("/proc").glob("[0-9]*"):
        try:
            if marker.encode() in (proc / "environ").read_bytes().split(b"\0"):
                pids.append(int(proc.name))
        except OSError:
            pass
    return pids


def with_children(pid):
    listed = subprocess.run(["ps", "-o", "pid=", "--ppid", str(pid)], capture_output=True, text=True).stdout.split()
    return [p for child in listed for p in with_children(int(child))] + [pid]


def kill(pids, sig=signal.SIGTERM):
    for pid in pids:
        try:
            os.kill(pid, sig)
        except ProcessLookupError:
            pass


def end(marker, seconds=20):
    for sig in (signal.SIGTERM, signal.SIGKILL):
        kill(owned(marker), sig)
        try:
            return wait_for("processes to end", lambda: not owned(marker), seconds)
        except Problem:
            continue
    raise Problem(f"could not end {owned(marker)}")


def spawn(args, log, env):
    with open(log, "ab") as out:
        return subprocess.Popen(args, stdin=subprocess.DEVNULL, stdout=out, stderr=out, env=env, start_new_session=True)


# --- the private herdr: sshd, TUI session, core ----------------------------------------------------------------------

class Fixture:
    def __init__(self, root):
        self.root = Path(root)
        self.home = self.root / "home"
        self.core_socket = self.root / "run/core.sock"
        self.keys = self.root / "authorized_keys"
        self.project = self.home / "demo"
        # Built from nothing, so no socket or session of the caller's own herdr can leak in.
        self.env = {
            "PATH": f"{self.root}/bin:{Path.home()}/.local/bin:{os.environ['PATH']}", "HOME": str(self.home),
            "USER": getpass.getuser(), "SHELL": "/bin/sh", "TERM": "xterm-256color", "LANG": "C.UTF-8", "PS1": "$ ",
            "XDG_CONFIG_HOME": f"{self.home}/.config", "XDG_RUNTIME_DIR": f"{self.root}/run",
            "XDG_STATE_HOME": f"{self.root}/state", "HC_SESSION": "fixture", "HC_SOCKET": str(self.core_socket),
            "OPENHERDR_IT_SFTP_HOME": str(self.home), "OPENHERDR_VERIFY": str(self.root),
        }

    @property
    def marker(self):
        return f"OPENHERDR_VERIFY={self.root}"

    def run(self, *args, check=True):
        done = subprocess.run(args, env=self.env, cwd=self.home, text=True, capture_output=True)
        if check and done.returncode:
            raise Problem(f"{shlex.join(map(str, args))}\n{done.stdout}{done.stderr}".strip())
        return done

    def herdr(self, *args, **kw):
        return self.run("herdr", "--session", SESSION, *args, **kw)

    def core(self, *args, **kw):
        return self.run("herdr-core", *args, **kw)

    def rpc(self, method, params):
        with socket.socket(socket.AF_UNIX) as s:
            s.connect(str(self.core_socket))
            s.sendall((json.dumps({"jsonrpc": "2.0", "id": 1, "method": method, "params": params}) + "\n").encode())
            reply = json.loads(s.makefile().readline())
        if "error" in reply:
            raise Problem(f"herdr-core {method}: {reply['error']}")
        return reply["result"]

    def start(self, port):
        for folder in (self.home / ".config/herdr-core", self.project, self.root / "run", self.root / "state", self.root / "bin"):
            folder.mkdir(parents=True)
        os.chmod(self.root / "run", 0o700)
        (self.home / ".config/herdr-core/config.toml").write_text(f"socket = '{self.core_socket}'\n")
        # sshd refuses to start as root without it, and only a distribution's service creates it.
        if os.geteuid() == 0:
            Path("/run/sshd").mkdir(exist_ok=True)
        spawn([REPO / "scripts/it-sshd.sh", self.root, str(port)], self.root / "sshd.log", self.env)
        spawn(["herdr", "--session", SESSION, "server"], self.root / "herdr.log", self.env)
        spawn(["herdr-core", "serve"], self.root / "core.log", self.env)
        tui = self.home / f".config/herdr/sessions/{SESSION}/herdr.sock"
        try:
            wait_for("herdr", lambda: tui.is_socket() and self.herdr("workspace", "list", check=False).returncode == 0, 20)
            wait_for("herdr-core", self.core_socket.is_socket, 20)
            wait_for("sshd", lambda: self.banner(port), 10)
        except Problem as e:
            logs = "".join(f"\n{n}: {(self.root / n).read_text()[-600:]}" for n in ("sshd.log", "herdr.log", "core.log"))
            raise Problem(f"{e}{logs}") from None
        self.seed()

    @staticmethod
    def banner(port):
        try:
            with socket.create_connection(("127.0.0.1", port), 2) as s:
                return s.recv(8).startswith(b"SSH-2.0")
        except OSError:
            return False

    def seed(self):
        """TUI: workspace `demo` with a shell and the stand-in Claude. Core: space `desk` with one shell."""
        made = json.loads(self.herdr("workspace", "create", "--cwd", self.project, "--label", "demo", "--no-focus").stdout)
        pane = made["result"]["root_pane"]["pane_id"]
        self.herdr("pane", "rename", pane, "claude")
        # herdr recognises an agent by its program's name.
        (self.root / "bin/claude").symlink_to(HERE / "stand-in-claude.py")
        self.herdr("pane", "run", pane, f"exec claude {SESSION} 11111111-1111-4111-8111-111111111111")
        split = json.loads(self.herdr("pane", "split", pane, "--direction", "right", "--no-focus").stdout)
        self.herdr("pane", "rename", split["result"]["pane"]["pane_id"], "shell")
        shell = json.loads(self.core("run", "--bg", "--json", "--name", "desk-shell", "--cwd", self.project, "sh").stdout)
        address = shell.get("address") or shell["terminal"]["address"]
        tab = {"id": "tb1", "name": "Shell", "root": {"id": "p1", "type": "block", "content": {"terminal": address}}}
        space = {"id": "sp1", "name": "desk", "folder": str(self.project), "tabs": [tab]}
        self.rpc("doc.set", {"name": "herdr-app", "version": 0, "value": {"spaces": [space]}})

    def stop(self):
        self.herdr("server", "stop", check=False)
        self.core("server", "stop", check=False)
        # sshd overwrites its environment, so it has no marker. Its config path names this fixture instead.
        listeners = subprocess.run(["pgrep", "-f", f"sshd.*{re.escape(str(self.root))}/sshd_config"], capture_output=True, text=True)
        for pid in listeners.stdout.split():
            kill(with_children(int(pid)))
        end(self.marker)
        shutil.rmtree(self.root)


# --- the emulator ----------------------------------------------------------------------------------------------------

def adb(*args, check=True, text=True, timeout=180):
    serial = RUN["serial"]
    try:
        done = subprocess.run([sdk() / "platform-tools/adb", "-s", serial, *map(str, args)], stdin=subprocess.DEVNULL, capture_output=True, text=text, timeout=timeout)
    except subprocess.TimeoutExpired:
        raise Problem(f"adb {args[0]} got no answer in {timeout} s; see: drive doctor") from None
    if check and done.returncode:
        raise Problem(f"adb {' '.join(map(str, args))}: {done.stderr or done.stdout}".strip())
    return done.stdout


def shell(command, **kw):
    return adb("shell", command, **kw)


class Emulator:
    def __init__(self, run):
        self.run = run
        self.avds = run.dir / "avd"

    @property
    def marker(self):
        return f"ANDROID_AVD_HOME={self.avds}"

    def image(self):
        arch = {"x86_64": "x86_64", "aarch64": "arm64-v8a"}[os.uname().machine]
        images = sorted(sdk().glob(f"system-images/android-*/*/{arch}"), key=lambda p: float(re.search(r"android-([\d.]+)", str(p))[1]))
        if not images:
            raise Problem(f'no {arch} system image; install one: sdkmanager "emulator" "system-images;android-36;aosp_atd;{arch}"')
        return images[-1]

    def start(self):
        if owned(self.marker):
            return
        image = self.image()
        avd = self.avds / "verify.avd"
        avd.mkdir(parents=True, exist_ok=True)
        level, tag, abi = image.parts[-3:]
        (self.avds / "verify.ini").write_text(f"path={avd}\ntarget={level}\n")
        (avd / "config.ini").write_text("\n".join([
            "AvdId=verify", f"abi.type={abi}", f"hw.cpu.arch={abi.split('-')[0]}", "hw.cpu.ncore=4", "hw.ramSize=3072",
            "hw.lcd.width=720", "hw.lcd.height=1488", "hw.lcd.density=320", "hw.keyboard=yes", "hw.gpu.enabled=yes",
            "hw.audioInput=no", "hw.audioOutput=no", "hw.camera.back=none", "hw.camera.front=none",
            "disk.dataPartition.size=6G", f"image.sysdir.1={image.relative_to(sdk())}/", f"tag.id={tag}", ""]))
        env = {**os.environ, "ANDROID_AVD_HOME": str(self.avds), "ANDROID_HOME": str(sdk()), "ANDROID_SDK_ROOT": str(sdk())}
        speed = ["-accel", "on", "-gpu", "swiftshader_indirect"]
        if not os.access("/dev/kvm", os.W_OK):
            # Host rendering crashes without KVM, so Android renders. The variable is Google's required opt-in.
            # At the usual 60 frames a second, recording a moving screen takes all its time.
            speed = ["-accel", "off", "-gpu", "guest", "-vsync-rate", "10"]
            env["ANDROID_I_WANT_MY_TCG"] = "yes"
            say("No KVM here, so the emulator is slow. The first boot takes 10 to 15 minutes.")
        port = free_port(5580, 5680, step=2, width=2)
        self.run.save(serial=f"emulator-{port}", owns_emulator=True)
        spawn([sdk() / "emulator/emulator", "-avd", "verify", "-port", str(port), *speed, "-no-window", "-no-audio",
               "-no-boot-anim", "-no-snapshot", "-no-metrics"], self.run.dir / "emulator.log", env)

    def ready(self, seconds):
        def booted():
            if self.run["owns_emulator"] and not owned(self.marker):
                raise Problem(f"the emulator ended; read {self.run.dir}/emulator.log")
            try:
                return (shell("getprop sys.boot_completed", check=False, timeout=30).strip() == "1"
                        and shell("pm path com.android.bluetooth", check=False, timeout=60).strip())
            except Problem as e:
                if "got no answer" in str(e):
                    return False
                raise
        wait_for("the emulator to boot. Run the same command again to keep waiting", booted, seconds, 3)
        # ATD images leave app drawing off, which makes every screenshot blank.
        shell("setprop debug.hwui.drawing_enabled 1")
        for scale in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
            shell(f"settings put global {scale} 0")
        if self.run["owns_emulator"]:
            # Without KVM, Bluetooth starts too slowly, is ended for it and starts again without end, which slows the
            # rest so far that Android ends OpenHerdr too. No app here needs it.
            shell("pm disable-user --user 0 com.android.bluetooth")
            quiet = lambda: float(shell("cat /proc/loadavg").split()[0]) < 5
            wait_for("Android to finish its start-up work. Run the same command again to keep waiting", quiet, 300, 5)
        # An "app isn't responding" dialog would cover the app. This setting ends such an app instead, so it waits until now.
        shell("settings put global hide_error_dialogs 1")
        shell("svc power stayon true; input keyevent WAKEUP; wm dismiss-keyguard")


# --- the screen ------------------------------------------------------------------------------------------------------

class Node:
    def __init__(self, data, parent, order):
        self.parent, self.order = parent, order
        self.label = data["label"].replace("\n", " ⏎ ")
        self.left, self.top, self.right, self.bottom = data["bounds"]
        self.field, self.clickable, self.enabled = data["field"], data["clickable"], data["enabled"]
        self.focused, self.selected, self.scrollable = data["focused"], data["selected"], data["scrollable"]

    @property
    def centre(self):
        return (self.left + self.right) // 2, (self.top + self.bottom) // 2

    @property
    def visible(self):
        return self.right > self.left and self.bottom > self.top

    def line(self):
        x, y = self.centre
        flags = [n for n, on in (("field", self.field), ("focused", self.focused), ("selected", self.selected),
                                 ("disabled", not self.enabled)) if on]
        return f"{x:4} {y:5}  {self.label or '(empty)'}" + (f"  [{', '.join(flags)}]" if flags else "")

    def ancestry(self):
        node = self
        while node:
            yield node
            node = node.parent


def install_reader():
    """Compiles ScreenReader.java for Android and forwards a port to it."""
    latest = lambda pattern: max(sdk().glob(pattern), key=lambda p: [int(n) for n in re.findall(r"\d+", p.parent.name)], default=None)
    android, d8 = latest("platforms/android-*/android.jar"), latest("build-tools/*/d8")
    if not android or not d8:
        raise Problem("the SDK has no platform or build-tools; build the app once with Gradle, which installs both")
    with tempfile.TemporaryDirectory() as folder:
        jar = Path(folder) / "screen.jar"
        for step in ([tool("javac", "Fedora: sudo dnf install java-21-openjdk-devel"), "-nowarn", "--release", "11", "-cp", android, "-d", folder,
                      HERE / "ScreenReader.java"],
                     [d8, "--min-api", "29", "--lib", android, "--output", jar, Path(folder) / "ScreenReader.class"]):
            done = subprocess.run(step, capture_output=True, text=True)
            if done.returncode:
                raise Problem(f"could not build the screen reader: {done.stderr}")
        shell("pkill -f ScreenReader", check=False)
        adb("push", jar, "/data/local/tmp/ohv-screen.jar")
    RUN.save(screen_port=int(adb("forward", "tcp:0", "localabstract:ohv-screen")))


def start_reader():
    shell("CLASSPATH=/data/local/tmp/ohv-screen.jar:/system/framework/uiautomator.jar"
          " nohup app_process /system/bin ScreenReader >/data/local/tmp/ohv-screen.log 2>&1 </dev/null &")


def read_screen():
    try:
        with socket.create_connection(("127.0.0.1", RUN["screen_port"]), 60) as s:
            return json.loads(s.makefile(encoding="utf-8").read() or "null")
    except (OSError, ValueError):
        return None


def screen():
    """Every node on screen, in drawing order."""
    root = read_screen()
    if not root:
        if not shell("pgrep -f ScreenReader", check=False).strip():
            start_reader()
        root = wait_for("a view of the screen; run: drive doctor", read_screen, 60, 1)
    nodes = []

    def visit(data, parent):
        node = Node(data, parent, len(nodes))
        nodes.append(node)
        for child in data["children"]:
            visit(child, node)

    visit(root, None)
    return nodes


def matches(nodes, label, exact=True):
    return [n for n in nodes if n.visible and (n.label == label if exact else label.lower() in n.label.lower())]


def listing(nodes):
    return "\n".join(n.line() for n in nodes if n.visible and (n.label or n.field))


def tap(label, nth=None, partial=False):
    """Taps like a person: waits for the control, then refuses one that is ambiguous, disabled or covered."""
    x, y, target = settle(lambda nodes: aim(nodes, label, nth, partial))
    touch(x, y, f"Tap '{target.label}'")
    say(f"tapped '{target.label}' at {x},{y}")


def settle(attempt):
    """Tries on fresh views of the screen until `attempt` succeeds. An unusable control gets less time than a missing one."""
    start = time.monotonic()
    while True:
        nodes = screen()
        try:
            return attempt(nodes)
        except Problem as e:
            if time.monotonic() - start > (20 if isinstance(e, Unusable) else 45):
                raise Problem(f"{e}\nOn screen:\n{listing(nodes)}") from None


def aim(nodes, label, nth, partial):
    found = matches(nodes, label, exact=not partial)
    if len(found) <= (nth or 0):
        raise Problem(f"{len(found)} controls are labelled '{label}'")
    if len(found) > 1 and nth is None:
        rows = "\n".join(f"--nth {i}: {n.line()}" for i, n in enumerate(found))
        raise Unusable(f"{len(found)} labels match '{label}'; pick one:\n{rows}")
    target = found[nth or 0]
    x, y = target.centre
    control = next((n for n in target.ancestry() if n.clickable), None)
    if not all(n.enabled for n in (target, control or target)):
        raise Unusable(f"'{label}' is disabled")
    # The tab bar floats over the lists: a tap goes to whatever is drawn last at that point.
    on_top = [n for n in nodes if n.clickable and n.left <= x < n.right and n.top <= y < n.bottom]
    if on_top and target not in on_top[-1].ancestry() and on_top[-1] not in target.ancestry():
        cover = next((c.label for c in nodes[on_top[-1].order:] if on_top[-1] in c.ancestry() and c.label), "another control")
        raise Unusable(f"'{label}' is covered by '{cover}'; scroll first")
    return x, y, target


def touch(x, y, caption):
    mark(caption, x, y)
    shell(f"input tap {x} {y}")


def mark(caption, x=None, y=None):
    """Notes an action, so that a video can show it."""
    recording = RUN.state.get("recording")
    if recording is not None:
        RUN.save(recording=[*recording, [time.time(), caption, x, y]])


def fill(pairs):
    """Taps each field and types into it, replacing what it held, then checks them all."""
    fields = settle(lambda nodes: [text_field(nodes, label) for label, _ in pairs])
    for (label, text), field in zip(pairs, fields):
        if not text.isascii() or not text.isprintable() or "%s" in text:
            raise Problem("Android's input command types printable ASCII only")
        x, y = field.centre
        touch(x, y, f"Tap '{label}'")
        enter(text, replace=True)

    def arrived(nodes):
        for label, text in pairs:
            if not any(n.field and n.label == text for n in nodes):
                raise Unusable(f"'{label}' did not take '{text}'")

    settle(arrived)
    for label, text in pairs:
        say(f"filled '{label}' with '{text}'")


def text_field(nodes, label):
    field = next((n for m in matches(nodes, label) for n in m.ancestry() if n.field), None)
    if not field:
        raise Problem(f"no text field is labelled '{label}'")
    return field


def enter(text, replace):
    mark(f"Type '{text}'")
    select = "input keycombination KEYCODE_CTRL_LEFT KEYCODE_A; " if replace else ""
    # Android drops the keys of one `input text` that are still waiting after ten seconds, so each call stays short.
    parts = [f"input text {shlex.quote(text[i:i + 6].replace(' ', '%s'))}" for i in range(0, len(text), 6)]
    shell(select + "; ".join(parts))


def type_text(text, live=False):
    if not text.isascii() or not text.isprintable() or "%s" in text:
        raise Problem("Android's input command types printable ASCII only")
    enter(text, replace=False)
    if live:
        say(f"typed '{text}' into the terminal")
        return

    def arrived(nodes):
        # A field with hidden text shows dots.
        if not any(n.field and n.focused and (text in n.label or "•" * len(text) in n.label) for n in nodes):
            raise Unusable(f"'{text}' is not in a focused text field; tap one first")

    settle(arrived)
    say(f"typed '{text}'")


def expect(label, seconds=STEP, gone=False):
    try:
        wait_for(f"'{label}' to {'go' if gone else 'appear'}", lambda: bool(matches(screen(), label, exact=False)) != gone, seconds)
    except Problem as e:
        raise Problem(f"{e}. On screen:\n{listing(screen())}") from None
    say(f"{'gone' if gone else 'on screen'}: '{label}'")


def reveal(label, partial=False):
    for direction in (1, -1):
        before = None
        for _ in range(12):
            nodes = screen()
            found = matches(nodes, label, exact=not partial)
            view = next((n for n in nodes if n.scrollable and n.bottom - n.top > 200), None)
            ended = listing(nodes) == before
            # The lowest part of a list lies under the floating tab bar. What is still there at the end cannot go higher.
            if found and (not view or ended or view.top < found[0].centre[1] < view.bottom - min(260, (view.bottom - view.top) // 4)):
                return say(f"in view: '{label}'")
            if not view or ended:
                break
            before = listing(nodes)
            x, middle = view.centre
            reach = direction * min(200, (view.bottom - view.top) // 3)
            shell(f"input swipe {x} {middle + reach} {x} {middle - reach} 600")
    raise Problem(f"scrolled down and up and did not find '{label}'")


def swipe(label, direction):
    x, y, target = settle(lambda nodes: aim(nodes, label, None, False))
    dx, dy = {"left": (-1, 0), "right": (1, 0), "up": (0, -1), "down": (0, 1)}[direction]
    width, height = map(int, re.findall(r"\d+", shell("wm size"))[-2:])
    to_x, to_y = min(max(x + dx * 500, 40), width - 40), min(max(y + dy * 500, 100), height - 100)
    mark(f"Swipe {direction} on '{target.label}'", x, y)
    shell(f"input swipe {x} {y} {to_x} {to_y} 600")
    say(f"swiped {direction} from '{target.label}'")


# --- evidence --------------------------------------------------------------------------------------------------------

def shot(label):
    if not re.fullmatch(r"[A-Za-z0-9._-]+", label):
        raise Problem("a shot's name takes letters, digits, dots and dashes")
    png = adb("exec-out", "screencap", "-p", text=False)
    if not png.startswith(b"\x89PNG"):
        raise Problem("Android returned no image")
    number = len(list(RUN.evidence.glob("[0-9][0-9]-*.png"))) + 1
    path = RUN.evidence / f"{number:02}-{label}.png"
    path.write_bytes(png)
    path.with_suffix(".txt").write_text(listing(screen()) + "\n")
    say(f"saved {path.relative_to(REPO)} and the labels on it")


def record_start():
    if RUN.state.get("recording") is not None:
        raise Problem("already recording; run: drive record stop NAME")
    tool("ffmpeg", "Fedora: sudo dnf install ffmpeg-free. Ubuntu: apt-get install ffmpeg")
    spawn([sdk() / "platform-tools/adb", "-s", RUN["serial"], "shell",
           f"rm -f /sdcard/ohv.mp4; screenrecord --bit-rate 4000000 --time-limit {RECORD_LIMIT} /sdcard/ohv.mp4"],
          RUN.dir / "record.log", dict(os.environ))
    wait_for(f"the recording to start; read {RUN.dir}/record.log", recorder, 30)
    RUN.save(recording=[])
    say(f"recording, for up to {RECORD_LIMIT // 60} minutes")


def recorder():
    return shell("pidof screenrecord", check=False).strip()


def frame_times(raw):
    """When each frame of a screenrecord file was on screen, by this machine's clock. Android stores it beside the video."""
    data = raw.read_bytes()
    at = data.index(b"#VV1NSC0PET1ME2#") + 16
    offset, count = struct.unpack_from("<qI", data, at + 4)
    frames = struct.unpack_from(f"<{count}q", data, at + 16)
    before = time.time()
    phone = float(shell("date +%s.%N"))
    skew = phone - (before + time.time()) / 2
    return [(ns + offset) / 1e9 - skew for ns in frames]


def record_stop(name):
    """Turns the raw recording into a video that shows each action, with the waits sped up."""
    if not re.fullmatch(r"[A-Za-z0-9._-]+", name):
        raise Problem("a video's name takes letters, digits, dots and dashes")
    actions = RUN.state.get("recording")
    if actions is None:
        raise Problem("not recording; run: drive record start")
    shell("pkill -INT screenrecord", check=False)
    wait_for("the recording to end", lambda: not recorder(), 60)
    RUN.save(recording=None)
    with tempfile.TemporaryDirectory(dir=RUN.dir) as folder:
        work = Path(folder)
        raw = work / "raw.mp4"
        adb("pull", "/sdcard/ohv.mp4", raw)
        if not raw.stat().st_size:
            raise Problem("nothing changed on screen while recording, so there is no video")
        subprocess.check_call(["ffmpeg", "-v", "fatal", "-i", raw, "-map", "0:v", "-fps_mode", "passthrough", "-q:v", "2", work / "%06d.jpg"])
        times = frame_times(raw)
        ended = time.time()
        moments = sorted([(t, 0, i) for i, t in enumerate(times)] + [(max(a[0], times[0]), 1, a) for a in actions], key=lambda m: m[:2])
        lengths = [min(after[0] - at[0], STILL) for at, after in zip(moments, [*moments[1:], (ended,)])]
        starts = [i for i, m in enumerate(moments) if m[1]]
        for first, last in zip([0, *starts], [*starts, len(moments)]):
            total = sum(lengths[first:last])
            for i in range(first, last):
                lengths[i] *= min(1, STEP_SHOWN / total) if total else 1
        clock, frame, caption, frames, filters, steps = 0.0, 1, 0, [], [], []
        for (at, is_action, what), length in zip(moments, lengths):
            if is_action:
                length = max(length, 0.7)
                _, text, x, y = what
                text = f"{at - times[0]:.0f} s  {text}"
                steps.append(f"{int(clock) // 60}:{clock % 60:04.1f}  at {text}")
                if x is not None:
                    filters.append(f"drawbox=x={x - 44}:y={y - 44}:w=88:h=88:color=0xFF8F7A:t=6:enable='between(t,{clock:.3f},{clock + length:.3f})'")
                (work / f"{caption}.txt").write_text(text if len(text) < 50 else text[:49] + "…")
                filters.append((clock, work / f"{caption}.txt"))
                caption += 1
            else:
                frame = what + 1
            frames.append(f"file '{work}/{frame:06}.jpg'\nduration {length:.4f}\n")
            clock += length
        said = [f for f in filters if isinstance(f, tuple)]
        for (start, text), (until, _) in zip(said, [*said[1:], (clock, None)]):
            filters.append(f"drawtext=fontfile={FONT}:textfile={text}:expansion=none:fontsize=26:fontcolor=white:x=24:y=h-46"
                           f":enable='between(t,{start:.3f},{until - 0.001:.3f})'")
        frames.append(frames[-1].split("\n")[0] + "\n")
        (work / "frames.txt").write_text("".join(frames))
        chain = ["fps=30", "pad=iw:ih+64:0:0:0x303136", *[f for f in filters if isinstance(f, str)], "format=yuv420p"]
        (work / "filter.txt").write_text(",".join(chain))
        known = subprocess.check_output(["ffmpeg", "-v", "error", "-encoders"], text=True)
        encoder = next((e for e in ("libx264", "libopenh264") if e in known), "h264")
        video = RUN.evidence / f"{name}.mp4"
        subprocess.check_call(["ffmpeg", "-v", "error", "-y", "-f", "concat", "-safe", "0", "-i", work / "frames.txt",
                               "-filter_script:v", work / "filter.txt", "-c:v", encoder, "-b:v", "1500k", "-movflags", "+faststart", video])
    video.with_suffix(".txt").write_text("\n".join(steps) + "\n")
    say(f"saved {video.relative_to(REPO)}: {clock:.0f} s from {ended - times[0]:.0f} s, waits sped up; the captions give the real seconds")


# --- commands --------------------------------------------------------------------------------------------------------

def fixture():
    return Fixture(RUN["root"])


def newest_apk():
    found = sorted(APKS.glob("*/app-*.apk"), key=lambda p: p.stat().st_mtime)
    if not found:
        raise Problem("no APK; build one: ./gradlew :app:assembleDebug")
    return found[-1]


def sha(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def cmd_start(a):
    tool("herdr", "Install it: curl -fsSL https://herdr.dev/install.sh | sh")
    tool("herdr-core", "Install it: curl -fsSL https://releases.herdr.dev/core/install.sh | sh")
    tool("sshd", "Fedora: sudo dnf install openssh-server. Ubuntu: apt-get install openssh-server")
    apk = Path(a.apk).resolve() if a.apk else newest_apk()
    if RUN.state.get("root"):
        stop_fixture()
    evidence = REPO / "captures/verify-openherdr" / f"{time.strftime('%Y%m%d-%H%M%S')}-{RUN.name}"
    evidence.mkdir(parents=True)
    RUN.save(evidence=str(evidence))
    if a.serial:
        if not a.serial.startswith("emulator-"):
            raise Problem("--serial takes an emulator only: this clears the app's data and its device key")
        RUN.save(serial=a.serial, owns_emulator=False)
    emulator = Emulator(RUN)
    if not a.serial:
        emulator.start()

    root = tempfile.mkdtemp(prefix="ohv-", dir="/tmp")
    port = free_port(22100, 22200)
    RUN.save(root=root, port=port, recording=None)
    Fixture(root).start(port)
    say(f"fixture ready: {getpass.getuser()}@{HOST}:{port}")

    emulator.ready(a.wait)
    adb("reverse", f"tcp:{port}", f"tcp:{port}")
    install_reader()
    adb("install", "-r", "-t", "-g", apk, timeout=600)
    shell(f"pm clear {APP}")
    # Clearing takes the permission away again, and its dialog would cover the first screen.
    shell(f"pm grant {APP} android.permission.POST_NOTIFICATIONS")
    RUN.save(apk=str(apk), sha=sha(apk))
    open_app()

    def first_screen():
        nodes = screen()
        # Android's own processes can stop answering during a slow boot, before the setting that hides this dialog.
        if matches(nodes, "isn't responding", exact=False) and matches(nodes, "Wait"):
            touch(*matches(nodes, "Wait")[0].centre, "Tap 'Wait'")
        return matches(nodes, "Add your first server")

    wait_for("the app's first screen; run: drive screen", first_screen, 300, 2)
    say(f"ready: {apk.relative_to(REPO) if apk.is_relative_to(REPO) else apk}")


def open_app():
    shell(f"am start -W -n {APP}/dev.cambraia.openherdr.MainActivity")


def cmd_connect(_):
    """The first-run path of a user, by taps and typing: open Add server, authorize the key on it, fill in the form, trust the server."""
    fx = fixture()
    tap("Servers")
    tap("Add server", nth=0)
    cmd_authorize(None)
    # The key line pushes the last fields off the screen. This leaves all of them in view.
    reveal("herdr session (optional)")
    fill([("Name", SERVER), ("Host", HOST), ("SSH port", str(RUN["port"])), ("User", getpass.getuser()),
          ("herdr session (optional)", SESSION)])
    # The socket goes in by hand because the app's own search ends at /run/user/<uid>, your real desktop core.
    tap("Advanced")
    reveal("Herdr desktop socket (optional)")
    fill([("Herdr desktop socket (optional)", str(fx.core_socket))])
    reveal("Save")
    tap("Save")
    tap(SERVER)
    expect("Trust this server?")
    if fingerprint(fx) not in " ".join(n.label for n in screen()):
        raise Problem(f"the dialog does not show the server's key {fingerprint(fx)}")
    tap("Trust and connect")
    expect("demo")


def fingerprint(fx):
    return subprocess.check_output(["ssh-keygen", "-lf", fx.root / "host_ed25519.pub"], text=True).split()[1]


def cmd_authorize(_):
    def key(nodes):
        shown = [n.label for n in nodes if "ecdsa-sha2-nistp256 " in n.label]
        if not shown:
            raise Problem("no public key on screen; open Servers > Add server or Settings > Device key first")
        return shown[0]

    line = settle(key)
    keys = fixture().keys
    if line not in keys.read_text().splitlines():
        with keys.open("a") as f:
            f.write(line + "\n")
    say(f"authorized the key on screen: {line[:60]}…")


def cmd_doctor(_):
    failed = []

    def check(name, test):
        try:
            detail = test()
            ok = detail is not False
        except (Problem, OSError, subprocess.SubprocessError) as e:
            ok, detail = False, str(e).splitlines()[0]
        say(f"{'ok  ' if ok else 'FAIL'} {name}" + (f": {detail}" if detail and detail is not True else ""))
        if not ok:
            failed.append(name)

    fx = fixture()
    installed = lambda: shell(f"pm path {APP}").strip().removeprefix("package:")
    check("emulator is ready", lambda: shell("getprop sys.boot_completed").strip() == "1" and RUN["serial"])
    check("the installed APK is the one this run installed", lambda: shell(f"sha256sum {installed()}").split()[0] == RUN["sha"])
    check("that APK is the newest build", lambda: sha(newest_apk()) == RUN["sha"] and str(newest_apk().relative_to(REPO)))
    check("no source is newer than the build", lambda: source_time() <= Path(RUN["apk"]).stat().st_mtime)
    check("the app is running", lambda: "pid " + shell(f"pidof {APP}").strip())
    check("the app is in front", lambda: APP in shell("dumpsys activity activities | grep -m1 ResumedActivity"))
    check("the app has not crashed", lambda: APP not in shell("logcat -b crash -d"))
    check("sshd answers", lambda: fx.banner(RUN["port"]) and f"port {RUN['port']}")
    check("herdr answers", lambda: fx.herdr("workspace", "list") and True)
    check("herdr-core answers", lambda: fx.rpc("hello", {"generation": 1})["core"]["id"])
    if failed:
        raise Problem(f"not worth driving: {', '.join(failed)}")


def source_time():
    return max(p.stat().st_mtime for p in (REPO / "app/src/main").rglob("*") if p.is_file())


def stop_fixture():
    fx = fixture()
    if fx.root.exists():
        for log in ("sshd.log", "herdr.log", "core.log"):
            if (fx.root / log).exists():
                shutil.copy(fx.root / log, RUN.evidence / log)
        fx.stop()
    RUN.save(root=None)
    RUN.state.pop("root")
    RUN.save()


def cmd_stop(a):
    evidence = RUN.evidence
    if RUN.state.get("root"):
        stop_fixture()
    if RUN.state.get("serial") and not RUN["owns_emulator"]:
        shell(f"pm clear {APP}; pkill -f ScreenReader", check=False)
        adb("forward", "--remove", f"tcp:{RUN['screen_port']}", check=False)
        adb("reverse", "--remove", f"tcp:{RUN['port']}", check=False)
        shutil.rmtree(RUN.dir)
    elif not a.keep_emulator:
        end(Emulator(RUN).marker, 40)
        shutil.rmtree(RUN.dir, ignore_errors=True)
    say(f"stopped; evidence is in {evidence.relative_to(REPO)}")


def cmd_logs(_):
    pid = shell(f"pidof {APP}", check=False).strip()
    print(shell(f"logcat -b crash -d | grep -F {APP}", check=False) or "the app has not crashed")
    print(shell(f"logcat -d --pid={pid} '*:W'") if pid else "the app is not running")


def cmd_notifications(_):
    dump = shell("dumpsys notification --noredact")
    titles = re.findall(r"NotificationRecord\([^\n]*pkg=" + re.escape(APP) + r".*?android\.title=\w+ \((.*?)\)\n.*?android\.text=\w+ \((.*?)\)\n", dump, re.S)
    say("\n".join(f"{title} | {text}" for title, text in titles) or "no notifications")


def passthrough(run):
    def command(a):
        mark(f"$ {a.command} {shlex.join(a.args)}")
        done = run(*a.args, check=False)
        say((done.stdout + done.stderr).rstrip() or f"exit {done.returncode}")
        if done.returncode:
            raise Problem(f"exit {done.returncode}")
    return command


def parser():
    p = argparse.ArgumentParser(prog="drive", description=__doc__.splitlines()[0])
    p.add_argument("--run", default="main", help="name of the run; each has its own emulator, herdr and evidence")
    sub = p.add_subparsers(dest="command", required=True, metavar="COMMAND")

    def add(name, function, about, *arguments):
        c = sub.add_parser(name, help=about, description=about)
        for flags, options in arguments:
            c.add_argument(*flags, **options)
        c.set_defaults(function=function)

    add("start", cmd_start, "boot the emulator, start a private herdr, install the newest APK with no data",
        (["--apk"], {"help": "another APK"}), (["--serial"], {"help": "use this running emulator"}),
        (["--wait"], {"type": int, "default": 540, "help": "seconds to wait for the boot"}))
    add("connect", cmd_connect, "go through the first-run screens until the workspaces show")
    add("doctor", cmd_doctor, "check that this run is worth driving")
    add("stop", cmd_stop, "end what this run started and keep its evidence",
        (["--keep-emulator"], {"action": "store_true", "help": "leave the emulator up for the next start"}))
    add("screen", lambda a: say(wait_for("labels on screen", lambda: listing(screen()), 10)), "list the labels on screen, with positions")
    add("tap", lambda a: tap(a.label, a.nth, a.partial), "tap the control with this label",
        (["label"], {}), (["--nth"], {"type": int, "help": "which match, from 0"}),
        (["--partial"], {"action": "store_true", "help": "the label only has to contain the text"}))
    add("tap-at", lambda a: (touch(a.x, a.y, "Tap"), say(f"tapped {a.x},{a.y}")), "tap a point, for a control without a label",
        (["x"], {"type": int}), (["y"], {"type": int}))
    add("type", lambda a: type_text(a.text, a.live), "type into the focused field", (["text"], {}),
        (["--live"], {"action": "store_true", "help": "type straight into a desktop terminal, which has no field to check"}))
    add("fill", lambda a: fill([pair.split("=", 1) for pair in a.pairs]), "fill in text fields by their labels",
        (["pairs"], {"nargs": "+", "metavar": "LABEL=TEXT"}))
    add("key", lambda a: (mark(f"Press {a.name}"), shell(f"input keyevent {shlex.quote('KEYCODE_' + a.name.upper())}"), say(f"pressed {a.name}")),
        "press a key of the phone: back, home, enter", (["name"], {}))
    add("reveal", lambda a: reveal(a.label, a.partial), "scroll down, then up, until this text is in view",
        (["label"], {}), (["--partial"], {"action": "store_true", "help": "match part of the text"}))
    add("swipe", lambda a: swipe(a.label, a.direction), "drag this text, to scroll a row or a list",
        (["label"], {}), (["direction"], {"choices": ["left", "right", "up", "down"]}))
    add("wait", lambda a: expect(a.label, a.seconds, a.gone), "wait until this text is on screen",
        (["label"], {}), (["seconds"], {"type": int, "nargs": "?", "default": STEP}),
        (["--gone"], {"action": "store_true", "help": "until it is not"}))
    add("open", lambda a: open_app(), "bring the app to the front")
    add("shot", lambda a: shot(a.name), "save a screenshot and the labels on it", (["name"], {}))
    add("record", lambda a: record_start() if a.action == "start" else record_stop(a.name or "video"), "record the screen",
        (["action"], {"choices": ["start", "stop"]}), (["name"], {"nargs": "?"}))
    add("notifications", cmd_notifications, "list the app's notifications")
    add("authorize", cmd_authorize, "let the key shown on the Add server or Device key screen sign in to the fixture")
    add("logs", cmd_logs, "crashes, then the app's warnings")
    add("herdr", passthrough(lambda *a, **k: fixture().herdr(*a, **k)), "run the herdr CLI in the fixture",
        (["args"], {"nargs": argparse.REMAINDER}))
    add("core", passthrough(lambda *a, **k: fixture().core(*a, **k)), "run the herdr-core CLI in the fixture",
        (["args"], {"nargs": argparse.REMAINDER}))
    add("sh", passthrough(lambda *a, **k: fixture().run("sh", "-c", " ".join(a), **k)), "run a shell command in the fixture's home",
        (["args"], {"nargs": argparse.REMAINDER}))
    return p


if __name__ == "__main__":
    arguments = parser().parse_args()
    RUN = None
    try:
        RUN = Run(arguments.run)
        RUN.log("$ drive " + shlex.join(sys.argv[1:]))
        arguments.function(arguments)
    except Problem as problem:
        print(f"drive: {problem}", file=sys.stderr)
        if RUN:
            RUN.log(f"  FAILED {problem}")
        sys.exit(1)
