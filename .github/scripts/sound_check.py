#!/usr/bin/env python3
"""Records the emulator's sound while the app moves to and from the background, and measures the gaps.

The stand-in video (standin.py) has a steady tone, so every stretch without it is a gap that would be
heard. "nothing" is the control: gaps in it come from the slow test machine.
Usage: sound_check.py label=app.apk [label=app.apk ...]
"""
import array
import base64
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
from emulator import OUT, CheckFailed, adb, become_root, install, nodes, screenshot, shell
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

    def uneven(self, samples):
        """The softest and the loudest tenth of a second against the usual one, and where it is off by too much, as
        (second, ms, how many times as loud). Two copies heard at once make it louder."""
        size, step, sums = RATE // 10, RATE // 100, [0]
        for i in range(0, len(samples) - step, step):
            sums.append(sums[-1] + sum(s * s for s in samples[i:i + step]))
        parts = size // step
        level = [math.sqrt((sums[i + parts] - sums[i]) / size) for i in range(len(sums) - parts)]
        usual = sorted(level)[len(level) // 2] if level else 0
        if not usual:
            return []
        self.range = (round(min(level) / usual, 2), round(max(level) / usual, 2))
        found, start = [], None
        for i, value in enumerate(level + [usual]):
            if not QUIETER < value / usual < LOUDER:
                start = i if start is None else start
            elif start is not None:
                worst = max(level[start:i], key=lambda x: abs(math.log(max(x, 1) / usual)))
                found.append((round(start / 100, 1), (i - start) * 10, round(worst / usual, 2)))
                start = None
        return found

    def gaps(self):
        seconds = time.time() - self.began
        with LISTENER.lock:
            raw = bytes(LISTENER.data[self.start:])
            self.stalls = [(round(at - self.began, 1), ms) for at, ms in LISTENER.stalls if at > self.began]
        samples = array.array("h", raw[:len(raw) // FRAME * FRAME])[::2]
        self.missing = int((seconds - len(samples) / RATE) * 1000)
        self.loudest = max(samples, default=0)
        self.range = (0, 0)
        self.odd = self.uneven(samples)
        return silent_stretches(samples)


PROBLEMS = []
MISSED = []  # only the new build has to do it
LOOKED = []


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
    time.sleep(60)  # song mode comes first, then the page is hidden, and the decoder stops a while after that


def screen_on_locked():
    key("WAKEUP")
    time.sleep(6)


def unlock():
    wake()
    time.sleep(8)


def go_home():
    home()
    time.sleep(40)


def return_from_home():
    back_to_app()
    time.sleep(8)


def song_mode_home():
    """The app is left: what plays keeps its stream."""
    kept(home, 45)


def song_mode_return():
    kept(back_to_app, 22)


def song_mode_screen_off():
    kept(lambda: key("SLEEP"), 65)


def song_mode_next():
    """The next video starts unseen, in the size that is clear on the way back. Nothing is loaded again then."""
    key("MEDIA_NEXT")
    time.sleep(35)
    sizes = re.findall(r"\[aay\] playing (\w+) ", shell("logcat -d -s AAYouTube-JS", check=False))
    print(f"    the pictures so far: {sizes}")
    if not sizes or sizes[-1] not in ("large", "hd720"):
        MISSED.append(f"the video that started unseen would be blocks on the way back: {sizes[-1:]}")


def song_mode_quick():
    """Back and away again in the middle of a change."""
    for wait in (9.5, 0.8, 11.0, 1.6):
        home()
        time.sleep(wait)
        back_to_app()
        time.sleep(wait if wait < 5 else 2.0)
    time.sleep(8)


def song_mode_pause():
    """Pause in the middle of the change: silent at once, and it goes on from there."""
    home()
    time.sleep(10.5)
    shell("cmd media_session dispatch pause")
    time.sleep(6)
    if shown() != 2:
        PROBLEMS.append(f"Pause during song mode's change is lost: {shown()}")
    shell("cmd media_session dispatch play")
    time.sleep(6)
    back_to_app()
    time.sleep(8)


def asked():
    """How often another quality, which is another stream, was asked for in the middle of the sound."""
    return shell("logcat -d -s AAYouTube-JS", check=False).count("quality asked while playing")


def kept(go, seconds):
    before = asked()
    go()
    time.sleep(seconds)
    times = asked() - before
    print(f"    another stream was asked for {times} times")
    if times > 0:
        MISSED.append(f"another stream was loaded {times} times in the middle of the sound")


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


SMALL = []  # where a tap on the small player opens it again


def small():
    shell("input swipe 540 450 540 1500 200")


def tap_small():
    shell("input tap %d %d" % SMALL[0])


def small_player():
    """Opens and closes it once, and remembers where it is."""
    small()
    time.sleep(3)
    where = {name: (x, y) for name, x, y in nodes() if name in ("Close", "Pause", "Play")}
    left = where.get("Pause") or where.get("Play")
    if not left or "Close" not in where:
        raise CheckFailed(f"no small player: {[n[0] for n in nodes()][:30]}")
    SMALL[:] = [((left[0] + where["Close"][0]) // 2, left[1] + 90)]
    tap_small()
    time.sleep(6)


def fast_windows():
    """Full, small, floating and back, as fast as a thumb does it."""
    for wait in (0.7, 1.5, 0.4, 2.5, 1.0, 0.5):
        small()
        time.sleep(wait)
        home()
        time.sleep(wait + 0.6)
        back_to_app()
        time.sleep(wait)
        tap_small()
        time.sleep(wait + 0.3)
    time.sleep(6)


def colours():
    """How much of the screen has the test picture's strong colours, in thousandths: next to nothing if it is black."""
    raw = adb("exec-out", "screencap", binary=True)[16:]
    red, green, blue = raw[0::4 * 7], raw[1::4 * 7], raw[2::4 * 7]
    strong = sum(max(p) - min(p) > 120 for p in zip(red, green, blue))
    return 1000 * strong // max(1, len(red))


def look_at_picture():
    """The picture is there in every size of the window."""
    seen = {}
    for title, go in (("full", None), ("small", small), ("full again", tap_small), ("floating", home), ("back", back_to_app)):
        if go:
            go()
        time.sleep(4)
        seen[title] = colours()
    LOOKED.append(seen)
    print(f"  strong colours on the screen, in thousandths: {seen}", flush=True)
    if len(LOOKED) == 2:
        for title, much in LOOKED[0].items():
            if seen[title] < 0.6 * much:
                PROBLEMS.append(f"the picture is not there as before: {title}")


def filmed(title, go, seconds=12):
    """The screen, ten times a second, while the video comes back: the test picture stays on it from its first frame on."""
    recorder = subprocess.Popen(["adb", "shell", f"screenrecord --size 540x960 --bit-rate 6000000 --time-limit {seconds} /sdcard/look.mp4"])
    time.sleep(1)
    go()
    recorder.wait(seconds + 30)
    name = f"look-{re.sub('[^a-z]+', '-', title.lower())}"
    adb("pull", "/sdcard/look.mp4", f"{name}.mp4")
    raw = subprocess.run(["ffmpeg", "-loglevel", "error", "-i", f"{name}.mp4", "-vf", "fps=10,scale=54:96", "-f", "rawvideo", "-pix_fmt", "rgb24", "-"],
                         capture_output=True, check=True).stdout
    size = 54 * 96 * 3
    strong = [sum(max(f[i:i + 3]) - min(f[i:i + 3]) > 100 for i in range(0, size, 3)) for f in (raw[n:n + size] for n in range(0, len(raw) - size + 1, size))]
    usual = sorted(strong[-20:])[10] if len(strong) > 20 else 0
    first = next((i for i, s in enumerate(strong) if i > 10 and s > 0.6 * usual), len(strong))
    gone = [i for i in range(first, len(strong)) if strong[i] < 0.6 * usual]
    print(f"  {title}: the picture is there {first / 10 - 1:.1f} s after the step, then missing for {len(gone) * 100} ms; strong colours {strong}", flush=True)
    sheet = subprocess.run(["ffmpeg", "-loglevel", "error", "-ss", "1", "-i", f"{name}.mp4", "-vf", "fps=2.5,scale=108:192,tile=12x2", "-frames:v", "1", "-q:v", "9", "-f", "mjpeg", "-"],
                           capture_output=True, check=True).stdout
    text = base64.b64encode(sheet).decode()
    for i in range(0, len(text), 3000):
        print(f"FILM {name} {text[i:i + 3000]}", flush=True)
    # A window that opens shows a copy of its last picture, then nothing for a moment, whatever the page does.
    late = [i for i in gone if i > first + 12]
    if usual < 40 or late or len(gone) > 7:
        MISSED.append(f"{title}: the picture is missing for {len(gone) * 100} ms, {len(late) * 100} of them after it was there")


def look_at_return():
    """Song mode and back: no black, no loading sign, on the phone."""
    filmed("back on the phone", back_to_app)
    time.sleep(8)


def look_from_music():
    """Music mode of Android Auto, as far as an emulator has it: the page is told what the car would tell it, and that
    the Video icon was pressed. The app's window follows, like the car's, a moment later."""
    home()
    time.sleep(8)
    standin.Handler.orders.append("__aay.audioMode(true, false); __aay.songMode(true)")
    time.sleep(55)  # decoding stops after about 40, and the copy that waits is lined up once more then

    def press():
        standin.Handler.orders.append("__aay.expectLook()")
        time.sleep(0.6)
        back_to_app()
    filmed("Music to Video", press)
    time.sleep(8)
    said = re.findall(r"the new picture shows ([0-9.]+) s after", shell("logcat -d -s AAYouTube-JS", check=False))
    print(f"  the new pictures came after {said} s", flush=True)
    # The Android 15 emulator has no time left while its screen is recorded: there it is only looked at.
    if not said or float(said[-1]) > LOOK_S and int(shell("getprop ro.build.version.sdk")) >= 36:
        MISSED.append(f"Music to Video: the picture came after {said[-1:] or 'no'} s, not {LOOK_S}")


LOOK_S = 4  # from the press to the new stream's picture; measured 1.6 to 2.4 on the emulator, 1.2 on YouTube's own page


def look_at_car():
    """The same in the car: Music there closes the app's window, Video opens it again."""
    swiped_away()
    filmed("back in the car", lambda: show_on(SCREEN[0]))
    time.sleep(8)


def long_small():
    """More than a minute in the small player, then full again."""
    small()
    time.sleep(75)
    tap_small()
    time.sleep(8)


def fast_floating():
    for wait in (0.6, 1.5, 0.4, 2.0, 0.8):
        home()
        time.sleep(wait + 0.6)
        back_to_app()
        time.sleep(wait)
    time.sleep(6)


def use_other_apps():
    """Two minutes of opening, switching and scrolling other apps."""
    until, i = time.time() + 120, 0
    while time.time() < until:
        shell(("am start -W -a android.settings.SETTINGS", "input keyevent KEYCODE_HOME",
               "am start -W -a android.settings.WIFI_SETTINGS", "input keyevent KEYCODE_APP_SWITCH",
               "am start -W -a android.settings.DISPLAY_SETTINGS", "cmd statusbar expand-notifications",
               "cmd statusbar collapse")[i % 7], check=False)
        time.sleep(1.2)
        shell("input swipe 540 1700 540 700 200")
        time.sleep((0.5, 2.5, 6)[i % 3])
        i += 1
    home()


def unseen_screen_off():
    """Now nobody sees or touches anything: here the decoding ends."""
    key("SLEEP")
    time.sleep(65)


def next_with_screen_off():
    key("MEDIA_NEXT")
    time.sleep(45)


def return_unlocked():
    wake()
    time.sleep(1)
    back_to_app()
    time.sleep(8)


def second_display():
    """What Android Auto does: another screen, which needs a new page."""
    shell("settings put global overlay_display_devices 1280x720/213; settings put global force_resizable_activities 1")
    time.sleep(5)
    ids = [int(i) for i in re.findall(r"mDisplayId=(\d+)", shell("dumpsys display"))]
    return max(ids)


def show_on(display, by="-a android.intent.action.MAIN -c android.intent.category.LAUNCHER"):
    shell(f"am start -W --display {display} -f 0x10008000 {by} -n {PACKAGE}/.MainActivity")


def to_the_other_screen():
    show_on(SCREEN[0])
    time.sleep(15)
    print(shell("logcat -d | grep -E 'WebView created|Recreate Chromium|Handover' | tail -6", check=False))


def back_to_the_phone():
    show_on(0)
    time.sleep(15)


def twice_quickly():
    """To the other screen and back before the first new page plays."""
    show_on(SCREEN[0])
    time.sleep(0.5)
    show_on(0)
    time.sleep(18)


def pause_after_move():
    """Pause while the player changes over: it stays paused, and goes on from where it was heard."""
    show_on(SCREEN[0])
    shell("cmd media_session dispatch pause")
    time.sleep(8)
    if shown() != 2:
        PROBLEMS.append(f"Pause right after a move is lost: {shown()}")
    shell("cmd media_session dispatch play")
    time.sleep(8)


def tap_after_pause():
    """Paused in the car, then another window opens the video: it stays paused. The first tap on it plays, and so does the car."""
    not_from_its_icon = "-a android.intent.action.VIEW"  # its icon opens YouTube's home page
    show_on(SCREEN[0])
    time.sleep(15)
    shell("cmd media_session dispatch pause")
    time.sleep(3)
    for title, ask in (("a tap", "input tap 540 450"), ("Play", "cmd media_session dispatch play")):
        show_on(0, not_from_its_icon)
        time.sleep(12)
        if shown() != 2:
            PROBLEMS.append(f"The pause is lost in another window: {shown()}")
        shell(ask)
        time.sleep(5)
        if shown() != 3:
            PROBLEMS.append(f"{title} on the paused video does nothing: {shown()}")
        shell("cmd media_session dispatch pause")
        time.sleep(2)
        show_on(SCREEN[0], not_from_its_icon)
        time.sleep(12)
    shell("cmd media_session dispatch play")
    time.sleep(5)
    print(shell("logcat -d | grep -E 'asked by|resume gesture|had no effect|Music (volume|muted)' | tail -14", check=False))


def forward_after_move():
    """A skip while the player changes over is kept."""
    show_on(0)
    time.sleep(1)
    shell("cmd media_session dispatch fast-forward")
    time.sleep(15)


def swiped_away():
    """The app's window is gone for good, as after Video to Music in the car. Only its service goes on."""
    home()
    time.sleep(5)
    task = re.search(r"taskId=(\d+): " + re.escape(PACKAGE), shell("am stack list"))
    if not task:
        raise CheckFailed("no task: " + shell("am stack list")[:800])
    shell(f"am stack remove {task.group(1)}")
    time.sleep(25)
    print(shell("logcat -d | grep -E 'Parking|parked|detached from|Unexpected|resume' | tail -8", check=False))


SCREEN = []
GROUPS = {
    "display": [nothing, to_the_other_screen, back_to_the_phone, swiped_away, return_from_home, nothing],
    "moves": [nothing, twice_quickly, pause_after_move, forward_after_move, tap_after_pause],
    "fast": [nothing, small_player, look_at_picture, fast_windows, long_small, fast_floating],
    "apps": [nothing, use_other_apps, return_from_home, use_other_apps, unseen_screen_off, return_unlocked],
    "screen": [nothing, screen_off, screen_on_locked, unlock, quick_screen, other_app, off_behind_other_app],
    "home": [nothing, go_home, unseen_screen_off, return_unlocked, quick_switches, network_change, mini_player],
    "next": [nothing, next_video_unseen, unseen_screen_off, next_with_screen_off, return_unlocked, leave_while_starting, return_from_home],
    "call": [nothing, go_home, unseen_screen_off],
    "others": [nothing, go_home, unseen_screen_off],
    "icon": [],
    "car": [],
    "ends": [],
    "song": [nothing, song_mode_home, song_mode_return, song_mode_screen_off, return_unlocked, song_mode_quick, song_mode_pause,
             song_mode_screen_off, song_mode_next, return_unlocked],
    "floating": [nothing, floating, floating_screen_off, floating_back],
    "look": [nothing, song_mode_home, look_at_return, look_from_music, to_the_other_screen, look_at_car],
}
# The unseen video is decoded no more by the end of these.
STOPS = [song_mode_screen_off, screen_off, unseen_screen_off, next_with_screen_off]
# Somebody looks at the phone or uses it: no gap at all, but for what the test machine itself adds.
SMOOTH = [song_mode_home, song_mode_return, song_mode_quick, fast_windows, long_small, fast_floating, use_other_apps, go_home, return_from_home, return_unlocked, quick_switches, other_app]
SMOOTH_MS = 120
# Where two copies of the sound are changed over, a tenth of a second is never much louder or softer than the song.
LOUDER, QUIETER = 1.35, 0.65


def begin(watch="", **settings):
    shell(f"am force-stop {PACKAGE}")
    features(**{"topMenuTimeoutSeconds": 0, **settings})
    wake()
    shell(f"am start -W -n {PACKAGE}/.MainActivity")
    time.sleep(5)
    if "Not now" in on_screen():
        tap("Not now")
    shell(f"am start -W -a android.intent.action.VIEW -d '{URL}{watch}' -n {PACKAGE}/.MainActivity")
    time.sleep(12)
    if not (playing() or start_video()):
        standin.explain(PACKAGE)
        raise CheckFailed("the video does not play")
    time.sleep(8)


def pictures(label, after):
    """Chromium plays on by itself once the sound is ours again, and then decodes the hidden picture again."""
    time.sleep(75)
    seen = re.findall(r"pictures decoded: (\d+)", shell("logcat -d -s AAYouTube-JS", check=False))
    print(f"  {label:8} pictures decoded in 20 s, over a minute after {after}: {seen[-1] if seen else '?'}", flush=True)
    if label == "after" and (not seen or int(seen[-1]) > 40):
        PROBLEMS.append(f"the unseen video is decoded again after {after}")


def shown():
    """What the notification shows for our app: 2 a Play button, 3 Pause, 6 a loading sign."""
    session = re.search(rf"package={PACKAGE}\b.*?state=PlaybackState \{{state=(?:\w+\()?(\d+)", shell("dumpsys media_session"), re.S)
    return int(session[1]) if session else None


def place():
    """How far the video is ahead of the phone's clock, from the page itself: the same as long as it just plays."""
    said = re.findall(r"\[standin\] at ([\d.]+) on ([\d.]+)", shell("logcat -d -s AAYouTube-JS | grep 'standin. at' | tail -1", check=False))
    return 1000 * (float(said[-1][0]) - float(said[-1][1])) if said else None


def icon(label):
    """Another app plays for long, like a feed of short videos: a Play button, and one tap brings our sound back."""
    adb("push", os.path.join(os.environ.get("RUNNER_TEMP", "/tmp"), "other-app.jar"), "/data/local/tmp/other-app.jar")
    shell("chmod 644 /data/local/tmp/other-app.jar")
    for title, how in (("a sound for a moment", "transient 1 15000 0"), ("a sound for good", "for-good 1 15000 0")):
        before = shown()
        other = threading.Thread(target=lambda: shell(
            f"su 2000 sh -c 'CLASSPATH=/data/local/tmp/other-app.jar app_process / OtherApp {how}' 2>&1", check=False, timeout=60))
        other.start()
        states = []
        for _ in range(8):
            time.sleep(1)
            states.append(shown())
        shell("cmd media_session dispatch play")
        time.sleep(3)
        pressed = shown()
        other.join()
        time.sleep(5)
        later = shown()
        print(f"  {label:8} {title}: before {before}, during it {states}, after a tap on Play {pressed}, later {later}", flush=True)
        if label == "after" and (before != 3 or 6 in states[1:] or states[-1] != 2 or pressed != 3 or later != 3):
            PROBLEMS.append(f"the notification's button is wrong during {title}")
    return {}


def others(label):
    """Another app plays while the video is hidden: ours waits, comes back at once and stays hidden."""
    adb("push", os.path.join(os.environ.get("RUNNER_TEMP", "/tmp"), "other-app.jar"), "/data/local/tmp/other-app.jar")
    shell("chmod 644 /data/local/tmp/other-app.jar")
    result = {}
    for title, how, seconds in (("eight short sounds", "transient 8 1300 900", 17.6),
                                ("one long sound", "transient 1 12000 0", 12),
                                ("three sounds for good", "for-good 3 2500 800", 9.9),
                                ("one that loads for 6 s first", "for-good 1 4000 800 6000", 10.8)):
        shell(f"log -t CHECK 'step {title}'")
        recording = Recording()
        said = shell(f"su 2000 sh -c 'CLASSPATH=/data/local/tmp/other-app.jar app_process / OtherApp {how}' 2>&1", check=False, timeout=60)
        if "granted" not in said:
            raise CheckFailed("the other app got no sound: " + said[:1500])
        time.sleep(15)
        gaps = recording.gaps()
        result[title] = gaps
        longest = None if gaps is None else max([g[1] for g in gaps], default=0)
        print(f"  {label:8} {title} ({seconds} s in all): longest silence {longest} ms  {gaps}", flush=True)
        if label == "after" and (longest is None or longest > seconds * 1000 + 6000):
            PROBLEMS.append(f"the sound does not come back after {title}")
        if label == "after" and "loads" in title and longest is not None and longest < 9000:
            PROBLEMS.append(f"it plays over {title}")
        states = re.findall(r"Unseen video: (.*)", shell("logcat -d -s AAYouTube-POWER", check=False))
        if label == "after" and any("given up" in state for state in states):
            PROBLEMS.append(f"the saving was given up after {title}")
        pictures(label, title)
    # Pause and Play on the lock screen or the headset: nobody touches the hidden page itself.
    shell("log -t CHECK 'step pause and play'")
    recording = Recording()
    shell("cmd media_session dispatch pause")
    time.sleep(5)
    shell("cmd media_session dispatch play")
    time.sleep(12)
    gaps = recording.gaps()
    result["pause for 5 s"] = gaps
    longest = None if gaps is None else max([g[1] for g in gaps], default=0)
    print(f"  {label:8} pause for 5 s: longest silence {longest} ms  {gaps}", flush=True)
    if label == "after" and (longest is None or longest > 7000):
        PROBLEMS.append("Play does not play at once while the video is hidden")
    pictures(label, "a pause")
    return result


def call(label):
    """A phone call that rings for 6 s: the silence should be hardly longer."""
    recording = Recording()
    adb("emu", "gsm", "call", "5551234")
    time.sleep(6)
    adb("emu", "gsm", "cancel", "5551234")
    time.sleep(20)
    gaps = recording.gaps()
    key("SLEEP")  # the call has woken the screen
    pictures(label, "a call")
    longest = None if gaps is None else max([g[1] for g in gaps], default=0)
    print(f"  {label:8} call for 6 s: longest silence {longest} ms  {gaps}", flush=True)
    if label == "after" and (longest is None or longest > 9000):
        PROBLEMS.append("the sound does not come back right after a call")
        print(shell("dumpsys audio | grep -iE 'mode|focus' | tail -40", check=False))
    return gaps


def behind_another_app():
    shell("am start -W -a android.settings.SETTINGS")


def focus_times():
    """Who had Android's audio focus and when, as [seconds, taken or given back, client]: its own history of today."""
    times = []
    for line in shell("dumpsys audio", check=False).splitlines():
        found = re.search(r"(\d\d):(\d\d):(\d\d):(\d\d\d) (requestAudioFocus|abandonAudioFocus)\(\) from uid/pid.*? clientId=(\S+)", line)
        if found:
            h, m, sec, ms = (int(x) for x in found.groups()[:4])
            times.append((h * 3600 + m * 60 + sec + ms / 1000, found[5].startswith("request"), found[6]))
    return times


def free_stretches(since):
    """Milliseconds in which nobody had the focus, once it was taken: Android Auto lets go of the car's speakers then."""
    holder, free_at, free = None, None, []
    for at, taken, client in focus_times():
        if taken:
            if free_at is not None and free_at >= since:
                free.append(round((at - free_at) * 1000))
            holder, free_at = client, None
        elif client == holder:
            holder, free_at = None, at
    return free


def today():
    h, m, sec = shell("date +%H:%M:%S").strip().split(":")
    return int(h) * 3600 + int(m) * 60 + int(sec)


def tones(raw):
    """What is heard as [milliseconds, 330, 990 or 0]: the songs of the list PLsongs have these tones in turn."""
    samples = array.array("h", raw[:len(raw) // FRAME * FRAME])[::2]
    size, heard = RATE // 100, []
    for at in range(0, len(samples) - size, size):
        part = samples[at:at + size]
        power = {}
        for hz in (330, 990):
            c = sum(x * math.cos(2 * math.pi * hz * i / RATE) for i, x in enumerate(part))
            q = sum(x * math.sin(2 * math.pi * hz * i / RATE) for i, x in enumerate(part))
            power[hz] = math.hypot(c, q) / size
        hz = max(power, key=power.get)
        kind = hz if power[hz] > 30 else 0
        if heard and heard[-1][1] == kind:
            heard[-1][0] += 10
        else:
            heard.append([10, kind])
    return heard


def starts(heard):
    """What is wrong with the way each song begins: a burst before a cut, or the old song once more."""
    wrong, last = [], 0
    # The moment in which a tone stops or starts holds a little of every tone.
    heard = [part for i, part in enumerate(heard) if not (part[1] and part[0] <= 10 and any(
        near[1] and near[1] != part[1] and near[0] > 100 for near in heard[max(0, i - 1):i] + heard[i + 1:i + 2]))]
    songs = [part for part in heard if part[1] == 0 and part[0] >= 100 or part[1]]
    for at, (ms, hz) in enumerate(songs):
        if not hz:
            continue
        # What the slow machine drops within a song is no cut: only a silence before and after makes a burst.
        # Bursts were up to 150 ms long. Next may also be pressed a second into a song.
        if 0 < at < len(songs) - 1 and not songs[at - 1][1] and not songs[at + 1][1] and ms < 400:
            wrong.append(f"{ms} ms of {hz} Hz between two silences")
        elif at and not songs[at - 1][1] and hz == last:
            wrong.append(f"{hz} Hz again")
        last = hz
    return wrong


def car(label):
    """One song follows another, on the phone and in the car: the sound of each begins once."""
    result = {}
    begin("&list=PLsongs")
    for where in ("phone", "car"):
        if where == "car":
            to_the_other_screen()
        for title, presses in (("by itself", 0), ("Next", 5)):
            shell(f"logcat -c; logcat -b events -c; log -t CHECK 'step {where} {title}'", check=False)
            since, recording = today(), Recording()
            for _ in range(presses):
                time.sleep(5)
                shell("cmd media_session dispatch next")
            time.sleep(5 if presses else 42)
            with LISTENER.lock:
                raw = bytes(LISTENER.data[recording.start:])
            heard, free = tones(raw), free_stretches(since)
            wrong = starts(heard)
            result[f"{where} {title}"] = recording.gaps()
            print(f"  {label:8} {where} {title}: wrong {wrong}, focus free for {free} ms, heard (ms, tone) {heard}", flush=True)
            died = shell("logcat -d -b events | grep -E 'am_anr|am_crash|am_kill' | grep aayoutube", check=False)
            if label != "after":
                continue
            print(shell("logcat -d -v time | grep -E 'AAYouTube-(JS|PLAY|MEDIA|FOCUS)' | grep -vE 'standin. at|positions heard|HISTORY' | cut -c7-200 | tail -60", check=False))
            if wrong:
                PROBLEMS.append(f"{where}, {title}: {'; '.join(wrong)}")
            if where == "car" and any(ms > 500 for ms in free):
                PROBLEMS.append(f"car, {title}: nobody had the focus for {max(free)} ms")
            if died.strip():
                PROBLEMS.append(f"{where}, {title}: {died.strip()}")
    if label == "after":
        car_mute()
    return result


def car_mute():
    """The car's mute button sends a Pause each time: the first pauses, the next plays. The app keeps the car's sound meanwhile."""
    begin()  # a long song
    to_the_other_screen()
    shell("logcat -c", check=False)
    since = today()
    for wait in (2, 75):
        shell("cmd media_session dispatch pause")
        time.sleep(wait)
        if shown() != 2:
            PROBLEMS.append(f"mute: it is not paused: {shown()}")
        shell("cmd media_session dispatch pause")
        time.sleep(6)
        if shown() != 3:
            PROBLEMS.append(f"mute, sound on again after {wait} s: it doesn't play: {shown()}")
    free = free_stretches(since)
    print(f"  mute: focus free for {free} ms", flush=True)
    print(shell("logcat -d -v time | grep -E 'AAYouTube-(PLAY|FOCUS|MEDIA)' | cut -c7-200 | tail -40", check=False))
    if any(ms > 500 for ms in free):
        PROBLEMS.append(f"mute: nobody had the focus for {max(free)} ms")


def ends(label):
    """A video plays to its end with the screen off: the next one comes, or nothing does."""
    result = {}
    for title, leave, watch, comes in (
            ("end at home, slow YouTube", home, "&after=5000", 11),
            ("end behind another app, YouTube does nothing", behind_another_app, "&after=never", 16),
            ("end, Autoplay off", home, "&after=never&autoplay=off", None),
            ("end of a playlist", home, "&after=never&list=PLstandin", None)):
        shell(f"logcat -c; log -t CHECK 'step {title}'", check=False)
        if label == "before":  # version 13 is known: 45 s of silence when YouTube does nothing
            continue
        begin("&left=73" + watch)  # not at the edge of a segment: the sound may begin a little later there
        if not re.search(r"playing=true buffering=false.* pos=14\d\ds", shell("logcat -d -s AAYouTube-PLAY", check=False)):
            print(shell("logcat -d | grep AAYouTube- | tail -60", check=False))
            raise CheckFailed(f"{title}: the video did not start near its end")
        leave()
        time.sleep(2)
        key("SLEEP")
        recording = Recording()
        deadline = time.time() + 100
        while "[standin] ended" not in shell("logcat -d -s AAYouTube-JS", check=False) and time.time() < deadline:
            time.sleep(1)
        if "[standin] ended" not in shell("logcat -d -s AAYouTube-JS", check=False):
            print(shell("logcat -d | grep AAYouTube- | tail -60", check=False))
            screenshot(f"{label}-no-end")
            raise CheckFailed(f"{title}: the video did not end")
        time.sleep(3)
        held = "AAYouTube:BackgroundAudio" in shell("dumpsys power | grep -E 'WAKE_LOCK'", check=False)
        time.sleep(42)
        awake = "AAYouTube:BackgroundAudio" in shell("dumpsys power | grep -E 'WAKE_LOCK'", check=False)
        gaps = recording.gaps()
        log = shell("logcat -d | grep AAYouTube-", check=False)
        ids = list(dict.fromkeys(re.findall(r"id=(standin\d+) .*?playing=true buffering=false", log)))
        ended = "[standin] ended" in log
        longest = None if gaps is None else max([g[1] for g in gaps], default=0)
        result[title] = gaps
        print(f"  {label:8} {title:46} ended {ended}, videos heard {ids}, longest silence {longest} ms, awake after 3 s {held}, after 45 s {awake}", flush=True)
        print("\n".join(line[:200] for line in log.splitlines() if re.search(r"Next video|next video|video ended|wake lock|\[standin\] ended|did not advance|fallback|WebView created|video play event", line) and "HISTORY" not in line))
        if label != "after":
            continue
        if comes and (len(ids) != 2 or longest is None or longest > comes * 1000 or not held or not awake):
            PROBLEMS.append(f"{title}: the next video did not follow well")
        if not comes and (len(ids) != 1 or awake):
            PROBLEMS.append(f"{title}: it did not stop there")
    return result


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
        if name in ("display", "moves", "car", "look"):
            SCREEN[:] = [second_display()]
        if name in ("ends", "car"):
            result.update((ends if name == "ends" else car)(label))
            continue
        begin("&orders=1" if name == "look" else "", autoPip=name in ("floating", "fast"))
        for step in steps:
            shell(f"log -t CHECK 'step {step.__name__}'")
            recording = Recording()
            at = place()
            step()
            if label == "after":
                PROBLEMS.extend(MISSED)
            MISSED.clear()
            then = place()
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
            if label == "after" and step in SMOOTH and (gaps is None or any(ms > SMOOTH_MS for _, ms in gaps)):
                PROBLEMS.append(f"{title}: the sound is cut")
            if label == "after" and standin.SOUND == standin.NOISE:
                if any(times > LOUDER for *_, times in recording.odd):
                    PROBLEMS.append(f"{title}: louder than the song {recording.odd}")
                elif recording.odd and not gaps:  # a gap has a limit of its own
                    PROBLEMS.append(f"{title}: softer than the song {recording.odd}")
            shown = "no sound at all" if gaps is None else f"longest {max([g[1] for g in gaps], default=0)} ms, {len(gaps)} gaps, {sum(g[1] for g in gaps)} ms in all  {gaps}"
            shown += f"  arrived late {recording.stalls}, loudest {recording.loudest}, {recording.range[0]} to {recording.range[1]} times as loud {recording.odd}, {recording.missing} ms less than the clock"
            print(f"  {label:8} {title:32} {shown}", flush=True)
            if None not in (at, then, gaps) and "next" not in step.__name__ and step is not leave_while_starting:  # another video
                # Behind the clock by the silence is no loss: the video waited. The rest was skipped or heard twice.
                off = (round(then - at + sum(g[1] for g in gaps)) - (30_000 if step is forward_after_move else 0) + 5_000_000) % 10_000_000 - 5_000_000  # that clock starts anew
                print(f"  {label:8} {title:32} {'skipped' if off > 0 else 'repeated'} {abs(off)} ms", flush=True)
                if label == "after" and abs(off) > (2000 if step is tap_after_pause else 500):  # five new pages, each from a whole second
                    PROBLEMS.append(f"{title}: {'skipped' if off > 0 else 'repeated'} {abs(off)} ms")
            if gaps is None:
                screenshot(f"{label}-silent-{step.__name__}")
                if step is nothing:
                    explain_silence()
                    raise CheckFailed("nothing can be measured without a tone")
        if name == "call":
            result["call"] = call(label)
        if name == "icon":
            result.update(icon(label))
        if name == "others":
            result.update(others(label))
    print(shell("logcat -d | grep -E 'CHECK|AAYouTube-(POWER|PLAYBACK|PLAY|FOCUS|JS|VIEW|SURFACE|CAR)' | tail -600", check=False, timeout=60))
    return result


if __name__ == "__main__":
    become_root()
    print(shell("dumpsys package com.google.android.webview | grep -m1 versionName; logcat -G 16M", check=False))
    # A small picture: decoding a big one keeps this machine too busy to play sound without gaps.
    standin.SIZE, standin.RATE = "426x240", "100k"
    standin.FPS = 60 if os.environ.get("SOUND") == "next" else 10
    if os.environ.get("SOUND") in ("song", "screen", "home"):  # where Smart Song Mode changes over
        standin.SOUND = standin.NOISE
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
    longest = lambda gaps: "silent" if gaps is None else f"{max([g[1] for g in gaps], default=0)}/{sum(g[1] for g in gaps)}"
    print("The longest gap / all gaps together:")
    for step in max(results.values(), key=len, default={}):
        print(f"{step:34}" + "".join(f"{label}: {longest(r[step]) if step in r else '-':>12} ms   " for label, r in results.items()))
    for problem in PROBLEMS:
        print(f"PROBLEM {problem}")
    if failure or PROBLEMS:
        raise failure or CheckFailed("; ".join(PROBLEMS))
