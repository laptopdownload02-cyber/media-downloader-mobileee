"""Pure HLS resolution metadata shared by live providers."""
from __future__ import annotations

def tag(h: int) -> str:
    if h >= 4320:
        return "8K"
    if h >= 2160:
        return "4K"
    if h >= 1440:
        return "2K"
    if h >= 1080:
        return "Full HD"
    if h >= 720:
        return "HD"
    return ""


def parse_master(text: str) -> list[dict]:
    """Daftar kualitas dari playlist HLS induk (#EXT-X-STREAM-INF), tertinggi dulu."""
    import re

    by_h: dict[int, dict] = {}
    for line in text.splitlines():
        if not line.startswith("#EXT-X-STREAM-INF"):
            continue
        m = re.search(r"RESOLUTION=(\d+)x(\d+)", line)
        if not m:
            continue
        h = int(m.group(2))
        bw = re.search(r"(?<![A-Z-])BANDWIDTH=(\d+)", line)
        fr = re.search(r"FRAME-RATE=([\d.]+)", line)
        fps = int(float(fr.group(1))) if fr else 0
        cand = {"h": h, "fps": fps, "size": 0, "bw": int(bw.group(1)) if bw else 0, "codec": ""}
        if h not in by_h or cand["bw"] > by_h[h]["bw"]:
            by_h[h] = cand
    out = []
    for h in sorted(by_h, reverse=True):
        o = by_h[h]
        o["tag"] = tag(h)
        o["label"] = f"{h}p" + (str(o["fps"]) if o["fps"] > 30 else "")
        out.append(o)
    return out


