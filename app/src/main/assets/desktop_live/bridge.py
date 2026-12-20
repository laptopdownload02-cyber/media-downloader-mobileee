"""Android public live metadata bridge using the user's desktop resolvers."""
from __future__ import annotations
import json
import sys
import urllib.request
from urllib.parse import urlparse, urljoin
from . import idn, showroom, directlive, hlsquality, tiktok_public

def https(url):
    try:
        p=urlparse(url)
        return p.scheme=="https" and bool(p.hostname) and not p.username and not p.password
    except (ValueError, TypeError):
        return False

def fetch(url, referer, timeout=4):
    if not https(url):
        raise ValueError("HTTPS stream required")
    req=urllib.request.Request(url,headers={"User-Agent":directlive.UA,"Referer":referer,"Cache-Control":"no-cache"})
    with urllib.request.urlopen(req,timeout=timeout) as response:
        raw=response.read(directlive.MAX_MANIFEST+1)
        if len(raw)>directlive.MAX_MANIFEST or not https(response.geturl()):
            raise ValueError("Manifest rejected")
        return response.geturl(),raw.decode("utf-8-sig")

def classify(url):
    host=(urlparse(url).hostname or "").lower()
    if host in ("idn.app", "www.idn.app"): return "IDN"
    if host in ("showroom-live.com", "www.showroom-live.com"): return "SHOWROOM"
    if host in ("tiktok.com","www.tiktok.com","m.tiktok.com"):
        try:tiktok_public.handle(url);return "TIKTOK"
        except ValueError:pass
    if urlparse(url).path.lower().endswith(".m3u8"): return "HLS"
    return ""

def resolve(url, exact=0, reconnect=False, previous=None, cookie=None, inspect=False):
    if not https(url): return {"state":"unknown"}
    kind=classify(url)
    title=""
    thumb=""
    streams=[]
    referer=url
    if kind=="IDN":
        state, stream, title=idn.resolve_status(url,timeout=5,reconnecting=reconnect,previous_stream=previous)
        if state=="ended": return {"state":"ended","title":title or ""}
        if stream: streams=[stream]
        referer="https://www.idn.app/"
    elif kind=="SHOWROOM":
        room=showroom.inspect_room(url,cookie_file=cookie,timeout=6)
        title=room["title"];thumb=room["thumb"]
        if room["status"]=="offline": return {"state":"ended","title":title}
        streams=[item["url"] for item in room["streams"]]
        referer="https://www.showroom-live.com/"
    elif kind=="TIKTOK":
        room=tiktok_public.resolve(url)
        title=room.title
        if room.offline:return {"state":"ended","title":title}
        if not room.room_id:return {"state":"unknown"}
        referer=tiktok_public.REFERER
        known=[item for item in room.ordered() if 144<=item.height<=4320]
        heights=sorted({item.height for item in known},reverse=True)
        eligible=[item for item in known if item.kind=="FLV" and (not exact or item.height==exact)]
        if eligible:
            selected=max(eligible,key=lambda item:(item.height,item.rank))
            return {"state":"live","title":title or "TikTok Live","url":selected.url,"height":selected.height,"heights":heights,"referer":referer}
        streams=[item.url for item in room.ordered() if item.kind=="HLS"]
    elif kind=="HLS":
        streams=[url]
        title="HLS live"
    else:
        return {"state":"unsupported"}
    if not streams: return {"state":"unknown","title":title or ""}
    choices=set()
    eligible=[]
    states=[]
    for stream in streams[:4]:
        if not https(stream): continue
        try:
            base, manifest=fetch(stream,referer)
            # No keys, separate audio tracks or unknown complex media for FFmpeg direct route.
            if "#EXT-X-ENDLIST" in manifest and "#EXT-X-STREAM-INF:" not in manifest:
                states.append("ended")
                continue
            states.append("unknown")
            opts=hlsquality.parse_master(manifest)
            choices.update(o["h"] for o in opts if 144<=o["h"]<=4320)
            if inspect:
                if directlive.playlist_state(base,timeout=3,read=lambda u:fetch(u,referer))=="live":
                    eligible.append((0,base))
            else:
                picked=directlive.select(base,exact or None,read=lambda u:fetch(u,referer))
                if picked: eligible.append((picked[1] or 0,picked[0]))
        except (OSError, ValueError):
            states.append("unknown")
            continue
    if not eligible:
        if states and all(state=="ended" for state in states): return {"state":"ended","title":title or ""}
        return {"state":"unknown","title":title or "", "thumbnail":thumb, "heights":sorted(choices,reverse=True)}
    height, direct=max(eligible)
    return {"state":"live","title":title or kind, "thumbnail":thumb, "heights":sorted(choices,reverse=True),
            "url":direct, "height":height,"referer":referer}

if __name__=="__main__":
    try:
        mode,url=sys.argv[1:3]
        exact=int(sys.argv[3]) if len(sys.argv)>3 else 0
        cookie=sys.argv[4] if len(sys.argv)>4 and sys.argv[4] else None
        result=resolve(url,exact,reconnect=mode=="reconnect",cookie=cookie,inspect=mode=="inspect")
        print(json.dumps(result,ensure_ascii=False))
    except Exception:
        print('{"state":"unknown"}')
