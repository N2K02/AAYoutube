#!/usr/bin/env python3
"""Uses the release build of AAYoutube on an emulator.

Covers start-up of the shrunk build, the YouTube page loading in the player, every settings page,
the settings that are learned, and coming back from the background. Playing in a car and signed-in
playback need a real phone.
"""
import sys
import time
import json
import os
import re
import struct
import shlex
import xml.etree.ElementTree as ET

from emulator import (OUT, CheckFailed, adb, alive, back, become_root, focused, install, launch, nodes, ok, run, screenshot, see, shell, tap,
                      texts, wait_for)

from profile_rust_memory import snapshot_after_about
from neutral_palette import assert_neutral_dark, verify_palette_fixture

PACKAGE = "com.aayoutube.app"
PREFS = f"/data/data/{PACKAGE}/shared_prefs/aay_features.xml"


def swipe():
    shell("input swipe 540 1700 540 700 300")
    time.sleep(1)


def find(text, swipes=8):
    for _ in range(swipes):
        if any(text in t for t in texts()):
            ok(f"found {text!r}")
            return
        swipe()
    raise CheckFailed(f"never found {text!r}: {texts()}")


def status_bar_contrast(raw, dark):
    """Require contrasting clock glyphs on the actual opaque status bar.
    Raw Android screencap header is 12/16 bytes followed by packed RGBA/RGBX.
    Sample only top-left (clock), not media, battery color, or app content.
    """
    if len(raw) < 12: raise ValueError("missing raw screenshot")
    width, height, fmt = struct.unpack_from("<III", raw)
    header = len(raw) - width * height * 4
    if not (100 <= width <= 4096 and 100 <= height <= 4096 and fmt in (1,2,5) and header in (12,16)):
        raise ValueError("unexpected raw screenshot layout")
    levels = []
    for y in range(height // 20):
        for x in range(width // 5):
            at = header + (y * width + x) * 4
            levels.append(sum(raw[at:at+3]) // 3)
    levels.sort()
    background = levels[len(levels)//2]
    marks = sum(1 for value in levels if value >= 195) if dark else sum(1 for value in levels if value <= 65)
    minimum = max(25, width * height // 80000)
    return (background <= 90 if dark else background >= 165) and marks >= minimum


def check_status_bar_contrast(dark):
    wait_for("light clock glyphs in dark mode" if dark else "dark clock glyphs in light mode",
             lambda: status_bar_contrast(adb("exec-out", "screencap", binary=True, timeout=15), dark), 15)



def title_matches(text, title):
    return text == title or any(text.startswith(title + sep) for sep in (",", "\n", "; "))


def find_setting(label):
    """Real scrollable native menu, including merged grouped row accessibility."""
    for direction in ((700,1700), (1700,700)):
        for _ in range(7):
            if any(title_matches(text, label) for text in texts()):
                return
            shell(f"input swipe 540 {direction[0]} 540 {direction[1]} 300")
            time.sleep(.7)
    raise CheckFailed(f"menu never shows {label!r}")


def tap_setting(label):
    find_setting(label)
    matches = [n for n in nodes() if title_matches(n[0], label)]
    # Select exact title if present, otherwise its uniquely labelled merged action.
    exact = [n for n in matches if n[0] == label]
    choices = exact or matches
    if not choices:
        raise CheckFailed("No actionable setting " + label)
    _, x, y = choices[0]
    shell(f"input tap {x} {y}")
    time.sleep(1.2)


def menu_visible():
    visible = texts()
    return "Settings" in visible and any(section in visible for section in ("Playback", "Tools", "App"))


def dashboard_toggle():
    """Actual shared switch semantics and the existing preference action."""
    find("Low background video quality")
    def node():
        nodes()  # refresh the live hierarchy
        root = ET.fromstring(shell("cat /sdcard/ui.xml"))
        choices = [x for x in root.iter("node") if x.get("checkable") == "true" and x.get("clickable") == "true"
                   and x.get("enabled") == "true" and any(
                   title_matches(child.get(key, ""), "Low background video quality")
                   for child in x.iter("node") for key in ("text", "content-desc"))]
        if len(choices) > 1:
            raise CheckFailed("Duplicate grouped background quality switch")
        value = choices[0] if choices else None
        if value is None: return None
        bounds = [int(x) for x in re.findall(r"-?\d+", value.get("bounds", ""))]
        return (bounds, value.get("checked") == "true") if len(bounds) == 4 else None
    bounds, initial = wait_for("labelled accessible background quality switch", node, 20)
    def click(bounds):
        shell(f"input tap {(bounds[0]+bounds[2])//2} {(bounds[1]+bounds[3])//2}")
    click(bounds)
    wait_for("shared switch saves the toggled preference", lambda:
             f'name="smartSongMode" value="{str(not initial).lower()}"' in shell(f"cat {PREFS}"), 20)
    bounds, _ = wait_for("shared switch remains accessible", node, 20)
    click(bounds)
    wait_for("restoring original background quality choice", lambda:
             f'name="smartSongMode" value="{str(initial).lower()}"' in shell(f"cat {PREFS}"), 20)
    screenshot("dashboard-smart-song-switch")


def settings():
    # The controls hide by themselves; any touch on the page shows them again.
    def shown():
        shell("input swipe 540 1200 540 1150 50")
        time.sleep(0.5)
        button = [n for n in nodes() if n[0] == "Settings"]
        if not button:
            return False
        # Tap at once, before they hide again.
        shell(f"input tap {button[0][1]} {button[0][2]}")
        time.sleep(1.5)
        return menu_visible()
    wait_for("the controls appear on touch and lead to Settings", shown, 60)


def starts():
    """release build starts and YouTube loads in it"""
    install(sys.argv[1], PACKAGE)
    shell(f"am start -W -n {PACKAGE}/.MainActivity")
    time.sleep(6)
    alive(PACKAGE)
    screenshot("1-first-start")
    shell(f"pm grant {PACKAGE} android.permission.POST_NOTIFICATIONS", check=False)
    launch(PACKAGE, ".MainActivity")
    if any("Not now" == t for t in texts()):
        tap("Not now")
    time.sleep(12)
    screenshot("2-home")


def pages():
    """every settings page opens, and Back returns to Settings"""
    settings()
    see("Playback")
    see("Tools")
    screenshot("3-settings")
    if any("native audio" in t.lower() for t in texts()):
        raise CheckFailed("the native audio page was removed, but Settings still lists it")
    for number, (row, inside) in enumerate((("Sleep timer", None),
                                            ("Android Auto installation", None), ("Lyrics", "Enable lyrics"),
                                            ("About", "Under the hood"), ("About & updates", None))):
        tap_setting(row)
        time.sleep(2)
        if inside:
            see(inside)
        if row == "Sleep timer":
            def amount():
                nodes()
                root = ET.fromstring(shell("cat /sdcard/ui.xml"))
                return next((int(n.get("text")) for n in root.iter("node")
                             if n.get("class") == "android.widget.EditText" and n.get("text", "").isdigit()), None)
            initial = wait_for("timer duration field", amount, 20)
            if initial < 24:
                tap("Increase duration")
                wait_for("timer adjustment", lambda: amount() == initial + 1, 15)
                tap("Decrease duration")
            else:
                tap("Decrease duration")
                wait_for("timer adjustment", lambda: amount() == initial - 1, 15)
                tap("Increase duration")
            wait_for("original timer duration restored", lambda: amount() == initial, 15)
            see("Duration")
        if row == "About & updates":
            find("Experimental updates")
            if any("Automatic installation (Shizuku)" in text for text in texts()):
                raise CheckFailed("Unsafe automatic installation control exposed on manual-only host")
            package_dump = shell(f"dumpsys package {PACKAGE}")
            if "moe.shizuku.manager.permission.API_V23" in package_dump or "rikka.shizuku.ShizukuProvider" in package_dump:
                raise CheckFailed("Manual-only update host gained Shizuku privilege declaration")
            jobs = shell("dumpsys jobscheduler", check=False)
            if f"{PACKAGE}/dev.n2k02.updater.AutoUpdateJobService" in jobs:
                raise CheckFailed("Manual-only host unexpectedly scheduled automatic install work")
            ok("Manual updater remains available without Shizuku authorization or automatic switch")
            logs = shell("logcat -d -s N2K02Updater:I", check=False)
            native = "Rust metadata object scan active" in logs or "Rust metadata array scan active" in logs
            with open(os.path.join(OUT, "updater-native-metadata.json"), "w") as output:
                json.dump({"actual_native_metadata_scan": native}, output)
            print("Actual public updater native metadata scan: " + str(native), flush=True)
        if row == "About":
            # Actual release APK, actual JNI symbol + synthetic native parse.
            # About is deliberately the first load point for this diagnostic.
            find("Rust (verified)")
            ok("bundled Rust timed-text JNI parsed a synthetic fixture")
            wait_for("actual minified recovery decision parity",
                     lambda: "RECOVERY_AUDIO_DECISION_SYNTHETIC_OK" in shell("logcat -d -s AAY-RECOVERY:I", check=False), 15)
            snapshot_after_about(sys.argv[1], "candidate-after-about")
        screenshot(f"4-{number}-{row.lower().replace(' ', '-')}")
        back()
        wait_for("Back returns to grouped Settings", menu_visible, 20)


def control_fallback():
    """Same-source Rust-omitted throwaway APK retains actual Kotlin fallback."""
    settings()
    tap_setting("About")
    see("Under the hood")
    find("Kotlin fallback")
    ok("Rust-omitted control APK uses Kotlin fallback")
    snapshot_after_about(sys.argv[1], "native-omitted-after-about")
    back()
    wait_for("Back returns to grouped Settings", menu_visible, 20)
    back()


def mobile_quality_target(points, wanted):
    """Only select the resolution below the *mobile* heading, never Wi-Fi."""
    headings = [y for label, _, y in points if label == "Video quality on mobile data"]
    if len(headings) != 1:
        return None
    top = headings[0]
    below = [y for label, _, y in points if label.startswith("Picture in picture") and y > top]
    bottom = min(below) if below else float("inf")
    hits = [(x, y) for label, x, y in points if label == wanted and top < y < bottom]
    return hits[0] if len(hits) == 1 else None


def select_mobile_quality(wanted):
    find("Video quality on mobile data")
    for _ in range(8):
        points = nodes()
        target = mobile_quality_target(points, wanted)
        if target:
            screenshot("5-quality")
            shell(f"input tap {target[0]} {target[1]}")
            return
        # Keep the section heading on screen; the old full-page swipe overshot
        # a compact group and left only the last resolution buttons visible.
        if any(label == "Video quality on mobile data" for label, _, _ in points):
            shell("input swipe 540 1550 540 1250 350")
        else:
            shell("input swipe 540 1250 540 1550 350")
        time.sleep(.8)
    raise CheckFailed("Cannot find uniquely labelled mobile resolution " + wanted)


def audio_compatibility_target(points, wanted):
    """The explanation describes each label too. Only a unique exact button is actionable."""
    if wanted not in ("Auto (default)", "Prefer AAC-LC", "Prefer Opus"):
        return None
    hits = [(x, y) for label, x, y in points if label == wanted]
    return hits[0] if len(hits) == 1 else None


def select_audio_compatibility(wanted, click=True):
    # A long paragraph can be visible while the wrapping buttons are below it.
    if not audio_compatibility_target(nodes(), wanted):
        if not any("Audio compatibility" in text for text in texts()):
            find_setting("Audio compatibility")
    for direction in ((1550,1250), (1250,1550)):
        for _ in range(12):
            target = audio_compatibility_target(nodes(), wanted)
            if target:
                if click:
                    shell(f"input tap {target[0]} {target[1]}")
                    time.sleep(1.2)
                return
            shell(f"input swipe 540 {direction[0]} 540 {direction[1]} 350")
            time.sleep(.8)
    raise CheckFailed("Cannot find unique audio compatibility button " + wanted)


def quality():
    """the video quality can be chosen for Wi-Fi and for mobile data"""
    become_root()
    tap_setting("Features")
    dashboard_toggle()
    select_mobile_quality("480p")
    wait_for("the choice for mobile data is saved", lambda: 'name="mobileQuality">large' in shell(f"cat {PREFS}"), 15)
    # Actual installed minified Settings controls, persisted on-device.
    for label, value in (("Prefer AAC-LC", "aac-lc"), ("Prefer Opus", "opus")):
        select_audio_compatibility(label)
        wait_for("audio compatibility saves " + value, lambda:
                 f'name="audioCompatibility">{value}<' in shell(f"cat {PREFS}"), 15)
    screenshot("audio-compatibility-opus")
    # Restart the disposable signed emulator app for the documented
    # next-document apply path. This is never performed on the owner's phone.
    shell(f"am force-stop {PACKAGE}")
    launch(PACKAGE, ".MainActivity")
    wait_for("audio preference persists after process restart", lambda:
             'name="audioCompatibility">opus<' in shell(f"cat {PREFS}"), 20)
    settings()
    tap_setting("Features")
    select_audio_compatibility("Prefer Opus", click=False)
    screenshot("audio-compatibility-reopened")
    select_audio_compatibility("Auto (default)")
    wait_for("audio compatibility restores Auto", lambda:
             'name="audioCompatibility">auto<' in shell(f"cat {PREFS}"), 15)
    screenshot("audio-compatibility-settings")
    # Leave Auto, default behavior intact before all other playback checks.
    find("Learn the speed per channel")
    screenshot("6-speed")
    back()


def platform_palette_signature(log, dark):
    mode = "true" if dark else "false"
    pattern = rf"platform palette dark={mode} primary=([0-9A-F]{{6}}) selected=([0-9A-F]{{6}}) surface=([0-9A-F]{{6}}) background=([0-9A-F]{{6}})"
    matches = re.findall(pattern, log)
    return matches[-1] if matches else None


def exact_color_pixels(raw, color):
    w, h, fmt = struct.unpack_from("<III", raw)
    head = len(raw) - w*h*4
    if not (100 <= w <= 4096 and 100 <= h <= 4096 and fmt in (1,2,5) and head in (12,16)):
        raise ValueError("invalid Settings screenshot")
    expected = bytes.fromhex(color)
    return sum(raw[head+(y*w+x)*4:head+(y*w+x)*4+3] == expected
               for y in range(h*5//100,h*92//100)
               for x in range(w*2//100,w*98//100))


def check_system_palettes():
    """Two actual Monet palettes in both modes on this disposable signed emulator.
    App-reported platform roles must match pixels on the actual native Settings surface.
    """
    old = shell("settings get secure theme_customization_overlay_packages", check=False).strip()
    def capture(seed, dark, previous, name):
        shell("cmd uimode night " + ("yes" if dark else "no"))
        payload = json.dumps({"android.theme.customization.system_palette": seed,
                              "android.theme.customization.theme_style": "TONAL_SPOT"}, separators=(",",":"))
        shell("settings put secure theme_customization_overlay_packages " + shlex.quote(payload))
        time.sleep(3)
        if not menu_visible():
            settings()
        def observed():
            sig = platform_palette_signature(shell("logcat -d -s AAYouTube-UI:D", check=False), dark)
            if not sig or (previous and (sig[0] == previous[0] or sig[1] == previous[1])):
                return None
            raw = adb("exec-out", "screencap", binary=True, timeout=15)
            if not status_bar_contrast(raw, dark) or exact_color_pixels(raw, sig[0]) < 8:
                return None
            if dark:
                assert_neutral_dark(raw)
            return sig
        sig = wait_for("actual Settings follows system palette " + name, observed, 50)
        screenshot("system-palette-" + name)
        return sig
    try:
        da = capture("006E3C", True, None, "dark-a")
        db = capture("B3261E", True, da, "dark-b")
        lb = capture("B3261E", False, None, "light-b")
        la = capture("006E3C", False, lb, "light-a")
        record = {"darkA":da,"darkB":db,"lightA":la,"lightB":lb}
        with open(os.path.join(OUT,"system-palette.json"),"w") as f:
            json.dump(record,f,indent=2)
        print("SIGNED SYSTEM PALETTES",record,flush=True)
    finally:
        if old and old != "null":
            shell("settings put secure theme_customization_overlay_packages " + shlex.quote(old))
        else:
            shell("settings delete secure theme_customization_overlay_packages")
        shell("cmd uimode night no")
        time.sleep(3)
        if not menu_visible():
            settings()


def comes_back():
    """the app survives the background, rotation and dark mode"""
    back()
    shell("input keyevent KEYCODE_HOME")
    time.sleep(4)
    alive(PACKAGE)
    launch(PACKAGE, ".MainActivity")
    shell("settings put system accelerometer_rotation 0; settings put system user_rotation 1")
    time.sleep(3)
    screenshot("7-landscape")
    shell("settings put system user_rotation 0; cmd uimode night yes")
    time.sleep(3)
    settings()
    screenshot("8-dark-settings")
    check_status_bar_contrast(True)
    verify_palette_fixture()
    assert_neutral_dark(adb("exec-out", "screencap", binary=True, timeout=15))
    shell("cmd uimode night no")
    time.sleep(2)
    check_status_bar_contrast(False)
    screenshot("8-light-after-live-change")
    check_system_palettes()


def large_text():
    """Settings remains reachable and identifiable at large font scale in dark mode."""
    old = shell("settings get system font_scale").strip()
    try:
        shell("settings put system font_scale 1.3; cmd uimode night yes")
        time.sleep(3)
        if not menu_visible():
            settings()
        wait_for("Back returns to grouped Settings", menu_visible, 20)
        find_setting("Features")
        screenshot("9-dark-large-settings")
        check_status_bar_contrast(True)
        tap_setting("About")
        see("Under the hood")
        screenshot("10-dark-large-about")
        back()
    finally:
        if old and old != "null":
            shell(f"settings put system font_scale {float(old)}")
        else:
            shell("settings delete system font_scale")
        shell("cmd uimode night no")
        time.sleep(2)


def launch_times(output):
    return {key.lower(): int(value) for key, value in re.findall(r"(?m)^(ThisTime|TotalTime|WaitTime):\s*(\d+)\s*$", output)}


def pss_kb(output):
    values = [int(v) for v in re.findall(r"TOTAL PSS:\s*(\d+)", output)]
    if not values:
        values = [int(v) for v in re.findall(r"(?m)^\s*TOTAL\s+(\d+)\s+\d+", output)]
    return sum(values) if values else None


def baseline():
    """Collect three cold launches and process memory, not real-device battery measurements."""
    samples = []
    for index in range(3):
        # Only before a measured cold launch; never during or after the Quit assertion.
        shell(f"am force-stop {PACKAGE}")
        time.sleep(1)
        times = launch_times(shell(f"am start -W -n {PACKAGE}/.MainActivity"))
        if not times:
            raise CheckFailed("cold-start timing unavailable")
        wait_for("app is in front after measured launch", lambda: focused(PACKAGE), 40)
        time.sleep(5)
        memory = pss_kb(shell(f"dumpsys meminfo {PACKAGE}", check=False))
        samples.append({"sample": index + 1, "launch_ms": times, "total_pss_kb": memory})
    with open(os.path.join(OUT, "performance-baseline.json"), "w") as out:
        json.dump({"sdk": shell("getprop ro.build.version.sdk").strip(),
                   "model": shell("getprop ro.product.model").strip(),
                   "display": shell("wm size").strip(), "scenario": "cold start, home, 5s settle",
                   "samples": samples, "battery": "not measured on emulator"}, out, indent=2)


def service_records(output):
    return [line for line in output.splitlines() if "ServiceRecord{" in line and f"{PACKAGE}/" in line]


def active_jobs(output):
    # Ignore historical/registered jobs; only active/running records.
    active = re.split(r"(?mi)^\s*(?:active|running) jobs:\s*$", output, maxsplit=1)
    if len(active) < 2:
        return None
    section = re.split(r"(?mi)^\s*(?:pending jobs|registered jobs|job history|job concurrency manager):", active[1], maxsplit=1)[0]
    return [line for line in section.splitlines() if PACKAGE in line]


def is_quiet():
    if focused(PACKAGE):
        return False
    service_dump = shell(f"dumpsys activity services {PACKAGE}")
    jobs_dump = shell("dumpsys jobscheduler")
    power = shell("dumpsys power")
    jobs = active_jobs(jobs_dump)
    with open(os.path.join(OUT, "quit-resources.json"), "w") as out:
        json.dump({"service_records": service_records(service_dump), "active_jobs": jobs,
                   "active_job_coverage": "unavailable: unrecognized heading" if jobs is None else "observed"}, out, indent=2)
    if service_records(service_dump) or jobs:
        return False
    if any(("WakeLock" in line or "PARTIAL_WAKE_LOCK" in line) and
           ("AAYouTube:BackgroundAudio" in line or "AAYoutube:media-hold" in line) for line in power.splitlines()):
        return False
    return True


def quit_app():
    """Tap the real Quit control, then verify no activity, service, active job or app-owned wake lock restarts."""
    def shown():
        shell("input swipe 540 1200 540 1150 50")
        time.sleep(0.5)
        button = [n for n in nodes() if n[0] == "Quit AAYoutube"]
        if not button:
            return False
        shell(f"input tap {button[0][1]} {button[0][2]}")
        return True
    wait_for("Quit control tapped", shown, 60)
    wait_for("foreground and resources released after normal Quit", is_quiet, 30)
    for _ in range(8):
        time.sleep(1)
        if not is_quiet():
            raise CheckFailed("app service, active job, wake lock or foreground restarted after Quit")
    screenshot("11-after-quit")


if __name__ == "__main__":
    if "--fallback-only" in sys.argv:
        run(PACKAGE, [starts, control_fallback, quit_app], final_stops_app=True)
    else:
        run(PACKAGE, [starts, pages, quality, comes_back, large_text, baseline, quit_app], final_stops_app=True)
