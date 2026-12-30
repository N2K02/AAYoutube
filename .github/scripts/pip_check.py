#!/usr/bin/env python3
"""Films the small floating window while it opens and closes, and looks at every picture of the film.

The stand-in video (standin.py) has a square of its own colour in every corner, YouTube's header is magenta and the
page under the video cyan here. So every picture tells where the video is, whether all of it is seen, and whether
something else is in the window.
Usage: pip_check.py label=app.apk [label=app.apk ...]
"""
import base64
import itertools
import json
import os
import re
import subprocess
import sys
import time

import numpy as np
from scipy import ndimage

import standin
from emulator import OUT, CheckFailed, adb, become_root, install, screenshot, sdk, shell
from power_check import PACKAGE, playing
from sound_check import back_to_app, begin, home, key

WIDTH, HEIGHT = 720, 1600  # smaller than a phone, so that this machine draws enough pictures a second
FILM = (WIDTH // 2, HEIGHT // 2)
PROBLEMS = []
# In these moves the video goes from its place on the page into the window, and all of it is seen all the time.
OPENING = ("home key", "home key again", "swipe home")
NOT_WHOLE_MS = 400  # three pictures of this machine's film; it was 1100 to 1700 before
LOOK = """<style>
body{background:#0ff!important}#list{background:#0ff;height:3000px;overflow:hidden}#list .thumb{background:#0ff}
h2,#time,.bar{visibility:hidden}
#top{position:sticky;top:0;height:48px;background:#f0f;z-index:3}
#player-container{top:48px!important}
#player-control-container{position:absolute;inset:0;pointer-events:none}
.player-controls-background{position:absolute;inset:0;background:rgba(0,0,0,.6);display:none}
.player-controls-spinner{position:absolute;left:44%;top:40%;width:12%;height:20%;border-radius:50%;background:#fff;display:none}
</style><script>
(() => {
  const top = document.createElement('div'); top.id = 'top'; document.body.prepend(top);
  const c = document.createElement('div'); c.id = 'player-control-container';
  c.innerHTML = '<div class="player-controls-background"></div><div class="player-controls-spinner"></div>';
  document.getElementById('player-container').append(c);
  // A tap shows YouTube's controls for 3 s, and with them the shade over the picture.
  let hide = 0;
  document.getElementById('player-container').addEventListener('click', () => {
    for (const e of c.children) e.style.display = 'block';
    clearTimeout(hide); hide = setTimeout(() => { for (const e of c.children) e.style.display = 'none'; }, 3000);
  });
})();
</script>"""


def picture():
    """Grey that changes with every picture, and a square in each corner."""
    box = lambda x, y, colour: f"drawbox=x={x}:y={y}:w=iw/6:h=ih/5:color={colour}:t=fill"
    return ",".join(["color=c=0x606060:size={size}:rate={rate}", "noise=c0s=30:c0f=t", box("0", "0", "0xff0000"),
                     box("iw-iw/6", "0", "0x00ff00"), box("0", "ih-ih/5", "0x0000ff"), box("iw-iw/6", "ih-ih/5", "0xffff00")])


def masks(p):
    r, g, b = (p[..., i].astype(int) for i in range(3))
    high = 185  # and the rest near nothing: the icons on the home screen are paler
    return {"red": (r > high) & (g < 60) & (b < 45), "green": (g > high) & (r < 80) & (b < 45),
            "blue": (b > high) & (r < 60) & (g < 70), "yellow": (r > high) & (g > high) & (b < 60),
            "header": (r > high) & (b > high) & (g < 80), "page": (g > high) & (b > high) & (r < 80)}


def boxes(mask):
    """The few biggest filled patches of a colour. An icon can have it too, so there may be more than one."""
    label, n = ndimage.label(mask)
    found = []
    for i, (ys, xs) in enumerate(ndimage.find_objects(label)[:200]):
        area = int((label[ys, xs] == i + 1).sum())
        if area >= 12 and area > 0.6 * (ys.stop - ys.start) * (xs.stop - xs.start):
            found.append((area, xs.start, ys.start, xs.stop, ys.stop))
    return [f[1:] for f in sorted(found, reverse=True)[:4]]


def where(p):
    """The whole video as (left, top, width, height) in the film's pixels, or None; and the page's share, in percent."""
    m = masks(p)
    share = round(100 * float((m["header"] | m["page"]).mean()), 1)
    for red, green, blue, yellow in itertools.product(*(boxes(m[k]) for k in ("red", "green", "blue", "yellow"))):
        left, top, right, bottom = red[0], red[1], yellow[2], yellow[3]
        near = lambda a, c: abs(a - c) <= max(3, 0.04 * (right - left))
        if right - left >= 40 and 1.6 < (right - left) / max(1, bottom - top) < 2 and near(green[2], right) and \
                near(green[1], top) and near(blue[0], left) and near(blue[3], bottom):
            return (left, top, right - left, bottom - top), share
    return None, share


def film(act, seconds):
    shell("rm -f /sdcard/film.mp4")
    recorder = subprocess.Popen(["adb", "shell", f"screenrecord --size {FILM[0]}x{FILM[1]} --bit-rate 8000000 --time-limit {seconds} /sdcard/film.mp4"])
    time.sleep(1.5)
    act()
    recorder.wait(timeout=seconds + 30)
    path = os.path.join(OUT, "film.mp4")
    adb("pull", "/sdcard/film.mp4", path)
    times = [float(line.strip(",")) for line in subprocess.run(
        ["ffprobe", "-v", "error", "-select_streams", "v", "-show_entries", "frame=pts_time", "-of", "csv=p=0", path],
        capture_output=True, text=True, check=True).stdout.split()]
    raw = subprocess.run(["ffmpeg", "-loglevel", "error", "-i", path, "-fps_mode", "passthrough", "-f", "rawvideo", "-pix_fmt", "rgb24", "-"],
                         capture_output=True, check=True).stdout
    frames = np.frombuffer(raw, np.uint8).reshape(-1, FILM[1], FILM[0], 3)
    n = min(len(times), len(frames))
    return times[:n], frames[:n]


def sheet(name, times, frames, start, span=1.6, most=30):
    """The pictures of the move side by side, in the log: the runner's files cannot be fetched from everywhere."""
    at = [i for i, t in enumerate(times) if start - 0.05 <= t <= start + span]
    at = at[::max(1, -(-len(at) // most))]
    small = [frames[i][::3, ::3] for i in at]
    while len(small) % 10:
        small.append(np.zeros_like(small[0]))
    rows = [np.concatenate(small[i:i + 10], 1) for i in range(0, len(small), 10)]
    whole = np.concatenate(rows, 0)
    made = subprocess.run(["ffmpeg", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{whole.shape[1]}x{whole.shape[0]}", "-i", "-",
                           "-frames:v", "1", "-q:v", "6", "-f", "image2pipe", "-c:v", "mjpeg", "-"], input=whole.tobytes(), capture_output=True, check=True).stdout
    with open(os.path.join(OUT, name + ".jpg"), "wb") as f:
        f.write(made)
    text = base64.b64encode(made).decode()
    print(f"SHEET {name} " + " ".join(str(round((times[i] - start) * 1000)) for i in at))
    for i in range(0, len(text), 4000):
        print(f"IMG {name} {text[i:i + 4000]}")


def look(label, title, times, frames):
    """What was seen from the first change until the end."""
    seen = [where(p) for p in frames]
    first = seen[0]
    close = lambda a, b: a and b and all(abs(x - y) <= 5 for x, y in zip(a, b))
    start = next((i for i, s in enumerate(seen) if not close(s[0], first[0]) or abs(s[1] - first[1]) > 5), None)
    if start is None:
        return {"moved": False, "video_seen": bool(first[0]), "small": False}
    end = seen[-1][0]
    t0 = times[start]
    right = None  # from here on the whole video is where it stays, and the window holds nothing else
    share = seen[-1][1]
    for i in range(len(seen) - 1, start - 1, -1):
        if not close(seen[i][0], end) or abs(seen[i][1] - share) > 1.5:
            break
        right = i
    gone = 0.0
    for i in range(start, len(seen) - 1):
        if not seen[i][0]:
            gone += times[i + 1] - times[i]
    last = None
    line = []
    for i in range(max(0, start - 1), len(seen)):
        now = (seen[i][0], seen[i][1])
        if now != last:
            line.append(f"{round((times[i] - t0) * 1000)}:{'%d,%d %dx%d' % seen[i][0] if seen[i][0] else 'not whole'} page {seen[i][1]}%")
        last = now
    print(f"  {label} {title}: " + " | ".join(line[:70]), flush=True)
    sheet(f"{label}-{title}".replace(" ", "-"), times, frames, t0)
    return {"moved": True, "video_seen": bool(end), "small": bool(end) and end[2] < 0.95 * first[0][2] if first[0] else bool(end), "right_after_ms": round((times[right] - t0) * 1000) if right is not None and end else None,
            "not_whole_ms": round(gone * 1000), "pictures": len(seen) - start}


def judge(title, seen):
    """What the new build has to do. This machine draws slowly: a phone is several times as fast."""
    if title in OPENING:
        if not seen["moved"] or not seen["video_seen"] or not seen["small"]:
            PROBLEMS.append(f"{title}: no floating window with the whole video")
        elif seen["not_whole_ms"] > NOT_WHOLE_MS:
            PROBLEMS.append(f"{title}: the video was not whole for {seen['not_whole_ms']} ms")


def shell_says():
    """What Android's window code thought of the move."""
    said = shell("logcat -d -s WindowManagerShell PipTransition PipTaskOrganizer | grep -iE 'hint|overlay|swiping|entered|exited' | cut -c1-260 | tail -12; logcat -c", check=False)
    print("    " + said.strip().replace("\n", "\n    "), flush=True)


def gestures():
    shell("cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural", check=False)
    time.sleep(4)


def swipe_home():
    shell(f"input swipe {WIDTH // 2} {HEIGHT - 4} {WIDTH // 2} {HEIGHT // 3} 200")


def tap_video():
    shell(f"input tap {WIDTH // 2} {HEIGHT // 5}")


def in_window():
    return "pinned" in shell("dumpsys activity activities", check=False)


def known():
    """What Android's window code was told: may the app shrink by itself, and from where."""
    said = shell("dumpsys activity service SystemUIService WMShell | grep com.aayoutube.app | grep -oE 'isAutoPipEnabled=[a-z]*|sourceRectHint=(null|Rect[^)]*.)'", check=False)
    return " ".join(dict.fromkeys(said.split("\n"))).strip()[:200]


def swipes(label, times=8):
    """Every swipe to the home screen has to end in the window."""
    opened = 0
    for n in range(times):
        told = known()
        swipe_home()
        time.sleep(3.5)
        now = in_window()
        opened += now
        print(f"  {label} swipe {n + 1}: {'window' if now else 'NO WINDOW'}, Android knew {told}, playing {playing()}", flush=True)
        back_to_app()
        time.sleep(3.5)
    return opened


def window():
    """The floating window in the film's pixels: left, top, right, bottom."""
    said = shell("dumpsys activity activities | grep mWindowingMode=pinned", check=False)
    for found in re.findall(r"mBounds=Rect\((-?\d+), (-?\d+) - (-?\d+), (-?\d+)\)[^{}]*?mWindowingMode=pinned", said):
        left, top, right, bottom = (int(n) * FILM[0] // WIDTH for n in found)
        if 40 < right - left < 0.95 * FILM[0]:
            return left, top, right, bottom
    return None


def inside(p):
    """What the floating window shows: the whole video, its cover (orange), nothing (black) or something else."""
    r, g, b = (p[..., i].astype(int) for i in range(3))
    if where(p)[0]:
        return "video"
    if ((r > 190) & (abs(g - 128) < 45) & (b < 70)).mean() > 0.85:
        return "cover"
    return "black" if ((r < 40) & (g < 40) & (b < 40)).mean() > 0.8 else "other"


def with_car(label):
    """The car takes the page, and the phone's window goes on with a silent copy of its own."""
    result = {}

    def watch(title, act, seconds, then=None, black_ms=200):
        """The window's content for as long as it stands where it stands at the end."""
        shell("logcat -c", check=False)
        times, frames = film(act, seconds)
        at = window()
        if not at:
            print(f"  {label:8} {title:34} NO WINDOW", flush=True)
            result[title] = {"window": False}
            if label == "after":
                PROBLEMS.append(f"{title}: no floating window")
            return
        left, top, right, bottom = at
        edge = 6  # its round corners, and the film's own blur
        cuts = [p[top + edge:bottom - edge, left + edge:right - edge] for p in frames]
        shows = [inside(c) for c in cuts]
        # It is there once it shows the video or the cover, or stands still in black.
        first = next((i for i, s in enumerate(shows) if s != "other"), 0)
        total = {}
        for i in range(first, len(shows)):
            end = times[i + 1] if i + 1 < len(shows) else max(times[i], float(seconds) - 1)
            total[shows[i]] = total.get(shows[i], 0) + round(1000 * (end - times[i]))
        line = [f"{round(times[i] * 1000)}:{s}" for i, s in enumerate(shows) if i == 0 or shows[i - 1] != s]
        result[title] = {"window": [2 * n for n in at], "ends": shows[-1], **{k: total.get(k, 0) for k in ("video", "cover", "black", "other")}}
        print(f"  {label:8} {title:34} {result[title]}\n    " + " ".join(line[:60]), flush=True)
        change = [0] + [i for i in range(1, len(shows)) if shows[i] != shows[i - 1]]
        sheet(f"{label}-car-{title}".replace(" ", "-"), [n / 10 for n in range(len(change[:30]))], frames[change[:30]], 0, span=9)
        print("    " + shell("logcat -d | grep -E 'AAYouTube-(MIRROR|VIEW|CAR|VIDEO|CRASH|PERF-STATE)|chromium.*standin. load' | cut -c20-230 | tail -22", check=False).strip().replace("\n", "\n    "), flush=True)
        if label != "after":
            return
        if total.get("black", 0) > black_ms:
            PROBLEMS.append(f"{title}: the window was black for {total['black']} ms")
        if shows[-1] not in ([then] if then else ["video", "cover"]):
            PROBLEMS.append(f"{title}: it shows {shows[-1]} at the end, not the {then or 'video or its cover'}")

    def car(on):
        shell(f"am broadcast -n {PACKAGE}/.CarStandIn --ez on {'true' if on else 'false'}")

    home()
    time.sleep(4)
    print("in a window:", in_window(), flush=True)
    watch("the car connects", lambda: car(True), 25, "video")
    standin.Handler.slow = 1.5
    for n in (1, 2, 3):
        back_to_app()
        time.sleep(3)
        watch(f"home with the car {n}", home, 8)  # on this slow line the copy may still load: then its cover is there

    def quickly():
        for wait in (0.8, 0.8, 3):
            back_to_app()
            time.sleep(wait)
            home()
            time.sleep(1.5)
    watch("in and out quickly", quickly, 22, None, 1000)  # the way to the full page crosses the same place
    at = window()
    if at:
        middle = f"{at[0] + at[2]} {at[1] + at[3]}"  # the film has half the screen's pixels
        watch("bigger window", lambda: shell(f"input tap {middle}; sleep 0.1; input tap {middle}"), 9, "video")
    watch("the phone is hot", lambda: shell("cmd thermalservice override-status 3"), 14, "cover")
    back_to_app()
    time.sleep(3)
    watch("home while it is hot", home, 7, "cover", 1000)  # Android's own card with the app's icon is nearly black
    shell("cmd thermalservice override-status 0")
    # How soon the copy comes back depends on the pictures this slow machine leaves out, so either may be seen.
    time.sleep(20)
    watch("cool again", lambda: None, 8)
    print(shell("logcat -d | grep -E 'AAYouTube-(MIRROR|CRASH)' | tail -30", check=False), flush=True)
    back_to_app()
    time.sleep(2)
    home()
    time.sleep(3)
    watch("the car leaves", lambda: car(False), 25, "video")
    standin.Handler.slow = 0
    shell("cmd thermalservice reset", check=False)
    return result


def use(label, apk):
    print(f"===== {label}", flush=True)
    install(apk, PACKAGE)
    if sdk() >= 37:  # its rule on public certificate records would refuse the stand-in's certificate
        print(shell(f"am compat disable DEFAULT_ENABLE_CERTIFICATE_TRANSPARENCY {PACKAGE}; am compat disable 407952621 {PACKAGE}", check=False))
    standin.send_here(PACKAGE)
    shell(f"pm grant {PACKAGE} android.permission.POST_NOTIFICATIONS; settings put global hide_error_dialogs 1; svc power stayon true", check=False)
    begin(autoPip=True, topMenuTimeoutSeconds=3)
    result = {}
    if os.environ.get("ONLY") == "swipes":
        gestures()
        return {"swipes": swipes(label)}
    if os.environ.get("ONLY") == "car":
        return with_car(label)

    def step(title, act, seconds=6):
        shell("logcat -c", check=False)
        print(f"    before {title}: playing {playing()}, Android knows {known()}", flush=True)
        times, frames = film(act, seconds)
        result[title] = look(label, title, times, frames)
        print(f"  {label:8} {title:34} {result[title]}", flush=True)
        if label == "after":
            judge(title, result[title])
        print("    " + shell("logcat -d | grep -E 'First picture|Picture in picture|Hold playback|surface geometry' | cut -c1-150 | tail -8", check=False).strip().replace("\n", "\n    "))
        shell_says()

    def swiped(title, act):
        for _ in range(4):
            problems = len(PROBLEMS)
            step(title, act)
            if in_window():
                return
            # This slow machine sometimes takes the swipe for another one, with every version alike.
            print("    the swipe ended in the app or in the list of apps: once more", flush=True)
            back_to_app()
            time.sleep(4)
            del PROBLEMS[problems:]
        PROBLEMS.append(f"{title}: no window after four swipes")

    step("home key", home)
    print("in a window:", in_window())
    step("back", back_to_app)
    time.sleep(3)
    step("home key again", home)
    step("back again", back_to_app)
    time.sleep(0.2)
    step("home soon after", home)
    back_to_app()
    time.sleep(4)
    gestures()
    swiped("swipe home", swipe_home)
    step("back from swipe", back_to_app)
    time.sleep(3)

    def controls():
        tap_video()
        time.sleep(0.8)
        swipe_home()
    swiped("swipe with controls", controls)
    back_to_app()
    time.sleep(4)
    shell(f"input swipe {WIDTH // 2} {HEIGHT * 3 // 4} {WIDTH // 2} {HEIGHT // 2} 300")
    time.sleep(2)
    swiped("swipe from a scrolled page", swipe_home)
    step("next in the window", lambda: key("MEDIA_NEXT"))
    step("back at the end", back_to_app)
    shell("cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.threebutton", check=False)
    print(shell("logcat -d | grep -E 'AAYouTube-(JS|VIEW|VIDEO)' | tail -60", check=False, timeout=60))
    return result


if __name__ == "__main__":
    become_root()
    print(shell("dumpsys package com.google.android.webview | grep -m1 versionName; logcat -G 16M", check=False), "Android", sdk())
    shell(f"wm size {WIDTH}x{HEIGHT}; wm density 280; settings put global window_animation_scale 1; "
          "settings put global transition_animation_scale 1; settings put global animator_duration_scale 1")
    standin.SIZE, standin.RATE, standin.FPS, standin.SECONDS = "640x360", "600k", 24, 600
    standin.PICTURE, standin.LOOK = picture(), LOOK
    standin.start()
    results, failure = {}, None
    for item in sys.argv[1:]:
        name, path = item.split("=", 1)
        try:
            results[name] = use(name, path)
        except CheckFailed as error:
            failure = error
            print(f"{name}: {error}")
            print(shell("logcat -d | grep -E 'AAYouTube|chromium' | tail -80", check=False, timeout=60))
    print("RESULT " + json.dumps(results))
    if os.environ.get("ONLY") == "swipes":
        sys.exit()
    for title in max(results.values(), key=len, default={}):
        if os.environ.get("ONLY"):
            break
        print(f"{title:34}" + "".join(f"{label}: right after {r.get(title, {}).get('right_after_ms')} ms, not whole {r.get(title, {}).get('not_whole_ms')} ms   "
                                      for label, r in results.items()))
    for problem in PROBLEMS:
        print(f"PROBLEM {problem}")
    if failure or PROBLEMS:
        raise failure or CheckFailed("; ".join(PROBLEMS))
