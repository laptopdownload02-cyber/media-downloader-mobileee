"""Portable parser functions lifted unchanged from Media Downloader PC v8.44.66."""
from __future__ import annotations
from .hlsquality import tag, parse_master
from . import commands

def who_from_url(url: str) -> str:
    """Nama channel/akun yang terbaca dari tautannya sendiri (untuk situs yang tidak bisa diperiksa yt-dlp)."""
    import re

    m = re.search(r"/@([\w.\-]+)", url)
    if m:
        return "@" + m.group(1)
    m = re.search(r"idn\.app/([\w.\-]+)/live", url)
    if m:
        return m.group(1)
    m = re.search(r"showroom-live\.com/(?:r/)?([\w.\-]+)", url)
    if m and m.group(1) not in ("room", "r"):
        return m.group(1)
    return ""

def parse(info: dict) -> dict:
    """Ringkas JSON yt-dlp menjadi {title, duration, live, subs, options:[{h, fps, size, codec, label, tag}]}."""
    dur = float(info.get("duration") or 0)
    fmts = info.get("formats") or []
    best_audio = 0
    for f in fmts:
        if f.get("vcodec") in (None, "none") and f.get("acodec") not in (None, "none"):
            sz = f.get("filesize") or f.get("filesize_approx") or ((f.get("tbr") or 0) * 125 * dur)
            best_audio = max(best_audio, sz or 0)
    by_h: dict[int, dict] = {}
    for f in fmts:
        h = f.get("height")
        if not h or f.get("vcodec") in (None, "none"):
            continue
        sz = f.get("filesize") or f.get("filesize_approx") or ((f.get("tbr") or 0) * 125 * dur) or 0
        if f.get("acodec") in (None, "none"):
            sz += best_audio  # video saja: perkiraan setelah digabung dengan audio terbaik
        cur = by_h.get(int(h))
        fps = int(f.get("fps") or 0)
        cand = {"h": int(h), "fps": fps, "size": int(sz), "bw": int((f.get("tbr") or 0) * 1000), "codec": str(f.get("vcodec") or "").split(".")[0]}
        if cur is None or (cand["fps"], cand["size"]) > (cur["fps"], cur["size"]):
            by_h[int(h)] = cand
    opts = []
    for h in sorted(by_h, reverse=True):
        o = by_h[h]
        o["tag"] = tag(h)
        o["label"] = f"{h}p" + (str(o["fps"]) if o["fps"] > 30 else "")
        opts.append(o)
    subs = sorted((info.get("subtitles") or {}).keys())
    return {
        "title": info.get("title") or "",
        "duration": int(dur),
        "thumb": info.get("thumbnail") or "",
        "live": info.get("live_status") in ("is_live", "is_upcoming") or info.get("is_live") is True,
        "subs": subs,
        "options": opts,
        "uploader": str(info.get("uploader") or info.get("channel") or ""),
        "date": str(info.get("upload_date") or ""),  # YYYYMMDD
        "views": int(info.get("view_count") or 0),
        "likes": int(info.get("like_count") or 0),
    }

def is_youtube_live(url: str) -> bool:
    return commands.site_of(url) == "youtube" and commands.detect_kind(url) == "live"

def is_tiktok_live(url: str) -> bool:
    return commands.site_of(url) == "tiktok" and commands.detect_kind(url) == "live"

def parse_playlist(info: dict, limit: int = 500) -> dict:
    out = []
    for e in (info.get("entries") or [])[:limit]:
        if not isinstance(e, dict):
            continue
        vid = e.get("id") or ""
        url = e.get("url") or e.get("webpage_url") or ""
        if url and not url.startswith("http") and vid:
            url = ""
        if not url and vid and len(vid) == 11:
            url = f"https://www.youtube.com/watch?v={vid}"
        if not url.startswith("http"):
            continue
        thumb = f"https://i.ytimg.com/vi/{vid}/mqdefault.jpg" if len(vid) == 11 else ""
        if not thumb:
            ths = e.get("thumbnails") or []
            thumb = (ths[-1].get("url") if ths and isinstance(ths[-1], dict) else "") or ""
        out.append({"url": url, "title": e.get("title") or url, "duration": int(e.get("duration") or 0), "thumb": thumb})
    return {"title": info.get("title") or "Daftar putar", "entries": out,
            "uploader": str(info.get("uploader") or info.get("channel") or ""),
            "total": sum(e["duration"] for e in out)}
