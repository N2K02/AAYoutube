#!/usr/bin/env python3
"""Bounded, read-only process diagnostics on a disposable CI emulator."""
import json
import os
import re
import struct
from zipfile import ZipFile
from emulator import OUT, shell

PACKAGE = "com.aayoutube.app"
MAX_REPORT = 40_000
MAP = re.compile(r"^\S+-\S+\s+([rwxps-]+)\s+([0-9a-fA-F]+)\s+\S+\s+\d+\s*(.*)$")
CATEGORIES = re.compile(
    r"(?m)^\s*(Java Heap|Native Heap|Code|Stack|Graphics|Private Other|System|TOTAL PSS|TOTAL RSS|TOTAL SWAP PSS):\s*(\d+)"
)
ROLLUP = re.compile(r"(?m)^(Rss|Pss|Pss_Anon|Pss_File|Pss_Shmem|Private_Clean|Private_Dirty|Swap|SwapPss):\s*(\d+) kB")


def rust_zip_span(apk, abi):
    """Local-file data offset, not ZIP central-directory offset. The app maps
    stored aligned native libraries directly from the identical signed APK."""
    with ZipFile(apk) as z:
        try:
            info = z.getinfo(f"lib/{abi}/libaay_timed_text.so")
        except KeyError:
            return None
    if info.compress_type != 0:
        return None
    with open(apk, "rb") as f:
        f.seek(info.header_offset)
        header = f.read(30)
    if len(header) != 30 or header[:4] != b"PK\x03\x04":
        raise ValueError("invalid native ZIP local header")
    name_len, extra_len = struct.unpack_from("<HH", header, 26)
    start = info.header_offset + 30 + name_len + extra_len
    return start, start + info.file_size


def parse_native_maps(maps, span):
    """Named library path or an executable segment inside its APK span.
    Do not confuse all ordinary base.apk mappings with the Rust library."""
    records = 0
    for line in maps.splitlines():
        m = MAP.match(line)
        if not m:
            continue
        records += 1
        perms, offset_hex, path = m.groups()
        name = path.removesuffix(" (deleted)")
        if name.endswith("/libaay_timed_text.so"):
            return True
        offset = int(offset_hex, 16)
        if span and "x" in perms and name.endswith("/base.apk") and span[0] <= offset < span[1]:
            return True
    return False if records else None


def native_mapping(pid, apk, abi):
    # Limit the returned data to mapping records that can prove this
    # library, plus the first mapping as a readability witness.
    maps = shell(f"awk 'NR == 1 || /libaay_timed_text[.]so|base[.]apk/' /proc/{pid}/maps | head -n 256", check=False)
    return parse_native_maps(maps, rust_zip_span(apk, abi))


def package_metadata():
    # No raw package dumps, account records, settings, contacts or logs.
    # Only selected metadata and size of this throwaway app's data directory.
    package = shell(f"dumpsys package {PACKAGE}", check=False)
    fields = re.findall(
        r"(?m)^\s*(versionCode|versionName|primaryCpuAbi|secondaryCpuAbi|pkgFlags|flags|codePath)=(.*?)\s*$",
        package,
    )
    data = shell(f"du -sk /data/user/0/{PACKAGE}", check=False).strip()
    size = re.match(r"^(\d+)\s", data)
    return {"fields": dict(fields), "data_kb": int(size[1]) if size else None}


def capture_pid(pid, name, apk, abi, label, detailed):
    # Capture only this owned PID; report missing detail separately rather than
    # conflating denial with zero. Full meminfo is bounded to a small report.
    report = shell(f"dumpsys meminfo -d {pid} | head -c {MAX_REPORT}", check=False)
    rollup = shell(f"head -c {MAX_REPORT} /proc/{pid}/smaps_rollup", check=False)
    if detailed:
        path = os.path.join(OUT, f"rust-profile-{label}-{pid}.txt")
        with open(path, "w") as out:
            out.write("Owned emulator process " + name + "\n" + report + "\nSMAPS ROLLUP\n" + rollup)
    categories = {key: int(size) for key, size in CATEGORIES.findall(report)}
    smaps = {key: int(size) for key, size in ROLLUP.findall(rollup)}
    return {"name": name, "pid": int(pid),
            "categories_kb": categories or None, "smaps_rollup_kb": smaps or None,
            "native_mapped": native_mapping(pid, apk, abi)}


def snapshot_after_about(apk, label):
    pid = shell(f"pidof {PACKAGE}", check=False).strip().split()
    if not pid or not pid[0].isdigit():
        return
    abi = shell("getprop ro.product.cpu.abi").strip()
    profile = capture_pid(pid[0], PACKAGE, apk, abi, label, detailed=True)
    with open(os.path.join(OUT, f"rust-profile-{label}-summary.json"), "w") as out:
        json.dump(profile, out, indent=2)
    print(f"RUST-ABOUT-MAPPING {label} {profile}", flush=True)
