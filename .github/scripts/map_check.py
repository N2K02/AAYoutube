#!/usr/bin/env python3
"""The map card over the car's video, with a stand-in for Android Auto and another app that draws a moving map.

It answers Android's own question as a person does, and looks at the car's screen in every step.
Usage: map_check.py app.apk map.apk
"""
import base64
import io
import re
import sys
import time

from PIL import Image

import standin
from emulator import CheckFailed, adb, become_root, install, nodes, ok, screenshot, sdk, shell, texts, wait_for
from power_check import PACKAGE, playing
from sound_check import begin, key, place

MAP = "com.example.standinmap"
FILE = f"/sdcard/Android/data/{PACKAGE}/files/car.png"
BLUE, GREEN = (26, 115, 232), (0, 121, 97)  # the map's route and its banner
PROBLEMS = []


def expect(good, what):
    print(("  ok  " if good else "  PROBLEM ") + what, flush=True)
    if not good:
        PROBLEMS.append(what)


def car(**extras):
    shell(f"am broadcast -n {PACKAGE}/.CarStandIn " + " ".join(f"--ez {k} {str(v).lower()}" for k, v in extras.items()))


def shot(name):
    """The car's screen. In the log too: the runner's files cannot be fetched from everywhere."""
    shell(f"rm -f {FILE}")
    car(shot=True)
    wait_for(f"picture of the car: {name}", lambda: "yes" in shell(f"[ -f {FILE} ] && echo yes", check=False), 15, 0.5)
    picture = Image.open(io.BytesIO(adb("exec-out", "cat", FILE, binary=True))).convert("RGB")
    out = io.BytesIO()
    picture.save(out, "JPEG", quality=80)
    text = base64.b64encode(out.getvalue()).decode()
    print(f"SHEET {name} {picture.size}")
    for i in range(0, len(text), 4000):
        print(f"IMG {name} {text[i:i + 4000]}")
    return picture


def box(picture, colour=GREEN):
    """Where the map's banner is on the car's screen, or None."""
    small = picture.resize((picture.width // 2, picture.height // 2), Image.NEAREST)
    pixels = small.load()
    at = [(x, y) for y in range(small.height) for x in range(small.width) if all(abs(a - b) < 14 for a, b in zip(pixels[x, y], colour))]
    if len(at) < 150:
        return None
    xs, ys = sorted(p[0] for p in at), sorted(p[1] for p in at)
    cut = len(at) // 50
    return tuple(2 * v for v in (xs[cut], ys[cut], xs[-1 - cut], ys[-1 - cut]))


def share():
    """Android's question, answered for one app. Its words differ from version to version."""
    open_map()  # it already runs, as a map that guides somebody does
    time.sleep(2)
    shell(f"am start -n {PACKAGE}/.MapShareActivity")
    time.sleep(4)
    screenshot("question")
    for step in range(8):
        seen = nodes()
        print("    question:", [n[0] for n in seen][:14], flush=True)
        words = {n[0]: n for n in seen}
        def press(*names):
            for name in names:
                if name in words:
                    shell(f"input tap {words[name][1]} {words[name][2]}")
                    time.sleep(2.5)
                    return True
            return False
        if press("A map"):
            return
        if "Share entire screen" in words or "Entire screen" in words:
            if not press("Share one app", "A single app"):
                press("Share entire screen", "Entire screen")
            continue
        if not press("Next", "Start now", "Start", "Share app", "Share screen", "Continue", "Share"):
            time.sleep(2)
    raise CheckFailed("the question was not answered")


def noted():
    return "Show your map" in shell("dumpsys notification --noredact", check=False)


def map_in_front():
    return MAP in shell("dumpsys activity activities | grep -m1 topResumedActivity", check=False)


def open_map():
    """As its icon does."""
    print("    " + shell(f"am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n {MAP}/.MapActivity", check=False).strip().replace("\n", " "), flush=True)


def said(pattern):
    return re.findall(pattern, shell("logcat -d -s AAYouTube-MAP", check=False))


def processor(seconds=20):
    """Processor time of the app and of Android's drawing in ms a second, and how far the video fell behind (minus) meanwhile."""
    def read():
        pids = {"app": shell(f"pidof {PACKAGE}").split()[0], "drawing": shell("pidof surfaceflinger").split()[0]}
        return {k: sum(int(n) for n in shell(f"cat /proc/{p}/stat").rsplit(")", 1)[1].split()[11:13]) for k, p in pids.items()}
    before, start, at = read(), time.time(), place()
    time.sleep(seconds)
    after, took, then = read(), time.time() - start, place()
    return {k: round(10 * (after[k] - before[k]) / took) for k in before}, None if at is None or then is None else then - at


def main(apk, map_apk):
    install(apk, PACKAGE)
    adb("install", "-r", map_apk)
    if sdk() >= 37:
        shell(f"am compat disable DEFAULT_ENABLE_CERTIFICATE_TRANSPARENCY {PACKAGE}; am compat disable 407952621 {PACKAGE}", check=False)
    standin.send_here(PACKAGE)
    shell(f"pm grant {PACKAGE} android.permission.POST_NOTIFICATIONS; settings put global hide_error_dialogs 1; svc power stayon true", check=False)

    print("== switched off, nothing of it is there", flush=True)
    begin(autoPip=False, topMenuTimeoutSeconds=3)
    car(on=True)
    time.sleep(14)
    expect(not said("."), "no line of the map card in the log")
    expect("Show your map" not in shell("dumpsys notification --noredact", check=False), "nothing is asked")
    expect(box(shot("off")) is None, "no map on the car's screen")
    car(on=False)
    time.sleep(4)

    print("== switched on, but no video in the car", flush=True)
    begin(autoPip=False, topMenuTimeoutSeconds=3, mapCard=True)
    shell("logcat -c")
    time.sleep(8)
    expect(not noted(), "a video on the phone alone asks for no map")
    shell(f"am start -n {PACKAGE}/.MapShareActivity")
    time.sleep(3)
    expect(bool(said("sharing not asked")) and not said("sharing asked"), "Android's question stays away")

    print("== a video in the car, the phone asks", flush=True)
    car(on=True)
    wait_for("a note on the phone", noted, 30)
    car(on=False)
    time.sleep(5)
    expect(not noted(), "the note goes with the car's screen")
    car(on=True)
    wait_for("the note is back with the video", noted, 30)
    expect(box(shot("asked")) is None, "no empty card while nothing is shared")
    open_map()  # the phone shows the same as it does later, so that only the card makes the difference
    time.sleep(10)
    without, usual = processor()

    print("== one app is shared", flush=True)
    share()
    wait_for("sharing started", lambda: said("sharing started"), 15)
    wait_for("the card is there", lambda: said("card shown"), 15)
    expect("Show your map" not in shell("dumpsys notification --noredact", check=False), "the note is gone")
    time.sleep(5)
    first = shot("map")
    at = box(first)
    print("    banner at", at, flush=True)
    expect(at is not None, "the map is on the car's screen")
    expect(playing(), "the video plays on")
    with_card, drift = processor()
    if usual is not None and drift is not None:
        # This machine has no graphics chip and falls behind now and then, also without the card.
        expect(drift > usual - 400, f"the video keeps its time: {drift:.0f} ms in 20 s, without the card {usual:.0f} ms")
    print(f"RESULT processor ms a second: without the card {without}, with it {with_card}", flush=True)
    print("    " + str(said(r"map pictures a second: [\d.]+|shared window \S+|card picture \S+")), flush=True)
    expect(box(shot("moves"), BLUE) is not None, "the route is seen")

    print("== moved, resized and closed on the car's screen", flush=True)
    screens = re.findall(r"WebView created display=(\d+) directCarContext=true", shell("logcat -d -s AAYouTube-VIEW", check=False))
    display = screens[-1] if screens else None
    print("    car display", display, flush=True)
    if at and display:
        x, y = (at[0] + at[2]) // 2, at[3] + 60
        shell(f"input -d {display} swipe {x} {y} {x + 500} {y - 150} 600")
        time.sleep(3)
        moved = box(shot("moved"))
        expect(moved is not None and moved[0] > at[0] + 200, f"dragged: {at} to {moved}")
        expect(playing(), "a drag on the card is not one for the video")
        if moved:
            x, y = (moved[0] + moved[2]) // 2, moved[3] + 60
            shell(f"input -d {display} tap {x} {y}")
            time.sleep(1.5)
            shot("buttons")
            x, y = moved[2] - 2, moved[1] + 342  # the lower right corner
            shell(f"input -d {display} swipe {x} {y} {x - 40} {y - 90} 600")
            time.sleep(3)
            smaller = box(shot("smaller"))
            expect(smaller is not None and smaller[2] - smaller[0] < moved[2] - moved[0] - 6, f"made smaller: {moved} to {smaller}")
    else:
        expect(False, "the car's display was not found")

    print("== the map goes behind another app and comes back", flush=True)
    # Not with the Home key: after the presses above it would go to the car's screen.
    shell("am start -W -a android.intent.action.MAIN -c android.intent.category.HOME")
    time.sleep(4)
    expect(bool(said("is not seen on the phone")), "Android says that the map is not seen")
    expect(box(shot("behind")) is None, "the card is hidden, without an empty frame")
    expect(playing(), "the video plays on")
    open_map()
    time.sleep(5)
    expect(box(shot("back")) is not None, "the card is back with the map")

    print("== the car's window is made anew", flush=True)
    car(on=False)
    time.sleep(4)
    car(on=True)
    time.sleep(12)
    expect(box(shot("again")) is not None, "the same sharing goes on")

    print("== the map app is closed", flush=True)
    before = len(said("asks on the phone"))
    shell(f"am force-stop {MAP}")
    time.sleep(8)
    print("    " + str(said(r"sharing stopped.*")), flush=True)
    expect(not map_in_front() and not shell(f"pidof {MAP}", check=False).strip(), "it stays closed")
    expect(not noted() and len(said("asks on the phone")) == before, "and isn't asked for again")
    expect(playing(), "the video plays on")
    share()  # the user's own wish, as with the button in Settings
    wait_for("shared again", lambda: len(said("sharing started")) > 1, 15)

    print("== the phone locks", flush=True)
    shell("locksettings set-pin 1234; svc power stayon false")
    key("POWER")
    time.sleep(10)
    print("    " + str(said(r"sharing stopped.*")), flush=True)
    if sdk() >= 36:  # Android 15 only hides the app, up to its first quarterly release
        expect(bool(said(r"sharing stopped: Android")), "Android ended the sharing")
    expect(playing(), "the video plays on")
    locked = box(shot("locked"))
    expect(locked is None, "no card for a locked phone")
    crash = shell("logcat -d -b crash", check=False)
    expect(PACKAGE not in crash, "no crash")
    print(shell("logcat -d -s AAYouTube-MAP | cut -c1-200", check=False), flush=True)


if __name__ == "__main__":
    become_root()
    print("Android", sdk(), shell("logcat -G 16M; pm list packages | grep -iE 'maps|waze'", check=False))
    standin.SIZE, standin.RATE, standin.FPS, standin.SECONDS = "1280x720", "1500k", 30, 900
    standin.start()
    try:
        main(*sys.argv[1:3])
    except CheckFailed:
        screenshot("failure")
        print("screen:", texts())
        print(shell("logcat -d | grep -E 'AAYouTube|MediaProjection|ContentRecorder|AndroidRuntime' | cut -c1-240 | tail -120", check=False, timeout=60))
        raise
    if PROBLEMS:
        print(shell("logcat -d | grep -E 'AAYouTube|MediaProjection|ContentRecorder|AndroidRuntime' | cut -c1-240 | tail -120", check=False, timeout=60))
        raise CheckFailed("; ".join(PROBLEMS))
