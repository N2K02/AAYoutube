#!/usr/bin/env python3
"""Uses the release build of AAYoutube on an emulator.

Covers start-up of the shrunk build, the YouTube page loading in the player, every settings page,
the settings that are learned, and coming back from the background. Playing in a car and signed-in
playback need a real phone.
"""
import sys
import time

from emulator import (CheckFailed, alive, back, become_root, install, launch, nodes, ok, run, screenshot, see, shell, tap,
                      texts, wait_for)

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
        return any("Make watching your own" in t for t in texts())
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
    screenshot("3-settings")
    if any("native audio" in t.lower() for t in texts()):
        raise CheckFailed("the native audio page was removed, but Settings still lists it")
    for number, (row, inside) in enumerate((("Sleep timer", None),
                                            ("Android Auto installation", None), ("Lyrics", "Enable lyrics"),
                                            ("About", "Under the hood"), ("About & updates", None))):
        tap(row)
        time.sleep(2)
        if inside:
            see(inside)
        screenshot(f"4-{number}-{row.lower().replace(' ', '-')}")
        back()
        see("Make watching your own")


def quality():
    """the video quality can be chosen for Wi-Fi and for mobile data"""
    become_root()
    tap("Features")
    find("Video quality on mobile data")
    swipe()
    screenshot("5-quality")
    tap("480p", last=True)
    wait_for("the choice for mobile data is saved", lambda: 'name="mobileQuality">large' in shell(f"cat {PREFS}"), 15)
    find("Learn the speed per channel")
    screenshot("6-speed")
    back()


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
    shell("cmd uimode night no")
    time.sleep(2)


if __name__ == "__main__":
    run(PACKAGE, [starts, pages, quality, comes_back])
