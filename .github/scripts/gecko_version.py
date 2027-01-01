#!/usr/bin/env python3
"""Resolve only exact stable versions from Mozilla's official Maven metadata."""
import argparse
import re
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path
URL = "https://maven.mozilla.org/maven2/org/mozilla/geckoview/geckoview/maven-metadata.xml"
PIN = Path(__file__).resolve().parents[2] / "gecko/gecko-version.txt"
PATTERN = re.compile(r"\d+\.\d+\.\d{14}")
def key(v):
    if not PATTERN.fullmatch(v):
        raise ValueError("not an exact stable GeckoView version")
    return tuple(map(int, v.split(".")))
def latest(data):
    versions = [v.text for v in ET.fromstring(data).findall("./versioning/versions/version") if v.text and PATTERN.fullmatch(v.text)]
    if not versions:
        raise ValueError("no stable GeckoView version in metadata")
    return max(versions, key=key)
def fetch():
    req=urllib.request.Request(URL,headers={"User-Agent":"AAYouTube-Gecko-CI"})
    with urllib.request.urlopen(req,timeout=30) as response:
        data=response.read(2_000_001)
        if len(data)>2_000_000: raise ValueError("metadata exceeds limit")
        return latest(data)
def self_test():
    assert latest(b"<metadata><versioning><versions><version>99.0.20260101000000</version><version>100.0.20260102000000</version><version>999.0.20260101000000-beta</version></versions></versioning></metadata>")=="100.0.20260102000000"
    try: latest(b"<metadata/>")
    except ValueError: pass
    else: raise AssertionError("empty metadata accepted")
if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--self-test",action="store_true")
    p.add_argument("--update",action="store_true")
    p.add_argument("--check",action="store_true")
    args=p.parse_args()
    self_test()
    if not args.self_test:
        pinned=PIN.read_text().strip()
        current=fetch()
        if key(current)<key(pinned): raise SystemExit("refusing Gecko downgrade")
        print(current)
        if args.check and current!=pinned:
            raise SystemExit("stable Gecko version changed; update the committed pin before building")
        if args.update and current!=pinned: PIN.write_text(current+"\n")
