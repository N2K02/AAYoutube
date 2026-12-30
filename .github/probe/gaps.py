"""Every stretch where the recorded tone is weaker than half: what an ear would notice."""
import array, math, sys
for name in sys.argv[1:]:
    raw = open(name + ".raw", "rb").read(); s = array.array("h", raw[:len(raw) // 2 * 2]); S = 240
    l = [math.sqrt(sum(x * x for x in s[i:i + S]) / S) for i in range(0, len(s) - S, S)]
    loud = sorted(l)[int(len(l) * .8)] if l else 0
    if loud < 5: print(name, "no sound", len(s)); continue
    st, out = None, []
    first = next(i for i, x in enumerate(l) if x > loud * .5); last = len(l) - next(i for i, x in enumerate(reversed(l)) if x > loud * .5)
    for i in range(first, last):
        if l[i] < loud * .5: st = i if st is None else st
        elif st is not None: out.append((round(st * .005, 2), (i - st) * 5)); st = None
    print(f"{name}: level {loud:.0f}, weaker than half (second, ms): {out}; louder than 1.3 times: {[(round(i * .005, 2), round(l[i] / loud, 2)) for i in range(first, last) if l[i] > loud * 1.3][:12]}")
