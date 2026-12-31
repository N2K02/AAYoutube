#!/usr/bin/env python3
"""Check control APK payload identity before any emulator measurement."""
import hashlib
import sys
from zipfile import ZipFile

def payload(apk):
    with ZipFile(apk) as z:
        # APK signing metadata is intentionally changed. Every shipped
        # content entry otherwise must be exact, not recompiled.
        ignore = lambda n: n.startswith("META-INF/") and n.upper().endswith((".RSA", ".SF", ".DSA", ".EC", "MANIFEST.MF"))
        return {i.filename: hashlib.sha256(z.read(i)).hexdigest()
                for i in z.infolist() if not i.is_dir() and not ignore(i.filename)}

def verify(stable, stable_resigned, candidate, native_omitted):
    a, b, c, d = map(payload, (stable, stable_resigned, candidate, native_omitted))
    if a != b:
        raise ValueError("stable re-signed control changed actual APK payload")
    native = {n for n in c if n.startswith("lib/") and n.endswith("/libaay_timed_text.so")}
    if len(native) != 4 or native & d.keys():
        raise ValueError("control did not omit exactly four Rust libraries")
    if {k: v for k, v in c.items() if k not in native} != d:
        raise ValueError("same-source Rust omitted control changed other payload entries")
    print("RUST-PROFILE-CONTROLS payloads verified; only four Rust libraries removed, stable copy unchanged")

if __name__ == "__main__":
    verify(*sys.argv[1:5])
