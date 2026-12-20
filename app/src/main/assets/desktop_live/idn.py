"""Resolve public IDN HLS links and distinguish a finished room from a network failure."""
from __future__ import annotations

import json
import re
import urllib.error
import urllib.request
from urllib.parse import urlparse

UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
API = "https://api.idn.app/graphql"
QUERY = """query GetLivestream($slug: String!) {
  getLivestream(slug: $slug) { id title stream_url status }
}"""

# Explicit terminal values, not arbitrary non-LIVE states such as scheduled/paused.
ENDED_STATUSES = frozenset(('OFFLINE', 'OFF_LIVE', 'OFFLIVE', 'ENDED', 'END', 'END_LIVE', 'ENDLIVE',
                            'ENDED_LIVE', 'FINISHED', 'FINISH', 'FINISH_LIVE',
                            'COMPLETED', 'NOT_LIVE', 'CLOSED', 'LIVE_ENDED',
                            'STOPPED', 'STOP_LIVE', 'TERMINATED'))
ACTIVE_STATUSES = frozenset(('LIVE', 'ON_LIVE', 'ONLIVE', 'IS_LIVE'))


def _status(room):
    return str(room.get("status") or "").strip().upper().replace("-", "_").replace(" ", "_")


def _stream(room):
    for key in ("stream_url", "playback_url"):
        url = room.get(key)
        if isinstance(url, str) and url.startswith(("https://", "http://")):
            return url
    return None


def _matched_page(html, slug, room_id):
    """Read only the requested room's Next.js payload, not recommendations."""
    next_data = re.search(r'<script\b[^>]*\bid=["\']__NEXT_DATA__["\'][^>]*>(.*?)</script\s*>', html, re.I | re.S)
    if not next_data:
        return {}
    try:
        obj = json.loads(next_data.group(1))
        room = obj.get("props", {}).get("pageProps", {}).get("livestream")
        if not isinstance(room, dict):
            return {}
        query = obj.get("query") or {}
        actual_slug = room.get("slug") or query.get("slug")
        # Prefer exact slug. A matching stable room ID also binds a slug-less payload.
        if actual_slug:
            return room if str(actual_slug) == slug else {}
        if room_id and str(room.get("id") or "") == str(room_id):
            return room
    except (ValueError, TypeError, AttributeError):
        pass
    return {}


def _same_room_page(requested, actual):
    try:
        a, b = urlparse(requested), urlparse(actual)
        ah, bh = a.hostname or "", b.hostname or ""
        if ah.startswith("www."): ah = ah[4:]
        if bh.startswith("www."): bh = bh[4:]
        return ah == bh == "idn.app" and a.path.rstrip("/") == b.path.rstrip("/")
    except (TypeError, ValueError):
        return False


def resolve_status(page_url: str, timeout: float = 8.0, *, reconnecting=False,
                   previous_stream=None) -> tuple[str, str | None, str | None]:
    """Return (live/ended/unknown, URL, title); network errors are not offline.

    During reconnect, additionally check HLS end markers and the exact room page.
    Never treat a timeout, expired media URL, or absent room alone as an end.
    """
    slug = urlparse(page_url).path.rstrip("/").split("/")[-1]
    headers = {
        "User-Agent": UA,
        "Referer": "https://www.idn.app/",
        "Origin": "https://www.idn.app",
        "X-API-Key": "idn-app",
        "Cache-Control": "no-cache",
    }
    api_url, api_name, api_status, room_id = None, None, "", None
    api_missing = False
    checked = {}

    def hls_state(url):
        if not url:
            return "unknown"
        if url not in checked:
            from .directlive import playlist_state
            checked[url] = playlist_state(url, timeout=min(4., timeout))
        return checked[url]

    # 1) GraphQL
    try:
        body = json.dumps({"operationName": "GetLivestream", "query": QUERY, "variables": {"slug": slug}}).encode()
        req = urllib.request.Request(API, data=body, headers={**headers, "Content-Type": "application/json"})
        with urllib.request.urlopen(req, timeout=timeout) as r:
            obj = json.loads(r.read(2_000_000).decode("utf-8"))
        payload = obj.get("data") or {}
        data = payload.get("getLivestream")
        clean = not obj.get("errors")
        api_missing = clean and "getLivestream" in payload and data is None
        if isinstance(data, dict):
            api_status = _status(data) if clean else ""
            room_id = data.get("id")
            api_name = data.get("title") or slug
            if api_status in ENDED_STATUSES:
                return "ended", None, api_name
            api_url = _stream(data)
            if api_url:
                if not reconnecting:
                    return "live", api_url, api_name
                if hls_state(api_url) == "live" and api_status in ACTIVE_STATUSES:
                    return "live", api_url, api_name
    except Exception:
        pass

    # 2) Check matching room metadata, even if the API still advertises a stale URL.
    page_url_candidate, page_title, page_status = None, None, ""
    html = ""
    try:
        req = urllib.request.Request(page_url, headers=headers)
        with urllib.request.urlopen(req, timeout=timeout) as r:
            html = r.read(4_000_000).decode("utf-8", errors="ignore")
        room = _matched_page(html, slug, room_id)
        if room:
            page_status, page_title = _status(room), room.get("title") or slug
            if page_status in ENDED_STATUSES:
                return "ended", None, page_title
            page_url_candidate = _stream(room)
    except urllib.error.HTTPError as exc:
        # Two independent room-specific negatives after a known recording.
        if reconnecting and api_missing and exc.code in (404, 410) and _same_room_page(page_url, exc.geturl()):
            return "ended", None, slug
    except Exception:
        pass

    # A fresh room-specific stream takes precedence over an explicitly ended older URL.
    candidates = list(dict.fromkeys(u for u in (api_url, page_url_candidate) if u))
    if not reconnecting:
        if candidates:
            return "live", candidates[0], api_name or page_title or slug
        m = re.search(r"https?://[^\s<>\"']+\.m3u8[^\s<>\"']*", html)
        if m:
            return "live", m.group(0).replace("\\u0026", "&").replace("\\/", "/"), slug
        return "unknown", None, None

    if not candidates:
        m = re.search(r"https?://[^\s<>\"']+\.m3u8[^\s<>\"']*", html)
        if m:
            fallback = m.group(0).replace("\\u0026", "&").replace("\\/", "/")
            if fallback == previous_stream or page_status in ACTIVE_STATUSES:
                if hls_state(fallback) == "live":
                    return "live", fallback, page_title or slug

    states = [(u, hls_state(u)) for u in candidates]
    for url, state in states:
        if state == "live":
            return "live", url, api_name or page_title or slug
    if states and all(state == "ended" for _, state in states):
        return "ended", None, api_name or page_title or slug
    if states:
        # Unreachable CDN/unsupported manifest is not proof of ending.
        # Preserve the downloader fallback for a URL that is not confirmed ended.
        return "live", next(u for u, state in states if state == "unknown"), api_name or page_title or slug
    # Only trust the last known stream's end marker if no newer live URL/status
    # contradicts it. Do not use unbound HLS links from unrelated page content.
    if api_status not in ACTIVE_STATUSES and page_status not in ACTIVE_STATUSES:
        if previous_stream and hls_state(previous_stream) == "ended":
            return "ended", None, api_name or page_title or slug
    return "unknown", None, None


def resolve_stream(page_url: str, timeout: float = 8.0) -> tuple[str | None, str | None]:
    """Compatibility wrapper for preview, watcher and live studio."""
    _, url, title = resolve_status(page_url, timeout)
    return url, title if url else None
