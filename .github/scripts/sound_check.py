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
import socket
import subprocess
import sys
import threading
import time

import standin
from emulator import OUT, CheckFailed, adb, become_root, install, screenshot, shell
from power_check import PACKAGE, URL, on_screen, playing, start_video, tap

RATE = 44100
FRAME = 4  # 16 bits, two channels
STEP = RATE // 200  # 5 ms
HEARD_MS = 20
SOUND = os.path.join(os.environ.get("RUNNER_TEMP", "/tmp"), "sound.wav")


def emulator_command(line):
    with socket.create_connection(("127.0.0.1", 4446), timeout=10) as monitor:
        time.sleep(0.3)
        monitor.sendall((line + "\n").encode())
        time.sleep(0.7)
        return monitor.recv(65536).decode(errors="replace")


def silent_stretches(samples):
    """Stretches of 20 ms and more without the tone, as (second, milliseconds). None without any tone."""
    level = [math.sqrt(sum(s * s for s in samples[i:i + STEP]) / STEP) for i in range(0, len(samples) - STEP, STEP)]
    loud = sorted(level)[int(len(level) * 0.9)] if level else 0
    if loud < 50:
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
    """The part of the emulator's sound file written from now on. The file stands still while nothing plays."""

    def __init__(self):
        self.start = os.path.getsize(SOUND)
        self.began = time.time()
        self.stalls, self.on = [], True
        self.watcher = threading.Thread(target=self.watch)
        self.watcher.start()

    def watch(self):
        size, since = self.start, time.time()
        while self.on:
            time.sleep(0.01)
            now = os.path.getsize(SOUND)
            if now != size:
                self.stalled(since)
                size, since = now, time.time()
        self.stalled(since)

    def stalled(self, since):
        ms = int((time.time() - since) * 1000)
        if ms >= 150:
            self.stalls.append((round(since - self.began, 1), ms))

    def gaps(self):
        self.on = False
        self.watcher.join()
        seconds = time.time() - self.began
        with open(SOUND, "rb") as f:
            f.seek(44 + (self.start - 44) // FRAME * FRAME if self.start > 44 else 44)
            raw = f.read()
        samples = array.array("h", raw[:len(raw) // FRAME * FRAME])[::2]
        self.missing = int((seconds - len(samples) / RATE) * 1000)
        return silent_stretches(samples)


def explain_silence():
    print(emulator_command("info capture"))
    print(subprocess.run(f"ls -la {SOUND}; grep -iE 'audio|wav' $RUNNER_TEMP/emulator.log | head", shell=True,
                         capture_output=True, text=True).stdout)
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
    time.sleep(25)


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


FIRST = [nothing, screen_off, screen_on_locked, unlock, go_home, return_from_home, other_app, off_behind_other_app,
         quick_switches, quick_screen, network_change, mini_player, next_video_unseen, return_from_home]
FLOATING = [nothing, floating, floating_screen_off, floating_back]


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
    while time.time() - ended < 30 and not playing():
        time.sleep(0.3)
    back = time.time() - ended
    time.sleep(8)
    gaps = recording.gaps()
    print(f"  {label:8} call for 6 s: playing again {back:.1f} s after it; silent stretches {gaps} {recording.stalls}", flush=True)
    return gaps


def use(label, apk):
    print(f"===== {label}", flush=True)
    install(apk, PACKAGE)
    standin.send_here(PACKAGE)
    shell(f"pm grant {PACKAGE} android.permission.POST_NOTIFICATIONS; settings put global hide_error_dialogs 1; "
          "svc power stayon false; settings put system screen_off_timeout 1800000; media volume --stream 3 --set 15", check=False)
    result = {}
    for name, steps, settings in (("full", FIRST, {"autoPip": False}), ("floating", FLOATING, {"autoPip": True})):
        if os.environ.get("SOUND") in ("full", "floating") and os.environ["SOUND"] != name:
            continue
        begin(**settings)
        for step in steps:
            shell(f"log -t CHECK 'step {step.__name__}'")
            recording = Recording()
            step()
            gaps = recording.gaps()
            title = ("floating: " if name == "floating" else "") + step.__name__.replace("_", " ")
            if title in result:
                title += " (2)"
            result[title] = gaps if gaps is None else gaps + recording.stalls
            shown = "no sound at all" if gaps is None else f"longest {max([g[1] for g in gaps], default=0)} ms  {gaps}"
            shown += f"  file stood still {recording.stalls}, {recording.missing} ms less than the clock"
            print(f"  {label:8} {title:32} {shown}", flush=True)
            if gaps is None:
                screenshot(f"{label}-silent-{step.__name__}")
                if step is nothing:
                    explain_silence()
                    raise CheckFailed("nothing can be measured without a tone")
        if name == "full":
            result["call"] = call(label)
    print(shell("logcat -d | grep -E 'CHECK|AAYouTube-(POWER|PLAYBACK|PLAY|FOCUS|JS|VIEW)' | tail -400", check=False, timeout=60))
    return result


if __name__ == "__main__":
    become_root()
    print(shell("dumpsys package com.google.android.webview | grep -m1 versionName; logcat -G 16M", check=False))
    standin.start()
    print(emulator_command(f"wavcapture {SOUND} {RATE} 16 2"))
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
    if failure:
        raise failure
