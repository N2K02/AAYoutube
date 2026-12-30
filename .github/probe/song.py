"""Which videos have a song version, and does YouTube say how the two line up? Asked without a sign-in."""
import json, urllib.request, sys, time
UA="Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36"
def post(host, ep, client, body):
    body=dict(body, context={"client":client})
    r=urllib.request.Request(f"https://{host}/youtubei/v1/{ep}?prettyPrint=false", json.dumps(body).encode(),
        {"Content-Type":"application/json","User-Agent":UA,"Origin":f"https://{host}"})
    try:
        with urllib.request.urlopen(r,timeout=20) as f: return json.load(f)
    except urllib.error.HTTPError as e:
        return {"HTTP":e.code,"body":e.read()[:300].decode("utf8","replace")}
REMIX={"clientName":"WEB_REMIX","clientVersion":"1.20261201.01.00","hl":"en","gl":"US"}
def find(o,k,out):
    if isinstance(o,dict):
        for a,b in o.items():
            if a==k: out.append(b)
            find(b,k,out)
    elif isinstance(o,list):
        for b in o: find(b,k,out)
    return out
def text(o): return "".join(r.get("text","") for r in (o or {}).get("runs",[]))
def kind(o):
    k=find(o,"musicVideoType",[]); return (k or ["?"])[0].replace("MUSIC_VIDEO_TYPE_","")
def nxt(v, host="music.youtube.com"):
    return post(host,"next",REMIX,{"videoId":v,"isAudioOnly":True,"enablePersistentPlaylistPanel":True,"tunerSettingValue":"AUTOMIX_SETTING_NORMAL"})
def row(p): return f"{p.get('videoId')} [{kind(p)}] {text(p.get('title'))[:44]!r} / {text(p.get('longBylineText'))[:40]!r} {text(p.get('lengthText'))}"
QS=["The Weeknd Blinding Lights official video","Ed Sheeran Shape of You official video","Michael Jackson Thriller official video","Luis Fonsi Despacito official video",
"Adele Hello official video","Tum Hi Ho video song","Kesariya video song Brahmastra","Alan Walker Faded","Queen Bohemian Rhapsody official video","Daft Punk Get Lucky official",
"Kaya Mauritius seggae","Cassiya sega Maurice","Taylor Swift Blank Space official video","Coldplay Hymn for the Weekend","Imagine Dragons Believer","Chaiyya Chaiyya video song","Apna Bana Le video","Linkin Park Numb official","Sia Chandelier official video","Rick Astley Never Gonna Give You Up"]
VID="EgWKAQIQAWoKEAkQChAFEAMQBA%3D%3D"
stat={}
for i,q in enumerate(QS):
    s=post("music.youtube.com","search",REMIX,{"query":q,"params":VID})
    if "HTTP" in s: print("search",s); break
    ids=[]
    for it in find(s,"musicResponsiveListItemRenderer",[]):
        w=[x for x in find(it,"watchEndpoint",[]) if x.get("videoId")]
        if w and w[0]["videoId"] not in [a for a,_ in ids]: ids.append((w[0]["videoId"],kind(w[0])))
    for v,k in ids[:3]:
        n=nxt(v); time.sleep(.3)
        if "HTTP" in n: print(v,n); continue
        items=find(n,"contents",[])
        wr=find(n,"playlistPanelVideoWrapperRenderer",[]); pl=find(n,"playlistPanelVideoRenderer",[])
        first=pl[0] if pl else {}
        cp=[w for w in wr if find(w.get("primaryRenderer"),"videoId",[])[:1]==[v]]
        stat.setdefault(k,[0,0]); stat[k][0]+=1
        print("\n",q,"|",row(first) if first else "no panel", "wrappers",len(wr),"panel",len(pl))
        for c in cp:
            stat[k][1]+=1
            for x in c["counterpart"]:
                print("   counterpart", row(x["counterpartRenderer"]["playlistPanelVideoRenderer"]))
                print("   segments", json.dumps(x.get("segmentMap"))[:900])
            break
    if i==0:
        v=ids[0][0]
        for host in ("m.youtube.com","www.youtube.com"):
            n=nxt(v,host); print("host",host,n.get("HTTP"),"wrappers",len(find(n,"playlistPanelVideoWrapperRenderer",[])))
print(stat)
