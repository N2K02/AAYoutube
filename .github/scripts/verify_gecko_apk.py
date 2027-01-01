#!/usr/bin/env python3
"""Verify only ARM64 native libraries, Gecko and Rust presence, and ELF alignment."""
import sys
import struct
from zipfile import ZipFile
from verify_timed_text_apk import load_alignments
with ZipFile(sys.argv[1]) as z:
    libs=[n for n in z.namelist() if n.startswith("lib/") and n.endswith(".so")]
    assert libs and all(n.startswith("lib/arm64-v8a/") for n in libs), "unexpected ABI"
    assert "lib/arm64-v8a/libxul.so" in libs, "missing Gecko"
    assert "lib/arm64-v8a/libaay_timed_text.so" in libs, "missing Rust"
    for name in libs:
        data=z.read(name)
        assert data[4]==2 and struct.unpack_from("<H",data,18)[0]==183,name
        assert min(load_alignments(data))>=16384,"bad ELF alignment: "+name
    print("Gecko ARM64 ELF verification passed")
    print("GECKO_APK_BYTES", __import__("os").path.getsize(sys.argv[1]))
    for info in sorted((z.getinfo(n) for n in libs), key=lambda i:i.file_size, reverse=True):
        print("GECKO_NATIVE_SIZE", info.filename, info.file_size, info.compress_size)
