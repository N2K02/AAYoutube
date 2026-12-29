#!/usr/bin/env python3
"""Records the emulator's sound while the app moves to and from the background, and measures the gaps.

The stand-in video (standin.py) has a steady tone, so every stretch without it is a gap that would be
heard. "nothing" is the control: gaps in it come from the slow test machine.
Usage: sound_check.py label=app.apk [label=app.apk ...]
"""
import array
import json
import math
import os
import re
import socket
import subprocess
import sys
import threading
import time

import standin
from emulator import OUT, CheckFailed, adb, become_root, install, screenshot, shell
from power_check import PACKAGE, URL, on_screen, playing, start_video, tap

RATE = 48000
FRAME = 4  # 16 bits, two channels
STEP = RATE // 200  # 5 ms
HEARD_MS = 20
SERVER = os.path.join(os.environ.get("RUNNER_TEMP", "/tmp"), "scrcpy-server")


class Listener(threading.Thread):
    """Everything Android plays, as it arrives from scrcpy's server."""

    def __init__(self):
        super().__init__(daemon=True)
        self.data, self.stalls, self.lock = bytearray(), [], threading.Lock()
        adb("push", SERVER, "/data/local/tmp/scrcpy-server.jar")
        adb("forward", "tcp:27183", "localabstract:scrcpy")
        self.log = open(os.path.join(OUT, "scrcpy.txt"), "w+")
        self.server = subprocess.Popen(
            ["adb", "shell", "CLASSPATH=/data/local/tmp/scrcpy-server.jar app_process / com.genymobile.scrcpy.Server 3.3.4"
             " tunnel_forward=true video=false control=false audio_source=output audio_codec=raw raw_stream=true"
             " cleanup=false"], stdout=self.log, stderr=subprocess.STDOUT)
        for _ in range(40):
            self.socket = socket.create_connection(("127.0.0.1", 27183))
            self.socket.settimeout(2)
            try:
                first = self.socket.recv(65536)
            except socket.timeout:
                first = b""
            if first:
                self.data += first
                break
            self.socket.close()
            time.sleep(0.5)
        else:
            self.log.seek(0)
            raise CheckFailed("no sound arrives: " + self.log.read()[-1500:])
        self.socket.settimeout(None)
        self.start()

    def run(self):
        last = time.time()
        while chunk := self.socket.recv(65536):
            now = time.time()
            with self.lock:
                self.data += chunk
                if now - last > 0.15:
                    self.stalls.append((now, int((now - last) * 1000)))
            last = now


def silent_stretches(samples):
    """Stretches of 20 ms and more without the tone, as (second, milliseconds). None without any tone."""
    level = [math.sqrt(sum(s * s for s in samples[i:i + STEP]) / STEP) for i in range(0, len(samples) - STEP, STEP)]
    loud = sorted(level)[int(len(level) * 0.9)] if level else 0
    if loud < 5:
        return None
    found, start = [], None
    for i, value in enumerate(level + [loud]):
        if value < loud * 0.1:
            start = i if start is None else start
        elif start is not None:
            if (i - start) * 5 >= HEARD_MS:
                found.append((round(start * 0.005, 1), (i - start) * 5))
            start = None
    return found


class Recording:
    """What is played from now on."""

    def __init__(self):
        self.began, self.start = time.time(), len(LISTENER.data) // FRAME * FRAME

    def gaps(self):
        seconds = time.time() - self.began
        with LISTENER.lock:
            raw = bytes(LISTENER.data[self.start:])
            self.stalls = [(round(at - self.began, 1), ms) for at, ms in LISTENER.stalls if at > self.began]
        samples = array.array("h", raw[:len(raw) // FRAME * FRAME])[::2]
        self.missing = int((seconds - len(samples) / RATE) * 1000)
        self.loudest = max(samples, default=0)
        return silent_stretches(samples)


PROBLEMS = []


def explain_silence():
    print(shell("dumpsys audio | grep -iE 'STREAM_MUSIC' -A6 | head -12; dumpsys media.audio_flinger | grep -iE 'Output thread|Standby|frames written|write errors|HAL|Tracks' | head -40",
                check=False))


def key(name):
    shell(f"input keyevent KEYCODE_{name}")


def home():
    key("HOME")


def back_to_app():
    shell(f"am start -W -n {PACKAGE}/.MainActivity")


def wake():
    shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")


def features(**values):
    """The app's own settings, written while it is stopped."""
    data = f"/data/data/{PACKAGE}"
    rows = "".join(f'<boolean name="{k}" value="{str(v).lower()}" />' if isinstance(v, bool)
                   else f'<int name="{k}" value="{v}" />' for k, v in values.items())
    shell(f"""mkdir -p {data}/shared_prefs
      echo '<map>{rows}</map>' > {data}/shared_prefs/aay_features.xml
      chown -R $(stat -c %u:%g {data}) {data}/shared_prefs; restorecon -R {data}/shared_prefs""")


def nothing():
    time.sleep(20)


def screen_off():
    key("SLEEP")
    time.sleep(32)


def screen_on_locked():
    key("WAKEUP")
    time.sleep(6)


def unlock():
    wake()
    time.sleep(8)


def go_home():
    home()
    time.sleep(70)


def return_from_home():
    back_to_app()
    time.sleep(8)


def other_app():
    shell("am start -W -a android.settings.SETTINGS")
    time.sleep(12)


def off_behind_other_app():
    key("SLEEP")
    time.sleep(12)
    wake()
    time.sleep(3)
    back_to_app()
    time.sleep(8)


def quick_switches():
    for _ in range(6):
        home()
        time.sleep(1.2)
        back_to_app()
        time.sleep(1.2)
    time.sleep(5)


def quick_screen():
    for _ in range(4):
        key("SLEEP")
        time.sleep(4)
        wake()
        time.sleep(3)


def next_video_unseen():
    home()
    time.sleep(12)
    key("MEDIA_NEXT")
    time.sleep(35)


def network_change():
    shell("svc wifi disable")
    time.sleep(10)
    shell("svc wifi enable")
    time.sleep(12)


def after_call():
    """Only the time after the call counts: the phone rings and takes the sound itself."""
    back_to_app()
    time.sleep(5)


def mini_player():
    shell("input swipe 540 450 540 1500 250")
    time.sleep(8)
    screenshot("mini")
    home()
    time.sleep(8)
    back_to_app()
    time.sleep(5)


def floating():
    home()
    time.sleep(10)
    screenshot("floating")


def floating_screen_off():
    key("SLEEP")
    time.sleep(15)
    wake()
    time.sleep(5)


def floating_back():
    back_to_app()
    time.sleep(8)


def leave_while_starting():
    """The next video has not played yet when the app is left."""
    key("MEDIA_NEXT")
    time.sleep(0.2)
    home()
    time.sleep(38)


GROUPS = {
    "screen": [nothing, screen_off, screen_on_locked, unlock, quick_screen, other_app, off_behind_other_app],
    "home": [nothing, go_home, return_from_home, quick_switches, network_change, mini_player],
    "next": [nothing, next_video_unseen, return_from_home, leave_while_starting, return_from_home],
    "call": [nothing],
    "floating": [nothing, floating, floating_screen_off, floating_back],
}
# The unseen video is decoded no more by the end of these.
STOPS = [screen_off, go_home, next_video_unseen, leave_while_starting]


def begin(**settings):
    shell(f"am force-stop {PACKAGE}")
    features(topMenuTimeoutSeconds=0, **settings)
    wake()
    shell(f"am start -W -n {PACKAGE}/.MainActivity")
    time.sleep(5)
    if "Not now" in on_screen():
        tap("Not now")
    shell(f"am start -W -a android.intent.action.VIEW -d '{URL}' -n {PACKAGE}/.MainActivity")
    time.sleep(12)
    if not (playing() or start_video()):
        standin.explain(PACKAGE)
        raise CheckFailed("the video does not play")
    time.sleep(8)


def call(label):
    """A phone call that rings for 6 s: how long until the sound is back after it."""
    recording = Recording()
    adb("emu", "gsm", "call", "5551234")
    time.sleep(6)
    adb("emu", "gsm", "cancel", "5551234")
    ended = time.time()
    # Android itself needs a while to let go of the sound after a call: that part is not the app's.
    free = None
    while time.time() - ended < 30:
        if free is None and "Phone_Ring_And_Calls" not in shell("dumpsys audio | sed -n '/Audio Focus stack/,/^$/p'", check=False) \
                and "mode (internal) = MODE_NORMAL" in shell("dumpsys audio", check=False):
            free = time.time() - ended
        if free is not None and playing():
            break
        time.sleep(0.3)
    back = time.time() - ended
    time.sleep(8)
    gaps = recording.gaps()
    if free is None or back - free > 5:
        print(shell("dumpsys audio | grep -iE 'mode|focus' | tail -40; dumpsys telecom | grep -iE 'state|TC@' | tail -25", check=False))
    print(f"  {label:8} call for 6 s: Android gives the sound back after {free if free is None else round(free, 1)} s, playing again after {back:.1f} s; silent stretches {gaps} {recording.stalls}", flush=True)
    return gaps


def use(label, apk):
    print(f"===== {label}", flush=True)
    install(apk, PACKAGE)
    standin.send_here(PACKAGE)
    shell(f"pm grant {PACKAGE} android.permission.POST_NOTIFICATIONS; settings put global hide_error_dialogs 1; "
          "svc power stayon false; settings put system screen_off_timeout 1800000; cmd media_session volume --stream 3 --set 15", check=False)
    result = {}
    for name, steps in GROUPS.items():
        if os.environ.get("SOUND") in GROUPS and os.environ["SOUND"] != name:
            continue
        begin(autoPip=name == "floating")
        for step in steps:
            shell(f"log -t CHECK 'step {step.__name__}'")
            recording = Recording()
            step()
            gaps = recording.gaps()
            title = ("floating: " if name == "floating" else "") + step.__name__.replace("_", " ")
            if title in result:
                title += " (2)"
            result[title] = gaps
            if step in STOPS:
                states = re.findall(r"Unseen video: (.*)", shell("logcat -d -s AAYouTube-POWER", check=False))
                print(f"  {label:8} {title:32} at the end: {states[-1] if states else 'never hidden'}", flush=True)
                if label == "after" and (not states or states[-1].strip() != "hidden, decoding stopped"):
                    PROBLEMS.append(f"{title}: the unseen video is still decoded")
            shown = "no sound at all" if gaps is None else f"longest {max([g[1] for g in gaps], default=0)} ms  {gaps}"
            shown += f"  arrived late {recording.stalls}, loudest {recording.loudest}, {recording.missing} ms less than the clock"
            print(f"  {label:8} {title:32} {shown}", flush=True)
            if gaps is None:
                screenshot(f"{label}-silent-{step.__name__}")
                if step is nothing:
                    explain_silence()
                    raise CheckFailed("nothing can be measured without a tone")
        if name == "call":
            result["call"] = call(label)
    print(shell("logcat -d | grep -E 'CHECK|AAYouTube-(POWER|PLAYBACK|PLAY|FOCUS|JS|VIEW)' | tail -400", check=False, timeout=60))
    return result


if __name__ == "__main__":
    become_root()
    print(shell("dumpsys package com.google.android.webview | grep -m1 versionName; logcat -G 16M", check=False))
    # A small picture: decoding a big one keeps this machine too busy to play sound without gaps.
    standin.SIZE, standin.RATE = "426x240", "100k"
    standin.FPS = 60 if os.environ.get("SOUND") == "next" else 10
    standin.start()
    LISTENER = Listener()
    results, failure = {}, None
    for item in sys.argv[1:]:
        name, path = item.split("=", 1)
        shell("logcat -c", check=False)
        try:
            results[name] = use(name, path)
        except CheckFailed as error:
            failure = error
            print(f"{name}: {error}")
            print(shell("logcat -d | grep -E 'CHECK|AAYouTube' | tail -150", check=False, timeout=60))
    print("RESULT " + json.dumps(results))
    longest = lambda gaps: "silent" if gaps is None else max([g[1] for g in gaps], default=0)
    for step in max(results.values(), key=len, default={}):
        print(f"{step:34}" + "".join(f"{label}: {longest(r[step]) if step in r else '-':>7} ms   " for label, r in results.items()))
    for problem in PROBLEMS:
        print(f"PROBLEM {problem}")
    if failure or PROBLEMS:
        raise failure or CheckFailed("; ".join(PROBLEMS))
