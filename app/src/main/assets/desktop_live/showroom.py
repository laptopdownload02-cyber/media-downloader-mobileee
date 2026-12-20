"""Mencari URL stream HLS dari room SHOWROOM lewat API publiknya.

Dipakai karena extractor SHOWROOM di yt-dlp bergantung pada struktur halaman yang sering berubah
(mis. error "Unable to extract Nuxt JSON data"). Berjalan di thread, memakai timeout, dan tidak
pernah melempar error.

Hasil: (status, stream_url, judul) dengan status "live" | "offline" | "error".
"error" berarti API tidak bisa dipakai; pemanggil sebaiknya mencoba yt-dlp langsung.
"""
from __future__ import annotations

import json
import re
import threading
import time
from concurrent.futures import ThreadPoolExecutor, as_completed
import urllib.request
from http.cookiejar import MozillaCookieJar
from urllib.parse import quote, urlparse

UA = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/124.0 Safari/537.36"
)
ROOM_ID_PATTERNS = [
    r"SrGlobal\.roomId\s*=\s*(\d+)",
    r"(?:profile|room)\?room_id=(\d+)",
    r"[\"']room_id[\"']\s*:\s*[\"']?(\d+)",
    r"[\"']roomId[\"']\s*:\s*[\"']?(\d+)",
    r"data-room-id=[\"'](\d+)",
]


def room_key(url: str) -> str:
    segs = [s for s in urlparse(url).path.split("/") if s]
    return segs[-1] if segs else ""


def _opener(cookie_file: str | None):
    jar = MozillaCookieJar()
    if cookie_file:
        try:
            jar.load(cookie_file, ignore_discard=True, ignore_expires=True)
        except Exception:
            pass
    return urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))


def _get(opener, url: str, referer: str, timeout: float, as_json: bool = True):
    req = urllib.request.Request(
        url,
        headers={
            "User-Agent": UA,
            "Referer": referer,
            "Accept": "application/json, text/html, */*",
            "Accept-Language": "ja,en;q=0.8",
            "X-Requested-With": "XMLHttpRequest",
        },
    )
    with opener.open(req, timeout=timeout) as r:
        raw = r.read(4_000_001)
        if len(raw) > 4_000_000:
            raise ValueError("SHOWROOM response too large")
        body = raw.decode("utf-8", "replace")
    return json.loads(body) if as_json else body


def find_room_id(opener, base: str, page_url: str, key: str, timeout: float) -> tuple[int | None, dict]:
    try:
        data = _get(opener, f"{base}/api/room/status?room_url_key={quote(key)}", page_url, timeout)
        if isinstance(data, dict) and data.get("room_id"):
            return int(data["room_id"]), data
    except Exception:
        pass
    try:  # cadangan: cari id di HTML halaman
        html = _get(opener, page_url, page_url, timeout, as_json=False)
        for pat in ROOM_ID_PATTERNS:
            m = re.search(pat, html)
            if m:
                return int(m[1]), {}
    except Exception:
        pass
    return None, {}


def _rank(item):
    try:
        return float(item.get("quality") or 0)
    except (TypeError, ValueError):
        return 0.0


def _web_url(value):
    if not isinstance(value, str):
        return ""
    if value.startswith("//"):
        value = "https:" + value
    p = urlparse(value)
    return value if p.scheme in ("http", "https") and p.hostname and not p.username and not p.password else ""


def _streams(items):
    """Keep every regular HLS candidate, including the all-quality master."""
    valid = [dict(s, url=_web_url(s["url"])) for s in (items or [])
             if isinstance(s, dict) and _web_url(s.get("url"))]
    regular = [s for s in valid if s.get("type") in ("hls", "hls_all")]
    chosen = regular or [s for s in valid if ".m3u8" in s["url"]]
    seen = set()
    out = []
    for item in sorted(chosen, key=lambda s: (s.get("type") == "hls_all", _rank(s)), reverse=True):
        if item["url"] not in seen:
            seen.add(item["url"])
            out.append(item)
    return out[:10]


def pick_stream(streams) -> str | None:
    items = _streams(streams)
    for typ in ("hls_all", "hls"):
        candidates = [s for s in items if s.get("type") == typ]
        if candidates:
            return max(candidates, key=_rank)["url"]
    return max(items, key=_rank)["url"] if items else None


def _thumbnail(*sources):
    for src in sources:
        if not isinstance(src, dict):
            continue
        for key in ("live_image_url", "live_image", "thumbnail_url", "thumbnail",
                    "room_image_url", "room_image", "image_l", "image_url", "image", "image_square"):
            url = _web_url(src.get(key))
            if url:
                return url
    return ""


def inspect_room(page_url, cookie_file=None, timeout=10.0, stop=None):
    """Room metadata and complete advertised stream list; no browser or yt-dlp."""
    blank = {"status": "error", "title": "", "thumb": "", "streams": []}
    try:
        if stop is not None and stop.is_set():
            return blank
        key = room_key(page_url)
        p = urlparse(page_url)
        if not key or not p.netloc:
            return blank
        base = f"{p.scheme}://{p.netloc}"
        opener = _opener(cookie_file)
        rid, status = find_room_id(opener, base, page_url, key, min(timeout, 4))
        if not rid or (stop is not None and stop.is_set()):
            return blank

        def get(path):
            try:
                data = _get(opener, f"{base}/{path}?room_id={rid}", page_url, min(timeout, 4))
                return data if isinstance(data, dict) else {}
            except Exception:
                return {}

        # Independent endpoints: profile trouble must not hide an active stream.
        with ThreadPoolExecutor(max_workers=2) as pool:
            profile = pool.submit(get, "api/room/profile")
            streaming = pool.submit(get, "api/live/streaming_url")
            prof, data = profile.result(), streaming.result()
        live = None
        for source in (status, prof):
            for k in ("is_live", "is_onlive"):
                if k in source:
                    live = bool(source[k])
        title = next((src.get(k) for src in (prof, status) for k in
                      ("performer_name", "room_name", "main_name", "name") if src.get(k)), key)
        streams = _streams(data.get("streaming_url_list"))
        return {"status": "live" if streams else "offline" if live is False else "error",
                "title": str(title), "thumb": _thumbnail(data, prof, status),
                "streams": streams}
    except Exception:
        return blank

