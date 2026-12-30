"""What the public pages say about a video's song version and its formats. No sign-in, nothing played."""
import json, urllib.request, urllib.parse, re, time
UA="Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36"
def get(u,h={}):
    try:
        with urllib.request.urlopen(urllib.request.Request(u,headers={"User-Agent":UA,"Accept-Language":"en-US,en",**h}),timeout=20) as f: return f.read().decode("utf8","replace")
    except urllib.error.HTTPError as e: return f"HTTP {e.code}"
def var(html,name):
    m=re.search(name+r"\s*=\s*",html)
    if not m: return {}
    try: return json.JSONDecoder().raw_decode(html[m.end():])[0]
    except Exception as e: return {}
def find(o,k,out):
    if isinstance(o,dict):
        for a,b in o.items():
            if a==k: out.append(b)
            find(b,k,out)
    elif isinstance(o,list):
        for b in o: find(b,k,out)
    return out
def text(o): return o if isinstance(o,str) else (o or {}).get("simpleText") or (o or {}).get("content") or "".join(r.get("text","") for r in (o or {}).get("runs",[]))
IDS="4NRXx6U8ABQ sOnqjkJTMaA kJQP7kiw5Fk YQHsXMglC9A rOUuGvJkBrQ fJ9rUzIMcZQ e-ORhEE9VVg 2vjPBrBU-TM dQw4w9WgXcQ qkcZRdvARc4 AJn985UV_CQ 6kpGQyXfzsQ UEvOsQBu1jY 60ItHLz5WEA kXYiU_JCYtU BddP6PYo2gs".split()
for i,v in enumerate(IDS):
    h=get("https://www.youtube.com/watch?v="+v)
    p=var(h,"ytInitialPlayerResponse"); d=var(h,"ytInitialData")
    vd=p.get("videoDetails",{})
    print("\n=====",v,len(h),p.get("playabilityStatus",{}).get("status"),p.get("playabilityStatus",{}).get("reason"),"|",vd.get("title"),"|",vd.get("author"),vd.get("lengthSeconds"),vd.get("musicVideoType"))
    fs=p.get("streamingData",{}).get("adaptiveFormats",[])
    if i<4:
        for f in fs: print("  ",f.get("itag"),f.get("mimeType"),f.get("qualityLabel") or f.get("audioQuality"),f.get("averageBitrate"),f.get("contentLength"))
    ms=[x for k in ("videoDescriptionMusicSectionRenderer","horizontalCardListRenderer") for x in find(d,k,[])]
    va=find(d,"videoAttributeViewModel",[])
    for a in va[:3]: print("   attr",a.get("title"),"|",a.get("subtitle"),"|",text(a.get("secondarySubtitle")),"|", json.dumps(find(a,"watchEndpoint",[]))[:200], json.dumps(find(a,"browseEndpoint",[]))[:200])
    if ms and not va: print("   music", json.dumps(ms)[:500])
    title=(va[0].get("title") if va else vd.get("title") or "") ; art=(va[0].get("subtitle") if va else vd.get("author") or "")
    t=text(find(d,"videoPrimaryInfoRenderer",[{}])[-1].get("title") if find(d,"videoPrimaryInfoRenderer",[]) else "")
    q=f"{title or t} {art}"
    s=var(get("https://www.youtube.com/results?search_query="+urllib.parse.quote(q+" topic")),"ytInitialData")
    print("   page title",t,"| search",q)
    for r in find(s,"videoRenderer",[])[:12]:
        by=text(r.get("longBylineText")); 
        if i<6 or "Topic" in by: print("     ",r.get("videoId"),text(r.get("title"))[:50],"|",by,"|",text(r.get("lengthText")))
    time.sleep(.5)
