"""Select a bounded, channel-specific user changelog, never commit subjects."""
import argparse
from pathlib import Path
import re
HEADERS=("Experimental","Stable")
BULLET=re.compile(r"- (Added|Fixed|Improved|Changed): [^\x00-\x1f\x7f]{1,180}")
def select(text,channel):
    if len(text.encode("utf-8"))>4096:raise ValueError("Release notes exceed 4 KiB")
    sections={};current=None
    for raw in text.splitlines():
        line=raw.strip()
        if not line:continue
        if line.startswith("## "):
            current=line[3:]
            if current not in HEADERS or current in sections:raise ValueError("Unexpected release notes section")
            sections[current]=[]
        elif current is None or not BULLET.fullmatch(line):raise ValueError("Use short user-facing release notes bullets")
        else:sections[current].append(line)
    if set(sections)!=set(HEADERS) or any(not 3<=len(v)<=8 for v in sections.values()):
        raise ValueError("Both channels need 3–8 release notes bullets")
    return "\n".join(sections[channel])
def main():
    p=argparse.ArgumentParser();p.add_argument("channel",choices=HEADERS);p.add_argument("--file",type=Path,default=Path("RELEASE_NOTES.md"));a=p.parse_args()
    print(select(a.file.read_text(encoding="utf-8"),a.channel))
if __name__=="__main__":main()
