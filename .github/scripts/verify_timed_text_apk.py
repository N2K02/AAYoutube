#!/usr/bin/env python3
"""Check final packaged Rust ABIs, native ELF and ZIP page alignment and size."""
import argparse
from pathlib import Path
import struct
from zipfile import ZipFile

ABIS = ("arm64-v8a", "armeabi-v7a", "x86_64", "x86")


def load_alignments(data):
    if data[:4] != b"\x7fELF" or data[5] != 1:
        raise ValueError("expected little-endian ELF")
    if data[4] == 2:
        phoff, = struct.unpack_from("<Q", data, 32)
        phentsize, phnum = struct.unpack_from("<HH", data, 54)
        alignment_offset, alignment_format = 48, "<Q"
    elif data[4] == 1:
        phoff, = struct.unpack_from("<I", data, 28)
        phentsize, phnum = struct.unpack_from("<HH", data, 42)
        alignment_offset, alignment_format = 28, "<I"
    else:
        raise ValueError("unexpected ELF class")
    result = []
    for n in range(phnum):
        offset = phoff + n * phentsize
        kind, = struct.unpack_from("<I", data, offset)
        if kind == 1:  # PT_LOAD
            align, = struct.unpack_from(alignment_format, data, offset + alignment_offset)
            result.append(align)
    return result


def inspect(path):
    rows = []
    machine_ids = {"arm64-v8a": (2, 183), "armeabi-v7a": (1, 40), "x86_64": (2, 62), "x86": (1, 3)}
    libraries = ("libaay_timed_text.so", "libn2k02_network_jni.so", "libn2k02_updater_metadata.so")
    with ZipFile(path) as z, open(path, "rb") as raw:
        for lib in libraries:
            expected = {f"lib/{abi}/{lib}" for abi in ABIS}
            entries = [name for name in z.namelist() if name.endswith("/" + lib)]
            if set(entries) != expected or len(entries) != len(expected):
                raise ValueError("wrong native ABI entries " + lib)
            for abi in ABIS:
                name = f"lib/{abi}/{lib}"
                info = z.getinfo(name)
                data = z.read(info)
                cls, machine = machine_ids[abi]
                aligns = load_alignments(data)
                if data[4] != cls or struct.unpack_from("<H", data, 18)[0] != machine:
                    raise ValueError("wrong native ELF machine " + name)
                if not aligns or min(aligns) < 16384:
                    raise ValueError("bad native ELF alignment " + name)
                if info.compress_type == 0:  # Direct mmap requires aligned ZIP entry bytes.
                    raw.seek(info.header_offset)
                    header = raw.read(30)
                    name_length, extra_length = struct.unpack_from("<HH", header, 26)
                    start = info.header_offset + 30 + name_length + extra_length
                    if start % 16384:
                        raise ValueError("stored native library isn't 16KiB aligned " + name)
                rows.append((lib, abi, info.file_size, info.compress_size))
    updater = [row for row in rows if row[0] == "libn2k02_updater_metadata.so"]
    if sum(r[2] for r in updater) > 512 * 1024 or sum(r[3] for r in updater) > 256 * 1024:
        raise ValueError("new updater metadata native size budget exceeded")
    print(f"RUST-APK bytes={path.stat().st_size}")
    for lib, abi, raw, compressed in rows:
        print(f"RUST-APK-NATIVE {lib} {abi} raw={raw} zip={compressed} ELF+ZIP alignment verified")
    return rows


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("apk", type=Path)
    p.add_argument("--baseline", type=Path)
    a = p.parse_args()
    inspect(a.apk)
    if a.baseline:
        print(f"RUST-APK-COMPARE stable={a.baseline.stat().st_size} candidate={a.apk.stat().st_size} delta={a.apk.stat().st_size-a.baseline.stat().st_size}")
