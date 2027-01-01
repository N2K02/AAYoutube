#!/usr/bin/env python3
"""Verify signed ARM64 Gecko APK, native ELF alignment and compression mode."""
import argparse
import os
import struct
from zipfile import ZipFile, ZIP_DEFLATED, ZIP_STORED
from verify_timed_text_apk import load_alignments

BASELINE_APK_BYTES = 201_151_204
REQUIRED = ("libxul.so", "libmozglue.so", "libgkcodecs.so", "libaay_timed_text.so")

def verify(path, mode):
    with ZipFile(path) as z:
        names = z.namelist()
        libs = [n for n in names if n.startswith("lib/") and n.endswith(".so")]
        assert libs and all(n.startswith("lib/arm64-v8a/") for n in libs), "unexpected ABI"
        assert len(set(libs)) == len(libs), "duplicate native entry"
        for lib in REQUIRED:
            assert "lib/arm64-v8a/" + lib in libs, "missing " + lib
        raw_total = compressed_total = 0
        for name in libs:
            info = z.getinfo(name)
            data = z.read(info)
            assert data[4] == 2 and struct.unpack_from("<H", data, 18)[0] == 183, name
            alignments = load_alignments(data)
            assert alignments and min(alignments) >= 16384, "bad ELF alignment: " + name
            expected = ZIP_DEFLATED if mode == "compressed" else ZIP_STORED
            assert info.compress_type == expected, "unexpected native ZIP compression: " + name
            raw_total += info.file_size
            compressed_total += info.compress_size
        size = os.path.getsize(path)
        print("Gecko ARM64 ELF verification passed")
        print("GECKO_APK_BYTES", size)
        print("GECKO_NATIVE_PACKAGING", mode)
        print("GECKO_NATIVE_RAW_BYTES", raw_total)
        print("GECKO_NATIVE_ZIP_BYTES", compressed_total)
        print("GECKO_APK_DELTA_VS_BASELINE", size - BASELINE_APK_BYTES)
        # Approximate APK+extracted-native bytes, excluding user data, dex, etc.
        print("GECKO_APK_PLUS_EXTRACTED_NATIVE_ESTIMATE", size + (raw_total if mode == "compressed" else 0))
        for info in sorted((z.getinfo(n) for n in libs), key=lambda i: i.file_size, reverse=True):
            print("GECKO_NATIVE_SIZE", info.filename, info.file_size, info.compress_size)

if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("apk")
    p.add_argument("--native-packaging", choices=("compressed", "stored"), required=True)
    a = p.parse_args()
    verify(a.apk, a.native_packaging)
