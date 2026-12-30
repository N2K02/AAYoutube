"""Which formats YouTube's own watch page offers, where it answers without a check. Nothing is played or downloaded."""
import json, urllib.request, re, time
UA="Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36"
def get(u):
    with urllib.request.urlopen(urllib.request.Request(u,headers={"User-Agent":UA,"Accept-Language":"en-US,en"}),timeout=20) as f: return f.read().decode("utf8","replace")
def var(html,name):
    m=re.search(name+r"\s*=\s*",html)
    try: return json.JSONDecoder().raw_decode(html[m.end():])[0]
    except Exception: return {}
for v in "dQw4w9WgXcQ kJQP7kiw5Fk 60ItHLz5WEA T1tl66trXTQ zbxl4aiJo3M BddP6PYo2gs 4NRXx6U8ABQ fHI8X4OXluQ e-ORhEE9VVg jNQXAC9IVRw M7lc1UVf-VE".split():
    p=var(get("https://www.youtube.com/watch?v="+v),"ytInitialPlayerResponse"); d=p.get("videoDetails",{}); s=p.get("streamingData",{})
    print("=====",v,p.get("playabilityStatus",{}).get("status"),d.get("title"),"|",d.get("author"),d.get("lengthSeconds"),d.get("musicVideoType"),list(s))
    for f in s.get("adaptiveFormats",[])+s.get("formats",[]):
        print("  ",f.get("itag"),f.get("mimeType"),f.get("qualityLabel") or f.get("audioQuality"),"avg",f.get("averageBitrate"),"max",f.get("bitrate"),"fps",f.get("fps"),"drc",f.get("isDrc"),f.get("audioSampleRate"))
    time.sleep(1)
