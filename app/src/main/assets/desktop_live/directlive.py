"""Lightweight FFmpeg-only path for unencrypted, resolved public HLS streams.
Only use a simple muxed media playlist; defer complex/authenticated streams to yt-dlp.
"""
from __future__ import annotations
import re
import time
from concurrent.futures import ThreadPoolExecutor
import urllib.request
from urllib.parse import urljoin, urlparse

MAX_MANIFEST = 512 * 1024
UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36'


def _valid(url):
    p = urlparse(url)
    return p.scheme == 'https' and bool(p.hostname) and not p.username and not p.password


def _read(url, timeout=6):
    if not _valid(url):
        raise ValueError('Not an HTTPS media URL')
    with urllib.request.urlopen(urllib.request.Request(url, headers={'User-Agent': UA,
                                'Referer': 'https://www.idn.app/', 'Cache-Control': 'no-cache'}), timeout=timeout) as r:
        data = r.read(MAX_MANIFEST + 1)
        if len(data) > MAX_MANIFEST or not _valid(r.geturl()):
            raise ValueError('Unexpected playlist')
        return r.geturl(), data.decode('utf-8-sig')



def playlist_state(url, *, timeout=4.0, read=None):
    """Classify an HLS playlist without downloading any video segments.

    ENDLIST is definitive for a media playlist. A master is ended only if
    every advertised rendition is confirmed ended. An inaccessible, malformed,
    partial or excessively large master is unknown, never evidence of an end.
    """
    deadline = time.monotonic() + timeout

    def load(target):
        left = deadline - time.monotonic()
        if left <= 0 or not _valid(target):
            return "", ""
        try:
            base, text = read(target) if read else _read(target, timeout=min(2.5, left))
            if not _valid(base) or not text.lstrip().startswith("#EXTM3U"):
                return "", ""
            return base, text
        except (OSError, ValueError, TypeError, UnicodeError):
            return "", ""

    def state(text):
        lines = {line.strip() for line in text.splitlines()}
        if not text or "#EXTM3U" not in lines or "#EXT-X-STREAM-INF:" in text or any(
                line.startswith("#EXT-X-STREAM-INF:") for line in lines):
            return "unknown"
        # EXTINF or a media target duration distinguishes media from master.
        if not any(line.startswith(("#EXTINF:", "#EXT-X-TARGETDURATION:")) for line in lines):
            return "unknown"
        return "ended" if "#EXT-X-ENDLIST" in lines else (
            "live" if any(line.startswith("#EXTINF:") for line in lines) else "unknown")

    base, text = load(url)
    if not text:
        return "unknown"
    if "#EXT-X-STREAM-INF:" not in text:
        return state(text)
    lines = [line.strip() for line in text.splitlines() if line.strip()]
    variants = []
    for i, line in enumerate(lines):
        if line.startswith("#EXT-X-STREAM-INF:"):
            if i + 1 >= len(lines) or lines[i + 1].startswith("#"):
                return "unknown"
            child = urljoin(base, lines[i + 1])
            if not _valid(child):
                return "unknown"
            if child not in variants:
                variants.append(child)
    if not variants or len(variants) > 6:
        return "unknown"

    def check(child):
        return state(load(child)[1])

    with ThreadPoolExecutor(max_workers=2) as pool:
        states = list(pool.map(check, variants))
    if "live" in states:
        return "live"
    return "ended" if states and all(s == "ended" for s in states) else "unknown"

def _media(text):
    return (text.lstrip().startswith('#EXTM3U') and '#EXTINF:' in text
            and '#EXT-X-STREAM-INF:' not in text and '#EXT-X-ENDLIST' not in text
            and '#EXT-X-KEY:' not in text and '#EXT-X-SESSION-KEY:' not in text
            and '#EXT-X-MAP:' not in text)  # TS segments only; complex/fMP4 handled by yt-dlp


def select(url, cap=None, *, read=_read):
    """Return a simple live media URL and known height, or None; no credentials copied."""
    try:
        base, text = read(url)
        if not _valid(base) or not text.lstrip().startswith('#EXTM3U'):
            return None
        if _media(text):
            return (base, None) if cap is None else None
        if any(x in text for x in ('#EXT-X-MEDIA:', '#EXT-X-SESSION-KEY:', '#EXT-X-KEY:')):
            return None
        lines = [line.strip() for line in text.splitlines() if line.strip()]
        variants = []
        for i, line in enumerate(lines[:-1]):
            if not line.startswith('#EXT-X-STREAM-INF:'):
                continue
            height = re.search(r'(?:,|:)RESOLUTION=\d+x(\d+)(?:,|$)', line)
            bw = re.search(r'(?:,|:)BANDWIDTH=(\d+)(?:,|$)', line)
            codecs = re.search(r'CODECS="([^"]+)"', line)
            if not height or not bw or not codecs or lines[i+1].startswith('#'):
                return None
            # Explicit AVC + AAC muxed variants only. Anything else retains the old downloader.
            codec_list = codecs.group(1).lower().split(',')
            if not any(c.startswith('avc1') for c in codec_list) or not any(c.startswith('mp4a') for c in codec_list):
                return None
            h = int(height.group(1))
            target = urljoin(base, lines[i+1])
            if _valid(target) and (cap is None or h == cap):
                variants.append((h, int(bw.group(1)), target))
        if not variants:
            return None
        h, _, target = max(variants)
        resolved, media = read(target)
        return (resolved, h) if _valid(resolved) and _media(media) else None
    except (OSError, ValueError, TypeError, UnicodeError):
        return None


def args(url, output):
    return ['-hide_banner', '-nostdin', '-n', '-loglevel', 'warning', '-nostats',
            '-rw_timeout', '40000000', '-user_agent', UA, '-referer', 'https://www.idn.app/',
            '-i', url, '-map', '0:v:0', '-map', '0:a:0', '-c', 'copy', '-f', 'mpegts', output]
