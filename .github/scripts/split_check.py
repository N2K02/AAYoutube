#!/usr/bin/env python3
"""Throwaway: the shared map next to another app on one phone (split screen)."""
import re, sys, time
import map_check as m
import standin
from emulator import CheckFailed, adb, become_root, install, nodes, screenshot, sdk, shell, texts, wait_for
from sound_check import begin

WM = "dumpsys activity service SystemUIService WMShell splitscreen "

def task(package):
    for line in shell("am stack list", check=False).splitlines():
        hit = re.search(r"taskId=(\d+): " + re.escape(package), line)
        if hit: return hit.group(1)

def where(note):
    print(f"-- {note}", flush=True)
    for line in shell("am stack list", check=False).splitlines():
        if "standinmap" in line or "settings" in line: print("   ", line.strip()[:200], flush=True)
    print("    log:", m.said(r"AAYouTube-MAP: .*")[-5:], flush=True)
    screenshot(re.sub(r"\W+", "-", note))

def inside():
    """Both apps seen at once, each on a part of the screen."""
    rows = [l for l in shell("am stack list", check=False).splitlines() if ("standinmap" in l or "com.android.settings" in l)]
    return len([r for r in rows if "visible=true" in r]) >= 2

def split():
    shell("am start -W -a android.settings.SETTINGS")
    time.sleep(2)
    m.open_map(); time.sleep(2)
    a, b = task("com.android.settings"), task(m.MAP)
    print("    tasks", a, b, flush=True)
    print("    help:", shell(WM + "help", check=False)[-900:], flush=True)
    for way in (f"moveToSideStage {a} 1", f"moveToSideStage {b} 0"):
        print("   ", way, shell(WM + way, check=False).strip()[-200:], flush=True)
        time.sleep(3)
        if inside(): return True
    # by the phone's own way: recent apps, the app's icon, Split screen
    m.open_map(); time.sleep(2)
    shell("input keyevent KEYCODE_APP_SWITCH"); time.sleep(3)
    print("    recents:", texts()[:20], flush=True)
    for word in ("A map", "Split screen", "Split top", "Settings"):
        hit = [n for n in nodes() if n[0] == word]
        if hit: shell(f"input tap {hit[0][1]} {hit[0][2]}"); time.sleep(2.5)
    return inside()

def answer():
    """Android's question, without opening the map before."""
    shell(f"am start -n {m.PACKAGE}/.MapShareActivity"); time.sleep(4)
    for _ in range(6):
        seen = nodes(); words = {n[0]: n for n in seen}
        print("    question:", [n[0][:30] for n in seen][:12], flush=True)
        for name in ("A map", "Next", "Share one app"):
            if name in words:
                shell(f"input tap {words[name][1]} {words[name][2]}"); time.sleep(3)
                if name == "A map": return
                break

def main(apk, map_apk):
    install(apk, m.PACKAGE); adb("install", "-r", map_apk)
    if sdk() >= 37: shell(f"am compat disable DEFAULT_ENABLE_CERTIFICATE_TRANSPARENCY {m.PACKAGE}; am compat disable 407952621 {m.PACKAGE}", check=False)
    standin.send_here(m.PACKAGE)
    shell(f"pm grant {m.PACKAGE} android.permission.POST_NOTIFICATIONS; settings put global hide_error_dialogs 1; svc power stayon true", check=False)
    begin(autoPip=False, topMenuTimeoutSeconds=3, mapCard=True)
    shell("logcat -c"); m.car(on=True)
    wait_for("a note on the phone", m.noted, 30)
    print("== split first, then shared", flush=True)
    m.expect(split(), "the map and another app side by side")
    where("split")
    answer(); time.sleep(5); where("shared from split")
    m.expect(bool(m.said("sharing started")), "sharing started")
    m.expect(inside(), "still side by side after the pick")
    m.expect(m.box(m.shot("split-car")) is not None, "the map is on the car's screen")
    print("== shared full screen, then split", flush=True)
    m.open_map(); time.sleep(3); where("full again")
    m.expect(split(), "side by side again"); time.sleep(4); where("split again")
    m.expect(m.box(m.shot("again-car")) is not None, "the map stays on the car's screen")
    print("== another app covers the map", flush=True)
    shell("am start -W -a android.intent.action.MAIN -c android.intent.category.HOME"); time.sleep(4); where("home")

if __name__ == "__main__":
    become_root(); shell("logcat -G 16M")
    standin.SIZE, standin.RATE, standin.FPS, standin.SECONDS = "1280x720", "1500k", 30, 900
    standin.start()
    try: main(*sys.argv[1:3])
    except CheckFailed: screenshot("failure"); print("screen:", texts()); raise
    print("PROBLEMS", m.PROBLEMS)
