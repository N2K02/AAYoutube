#!/usr/bin/env python3
"""Same disposable emulator, same offline startup/idle scenario, exact stable/candidate APKs.

No playback, no network fixtures, no user data. CPU ticks cover only the named app
processes (not the isolated Chromium renderer). This is not a battery measurement.
"""
import json
import os
import re
import sys
import time
from emulator import OUT, CheckFailed, adb, alive, become_root, focused, install, shell, wait_for
from emulator_check import launch_times, pss_kb
from profile_rust_memory import capture_pid, package_metadata

PACKAGE = "com.aayoutube.app"


def parse_cpu_stat(line):
    # /proc/pid/stat comm can contain spaces and parentheses; the final
    # closing parenthesis precedes field 3. utime/stime are fields 14/15,
    # starttime field 22 detects process replacement/PID reuse.
    rest = line.rsplit(")", 1)[-1].split()
    if len(rest) < 20:
        return None
    return int(rest[11])+int(rest[12]), int(rest[19])


def cpu_sample():
    data = {}
    for row in shell("ps -A -o PID,NAME").splitlines():
        columns = row.split()
        if len(columns) != 2 or not columns[0].isdigit():
            continue
        pid, name = columns
        if name != PACKAGE and not name.startswith(PACKAGE + ":"):
            continue
        result = shell(f"cat /proc/{pid}/stat", check=False).strip()
        try:
            values = parse_cpu_stat(result)
        except ValueError:
            continue
        if values is not None:
            data[(pid, name, values[1])] = values[0]
    return data


def sample(apk, label, index):
    install(apk, PACKAGE)
    # Each sample uses a clean install and one identical warmup start.
    # Alternate version order in main so a warmed emulator is not credited
    # entirely to the second version.
    shell(f"pm grant {PACKAGE} android.permission.POST_NOTIFICATIONS", check=False)
    shell(f"am start -W -n {PACKAGE}/.MainActivity")
    wait_for(f"{label} APK installed and starts", lambda: focused(PACKAGE), 40)
    time.sleep(5)
    shell(f"am force-stop {PACKAGE}")
    time.sleep(1)
    launch = launch_times(shell(f"am start -W -n {PACKAGE}/.MainActivity"))
    if not launch:
        raise CheckFailed("no cold launch measurement")
    wait_for(f"{label} APK cold starts and stays in front", lambda: focused(PACKAGE), 40)
    time.sleep(10)
    alive(PACKAGE)
    before = cpu_sample()
    start = time.monotonic()
    time.sleep(10)
    after = cpu_sample()
    elapsed = time.monotonic() - start
    # Missing/new PID is explicitly unknown, not zero usage.
    same = bool(before) and before.keys() == after.keys()
    cpu = sum(after[key] - before[key] for key in before) if same else None
    if cpu is not None and cpu < 0:
        cpu = None
    # Measure each owned PID separately: package-level dumpsys can include
    # aggregate sections and unrelated/restarted renderer processes.
    memory = {}
    for pid, name, _ in after:
        memory[f"{name}:{pid}"] = pss_kb(shell(f"dumpsys meminfo {pid}", check=False))
    total = sum(memory.values()) if same and memory and all(v is not None for v in memory.values()) else None
    abi = shell("getprop ro.product.cpu.abi").strip()
    profiles = [capture_pid(pid, name, apk, abi, f"{label}-{index+1}", detailed=True)
                for pid, name, _ in after]
    result = {"launch_ms": launch, "pss_kb": total, "app_process_pss_kb": memory,
              "app_cpu_ticks": cpu, "sample_seconds": elapsed,
              "package": package_metadata(), "process_profiles": profiles}
    print(f"RUST-APP-BASELINE {label} {index+1} {result}", flush=True)
    return result


def main():
    stable, candidate = sys.argv[1:3]
    isolation = sys.argv[3:5]
    if len(isolation) not in (0, 2):
        raise CheckFailed("expected both memory isolation controls or neither")
    become_root()
    # Offline idle makes the comparison independent of transient web content.
    old_airplane = shell("settings get global airplane_mode_on").strip()
    old_wifi = shell("settings get global wifi_on").strip()
    try:
        shell("cmd connectivity airplane-mode enable")
        shell("svc wifi disable")
        time.sleep(3)
        info = {"sdk": shell("getprop ro.build.version.sdk").strip(),
                "model": shell("getprop ro.product.model").strip(),
                "scenario": "same version metadata, alternating clean installs; one warmup, cold process start, 10s settle, 10s CPU sample; owned process PSS and CPU only",
                "stable_bytes": os.path.getsize(stable),
                "candidate_bytes": os.path.getsize(candidate)}
        info["scope"] = "Synthetic offline diagnostics only; exact stable and full candidate"
        info["stable"] = []
        info["candidate"] = []
        controls = (("stable", stable), ("candidate", candidate))
        if isolation:
            stable_resigned, native_omitted = isolation
            info["scope"] += "; optional stable re-signed and candidate Rust-only omitted controls"
            info["stable-resigned"] = []
            info["native-omitted"] = []
            controls = (controls[0], ("stable-resigned", stable_resigned),
                        ("native-omitted", native_omitted), controls[-1])
        # Keep 3 true stable/candidate pairs, 2 for each optional isolation control.
        for index in range(3):
            order = controls if index < 2 else (controls[0], controls[-1])
            if index % 2:
                order = tuple(reversed(order))
            for label, apk in order:
                info[label].append(sample(apk, label, index))
        with open(os.path.join(OUT, "rust-baseline-comparison.json"), "w") as f:
            json.dump(info, f, indent=2)
    finally:
        shell(f"pm uninstall {PACKAGE}", check=False)
        shell("cmd connectivity airplane-mode " + ("enable" if old_airplane == "1" else "disable"), check=False)
        shell("svc wifi " + ("enable" if old_wifi == "1" else "disable"), check=False)


if __name__ == "__main__":
    main()
