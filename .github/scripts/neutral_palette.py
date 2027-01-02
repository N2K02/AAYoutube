"""Actual signed-app Settings screenshot color contract; no media pixels."""
from collections import Counter
import struct

def assert_neutral_dark(raw):
    width, height, fmt = struct.unpack_from("<III", raw)
    head = len(raw) - width * height * 4
    if not (100 <= width <= 4096 and 100 <= height <= 4096 and fmt in (1,2,5) and head in (12,16)):
        raise AssertionError("invalid raw Settings screenshot")
    pixels = Counter()
    # Exclude the OS status and navigation bars. Exercise both full-width root
    # and grouped cards, not a handpicked neutral patch near the edge.
    for y in range(height*7//100, height*92//100, 4):
        for x in range(width*2//100, width*98//100, 4):
            at = head + (y*width+x)*4
            pixels[tuple(raw[at:at+3])] += 1
    count = sum(pixels.values())
    dark_neutral = sum(n for rgb,n in pixels.items() if max(rgb)<=90 and max(rgb)-min(rgb)<=5)
    near_black = sum(n for rgb,n in pixels.items() if max(rgb)<=36 and max(rgb)-min(rgb)<=5)
    broad_accent = [(rgb,n) for rgb,n in pixels.most_common() if n/count>=.045 and max(rgb)-min(rgb)>12]
    top = [(rgb,round(n/count,3)) for rgb,n in pixels.most_common(6)]
    assert dark_neutral/count >= .76 and near_black/count >= .14 and not broad_accent, (
        "dark Settings expected neutral charcoal/near-black without large accent panes",top,
        round(dark_neutral/count,3),round(near_black/count,3),broad_accent)
    print("NEUTRAL-DARK-SETTINGS", top, flush=True)

def verify_palette_fixture():
    w,h=120,200
    def fixture(rgb):
        return struct.pack("<IIII",w,h,1,0)+bytes((*rgb,255))*(w*h)
    assert_neutral_dark(fixture((24,24,24)))
    try:
        assert_neutral_dark(fixture((22,31,47)))
    except AssertionError:
        return
    raise AssertionError("navy colors must be rejected")
