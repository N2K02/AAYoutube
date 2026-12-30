#!/usr/bin/env python3
"""Compares how much work one or more builds of AAYoutube cause while doing the same things.

An emulator has no real battery, so this counts what costs battery on a phone: CPU time and thread
wake-ups of the app and its page renderer, in fixed windows, per scenario. YouTube does not play on test
machines, so the video comes from a stand-in page (see standin.py); the numbers compare builds of this
app with each other and say nothing about YouTube's own page.
Usage: power_check.py label=app.apk [label=app.apk ...]
"""
import json
import os
import re
import sys
import time

import standin
from emulator import OUT, CheckFailed, adb, become_root, install, nodes, screenshot, shell, tap, texts, wait_for

PACKAGE = "com.aayoutube.app"
URL = "https://m.youtube.com/watch?v=standin0001"
WINDOW_S = int(os.environ.get("WINDOW_S", "60"))
# Reads every thread of the app, its sandboxed page renderer, and the system parts that draw and decode for it.
SAMPLE = r'''
for p in /proc/[0-9]*; do
  c=$(tr '\0' ' ' < $p/cmdline 2>/dev/null)
  case "$c" in
    com.aayoutube.app*|*webview*sandboxed*|*surfaceflinger*|*media.swcodec*|*mediaserver*|system_server*|*systemui*|*audioserver*)
      for t in $p/task/[0-9]*; do
        s=$(cat $t/stat 2>/dev/null); v=$(grep voluntary_ctxt_switches $t/status 2>/dev/null | head -1 | tr -dc 0-9)
        echo "T|${c%% *}|${p#/proc/}|${t##*/}|$v|$s"
      done;;
  esac
done
'''


def sample():
    rows = {}
    for line in shell(SAMPLE, timeout=90).splitlines():
        if not line.startswith("T|"):
            continue
        _, command, pid, tid, wakes, stat = line.split("|", 5)
        m = re.match(r"\d+ \((.*)\) \S (.*)", stat)
        if not m:
            continue
        fields = m.group(2).split()
        rows[(command, pid, tid)] = (m.group(1), (int(fields[10]) + int(fields[11])) * 10, int(wakes or 0))
    return rows


def group(command):
    if command.startswith(PACKAGE):
        return "app"
    if "sandboxed" in command:
        return "page"
    return command.split("/")[-1].split(":")[0]


def measure(name, seconds=WINDOW_S):
    """CPU milliseconds and wake-ups per second over one window."""
    before, start = sample(), time.time()
    time.sleep(seconds)
    after, took = sample(), time.time() - start
    total, threads = {}, {}
    for key, (thread, cpu, wakes) in after.items():
        old = before.get(key, (thread, 0, 0))
        g = total.setdefault(group(key[0]), [0, 0])
        g[0] += max(0, cpu - old[1])
        g[1] += max(0, wakes - old[2])
        if group(key[0]) in ("app", "page"):
            t = threads.setdefault(group(key[0]) + "/" + re.sub(r"\d+$", "", thread), [0, 0])
            t[0] += max(0, cpu - old[1])
            t[1] += max(0, wakes - old[2])
    result = {g: {"cpu_ms_per_s": round(c / took, 1), "wakes_per_s": round(w / took, 1)} for g, (c, w) in total.items()}
    print(f"-- {name} ({took:.0f} s): " + json.dumps(result), flush=True)
    for thread, (c, w) in sorted(threads.items(), key=lambda x: -x[1][0])[:14]:
        print(f"     {thread:34} {c / took:7.1f} ms/s {w / took:8.1f} wakes/s", flush=True)
    return result


def session():
    """The app's media session line: state and position."""
    text = shell("dumpsys media_session", check=False)
    part = text[text.find("AAYoutube"):] if "AAYoutube" in text else ""
    m = re.search(r"state=PlaybackState \{state=(\w+)(?:\((\d)\))?, position=(\d+)", part)
    return (m.group(1) + (m.group(2) or ""), int(m.group(3))) if m else ("none", 0)


def playing():
    state = session()[0]
    return "PLAYING" in state or state == "3"


def picture_after_return():
    """Seconds until the video is seen again: the stand-in's test picture has many colours, black has one."""
    start = time.time()
    while time.time() - start < 15:
        raw = adb("exec-out", "screencap", binary=True)
        width = int.from_bytes(raw[0:4], "little")
        rows = [raw[16 + 4 * width * y:16 + 4 * width * (y + 1)] for y in range(200, 700, 10)]
        colours = {row[i:i + 3] for row in rows for i in range(0, len(row), 40)}
        if len(colours) > 60:
            print(f"  ok  the picture is back {time.time() - start:.1f} s after the screen came on", flush=True)
            return
        time.sleep(0.3)
    raise CheckFailed("the picture did not come back after the screen was off")


def silences():
    """Every time the app itself saw the sound stop, from its log, in seconds."""
    found, since = [], None
    for line in shell("logcat -d -v epoch | grep AAYouTube-PLAYBACK", check=False).splitlines():
        m = re.search(r"^\s*(\d+\.\d+).*transition (\S+) -> (\S+)", line)
        if not m:
            continue
        if m.group(2) == "playing" and m.group(3) == "recovering":
            since = float(m.group(1))
        elif m.group(3) == "playing" and since:
            found.append(round(float(m.group(1)) - since, 2))
            since = None
    return found


def unseen(label):
    """What the app logged about the hidden video. The new build must end with the decoder stopped."""
    lines = re.findall(r"Unseen video[^\n]*", shell("logcat -d | grep AAYouTube-POWER", check=False))
    print("unseen:", lines)
    print("sound stopped for (s):", silences())
    if label == "after" and (not lines or "decoding stopped" not in lines[-1]):
        raise CheckFailed(f"the unseen video is still decoded: {lines}")


def on_screen(read=texts):
    """What can be read now; nothing while the page moves too much to be read."""
    try:
        return read()
    except (CheckFailed, OSError, SyntaxError):
        return []


def start_video():
    """Playing, or one more try the way a person would: the play key, then YouTube's own button."""
    if playing():
        return True
    shell("input keyevent KEYCODE_MEDIA_PLAY")
    time.sleep(4)
    if not playing():
        for label in ("Play", "Tap to unmute"):
            hit = [n for n in on_screen(nodes) if n[0] == label]
            if hit:
                shell(f"input tap {hit[0][1]} {hit[0][2]}")
                break
        time.sleep(3)
    return playing()


def open_lyrics(label):
    """The page holds still while paused, so the button can be found."""
    shell("input keyevent KEYCODE_MEDIA_PAUSE")
    time.sleep(3)
    shell("input swipe 540 1900 540 1850 200")  # any touch shows the menu over the video
    try:
        # Before the first tap the button can already say "Hide lyrics": the last choice is remembered.
        _, x, y = wait_for("the lyrics button", lambda: next(
            (n for n in on_screen(nodes) if n[0] in ("Show lyrics", "Hide lyrics")), None), 30)
        shell(f"input tap {x} {y}")
        return True
    except CheckFailed:
        print("no lyrics button:", on_screen())
        print(shell("logcat -d | grep -iE 'LYRICS' | tail -12", check=False))
        return False
    finally:
        shell("input keyevent KEYCODE_MEDIA_PLAY")
        time.sleep(8)
        screenshot(f"{label}-lyrics")


def busiest(name, seconds=12):
    """Where the app's two drawing threads spend their time, by function."""
    pid = shell(f"pidof {PACKAGE}", check=False).split()[0]
    render = shell(f"grep -l RenderThread /proc/{pid}/task/*/comm | head -1", check=False).split("/")
    threads = [("main thread", pid)] + ([("RenderThread", render[4])] if len(render) > 4 else [])
    for title, tid in threads:
        out = shell(f"simpleperf record -t {tid} -e cpu-clock -f 1000 -g --duration {seconds} -o /data/local/tmp/p.data >/dev/null 2>&1; "
                    "simpleperf report -i /data/local/tmp/p.data --children --sort symbol 2>&1 | grep -v '^$' | cut -c1-170 | head -75", check=False, timeout=180)
        print(f"== {name}, {title}\n{out}", flush=True)


def small(label):
    """The same video full size, in the small window, and at Home with no window at all."""
    out = {"watching": measure("watching", 30)}
    print(shell(f"dumpsys gfxinfo {PACKAGE} reset >/dev/null; sleep 10; dumpsys gfxinfo {PACKAGE} | grep -E 'Total frames|Janky|percentile' | head -8", check=False))
    shell("input keyevent KEYCODE_HOME")
    time.sleep(8)
    screenshot(f"{label}-small")
    if "mIsInPictureInPictureMode=true" not in shell("dumpsys activity activities", check=False) and \
            "pinned" not in shell("dumpsys activity activities", check=False):
        raise CheckFailed("no small window")
    out["small"] = measure("small window", 40)
    print(shell(f"dumpsys gfxinfo {PACKAGE} reset >/dev/null; sleep 10; dumpsys gfxinfo {PACKAGE} | grep -E 'Total frames|Janky|percentile' | head -8", check=False))
    busiest("small window")
    return out


def use(label, apk):
    print(f"===== {label}", flush=True)
    install(apk, PACKAGE)
    standin.send_here(PACKAGE)
    shell(f"pm grant {PACKAGE} android.permission.POST_NOTIFICATIONS", check=False)
    # A slow test machine makes the launcher answer late; its dialog would cover the app.
    shell("settings put global hide_error_dialogs 1; input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; svc power stayon false; settings put system screen_off_timeout 1800000", check=False)
    # The menu over the video stays, so that its lyrics button can be found.
    data = f"/data/data/{PACKAGE}"
    shell(f"""mkdir -p {data}/shared_prefs
      echo '<map><int name="topMenuTimeoutSeconds" value="{5 if os.environ.get("QUICK") == "small" else 0}" /><boolean name="autoPip" value="{str(os.environ.get("QUICK") == "small").lower()}" /></map>' > {data}/shared_prefs/aay_features.xml
      chown -R $(stat -c %u:%g {data}) {data}/shared_prefs; restorecon -R {data}/shared_prefs""")
    # The first-start question is answered before a video plays: a playing page cannot be read.
    shell(f"am start -W -n {PACKAGE}/.MainActivity")
    time.sleep(6)
    if any("Not now" == t for t in on_screen()):
        tap("Not now")
    shell(f"am start -W -a android.intent.action.VIEW -d '{URL}' -n {PACKAGE}/.MainActivity")
    time.sleep(15)
    try:
        wait_for("the video plays", start_video, 60, 4)
    except CheckFailed:
        screenshot(f"{label}-not-playing")
        print("screen:", on_screen())
        standin.explain(PACKAGE)
        print(shell("logcat -d | grep -E 'AAYouTube' | tail -60", check=False))
        raise
    time.sleep(25)
    screenshot(f"{label}-playing")
    if os.environ.get("QUICK") == "small":
        return small(label)
    out = {}
    out["watching"] = measure("watching, screen on", int(os.environ.get("WATCH_S", "60")))
    shell("input keyevent KEYCODE_HOME")
    time.sleep(60)
    out["other_app"] = measure("behind another app, screen on", 45)
    print("session:", session(), re.findall(r"Unseen video[^\n]*", shell("logcat -d | grep AAYouTube-POWER", check=False)))
    shell(f"am start -W -n {PACKAGE}/.MainActivity")
    time.sleep(20)
    out["watching_again"] = measure("watching again", 30)
    shell("input keyevent KEYCODE_SLEEP")
    time.sleep(4)
    out["screen_off_start"] = measure("screen off, first minute", 45)
    print("session:", session())
    time.sleep(60)  # test builds first look at the page without the saving
    out["screen_off"] = measure("screen off, later")
    print("session:", session())
    unseen(label)
    shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
    picture_after_return()
    screenshot(f"{label}-back-after-screen-off")
    time.sleep(8)
    if os.environ.get("QUICK") != "true" and open_lyrics(label):
        out["lyrics"] = measure("lyrics open, screen on", 45)
        shell("input keyevent KEYCODE_SLEEP")
        time.sleep(75)
        out["lyrics_off"] = measure("lyrics open, screen off, later", 45)
        print("session:", session())
        shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
        time.sleep(6)
        screenshot(f"{label}-lyrics-after-screen-off")
        shell("input keyevent KEYCODE_MEDIA_PAUSE")
        time.sleep(3)
        print("after the lyrics:", session(), on_screen())
    print(shell("logcat -d | grep -E 'AAYouTube-(PERF|HEALTH|POWER|PLAYBACK|VIEW|LYRICS)|\\[aay\\]|\\[standin\\]' | tail -90", check=False))
    shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
    return out


if __name__ == "__main__":
    results = {}
    become_root()
    print(shell("dumpsys package com.google.android.webview | grep -m1 versionName; logcat -G 8M", check=False))
    standin.start()
    for item in sys.argv[1:]:
        name, apk_path = item.split("=", 1)
        results[name] = use(name, apk_path)
    with open(os.path.join(OUT, "power.json"), "w") as f:
        json.dump(results, f, indent=1)
    print("RESULT " + json.dumps(results))
    labels = list(results)
    for scenario in results[labels[0]]:
        for part in ("app", "page"):
            cells = [results[x].get(scenario, {}).get(part, {}) for x in labels]
            print(f"{scenario:18}{part:6}" + "   ".join(
                f"{x}: {c.get('cpu_ms_per_s', 0):7.1f} ms/s {c.get('wakes_per_s', 0):7.1f} wakes/s" for x, c in zip(labels, cells)))
