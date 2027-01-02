#!/usr/bin/env python3
"""Validate the signed APK identity and engine before publishing."""
import re
import sys
from zipfile import ZipFile

def verify(apk, badging, code, name, gecko):
    package = next((line for line in badging.splitlines() if line.startswith("package: ")), "")
    fields = dict(re.findall(r"(\w+)='([^']*)'", package))
    expected = {"name": "com.aayoutube.app", "versionCode": str(code), "versionName": name}
    for field, value in expected.items():
        if fields.get(field) != value:
            raise ValueError(f"{field}: expected {value!r}, found {fields.get(field)!r}")
    with ZipFile(apk) as z:
        libs = {entry.rsplit("/", 1)[-1] for entry in z.namelist() if entry.startswith("lib/") and entry.endswith(".so")}
        engine = {"libxul.so", "libmozglue.so", "libgkcodecs.so"}
        if gecko and not engine <= libs:
            raise ValueError("Gecko engine libraries missing")
        if not gecko and engine & libs:
            raise ValueError("Gecko libraries unexpectedly packaged in WebView edition")
    print("APK edition verified:", "Gecko" if gecko else "WebView", expected)

if __name__ == "__main__":
    apk, badging_path, code, name, gecko = sys.argv[1:]
    if gecko not in ("true", "false"):
        raise ValueError("invalid engine flag")
    with open(badging_path, encoding="utf-8") as file:
        verify(apk, file.read(), code, name, gecko == "true")
