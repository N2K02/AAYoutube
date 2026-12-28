#!/usr/bin/env python3
"""Compares how much work one or more builds of AAYoutube cause while doing the same things.

An emulator has no real battery, so this counts what costs battery on a phone: CPU time and thread
wake-ups of the app and its page renderer, in fixed windows, per scenario.
Usage: power_check.py <video url> label=app.apk [label=app.apk ...]
"""
import json
import os
import re
import sys
import time

from emulator import OUT, CheckFailed, become_root, install, nodes, screenshot, shell, tap, texts, wait_for

PACKAGE = "com.aayoutube.app"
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


def use(label, apk, url):
    print(f"===== {label}", flush=True)
    install(apk, PACKAGE)
    become_root()
    shell(f"pm grant {PACKAGE} android.permission.POST_NOTIFICATIONS", check=False)
    shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; svc power stayon false; settings put system screen_off_timeout 1800000", check=False)
    # The first-start question is answered before a video plays: a playing page cannot be read.
    shell(f"am start -W -n {PACKAGE}/.MainActivity")
    time.sleep(6)
    if any("Not now" == t for t in on_screen()):
        tap("Not now")
    shell(f"am start -W -a android.intent.action.VIEW -d '{url}' -n {PACKAGE}/.MainActivity")
    time.sleep(15)
    try:
        wait_for("the video plays", start_video, 90, 4)
    except CheckFailed:
        screenshot(f"{label}-not-playing")
        print("screen:", on_screen())
        print(shell("logcat -d | grep -E 'AAYouTube' | tail -60", check=False))
        raise
    time.sleep(25)
    screenshot(f"{label}-playing")
    out = {}
    out["watching"] = measure("watching, screen on")
    shell("input keyevent KEYCODE_SLEEP")
    time.sleep(4)
    out["screen_off_start"] = measure("screen off, first minute", 45)
    print("session:", session())
    time.sleep(35)
    out["screen_off"] = measure("screen off, later")
    print("session:", session())
    shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
    time.sleep(12)
    shell("input keyevent KEYCODE_HOME")
    time.sleep(10)
    screenshot(f"{label}-pip")
    out["floating"] = measure("floating window", 45)
    shell(f"am start -W -n {PACKAGE}/.MainActivity")
    time.sleep(8)
    shell("input keyevent KEYCODE_MEDIA_PAUSE")
    time.sleep(10)
    print("session:", session())
    out["paused"] = measure("paused, screen on", 45)
    shell("input keyevent KEYCODE_SLEEP")
    time.sleep(50)
    out["paused_off"] = measure("paused, screen off", 45)
    print(shell("logcat -d | grep -E 'AAYouTube-(PERF|HEALTH|POWER|PLAYBACK)|\\[aay\\]' | tail -70", check=False))
    shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
    return out


if __name__ == "__main__":
    results = {}
    for item in sys.argv[2:]:
        name, apk_path = item.split("=", 1)
        results[name] = use(name, apk_path, sys.argv[1])
    with open(os.path.join(OUT, "power.json"), "w") as f:
        json.dump(results, f, indent=1)
    print("RESULT " + json.dumps(results))
