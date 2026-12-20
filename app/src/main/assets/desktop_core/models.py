from __future__ import annotations

import re

import time
import uuid
from dataclasses import asdict, dataclass, field, fields
from typing import Optional
from urllib.parse import urlparse
from functools import lru_cache

SCHEDULED = "scheduled"
QUEUED = "queued"
RUNNING = "running"
FINALIZING = "finalizing"
DONE = "done"
ERROR = "error"
CANCELED = "canceled"
PAUSED = "paused"

ACTIVE = {SCHEDULED, QUEUED, RUNNING, FINALIZING}
FINISHED = {DONE, ERROR, CANCELED}

STATUS_LABEL = {
    SCHEDULED: "Dijadwalkan",
    QUEUED: "Antre",
    RUNNING: "Mengunduh",
    FINALIZING: "Menyelesaikan",
    DONE: "Selesai",
    ERROR: "Gagal",
    CANCELED: "Dibatalkan",
    PAUSED: "Dijeda",
}


SITE_NAMES = {
    "bilibili": "Bilibili", "douyin": "Douyin", "rednote": "RedNote", "applemusic": "Apple Music",
    "bandcamp": "Bandcamp", "pixiv": "Pixiv", "reddit": "Reddit", "terabox": "TeraBox",
    "soundcloud": "SoundCloud", "weibo": "Weibo",
    "youtube": "YouTube", "instagram": "Instagram", "tiktok": "TikTok",
    "facebook": "Facebook", "x": "X", "spotify": "Spotify", "threads": "Threads", "pinterest": "Pinterest", "idn": "IDN", "showroom": "SHOWROOM",
}


def led_state(t) -> str:
    """Keadaan lampu indikator: done (hijau), error (merah), running (biru), waiting (kuning), idle (abu)."""
    if t.status == RUNNING:
        return "waiting" if (t.waiting or t.link) else "running"
    if t.status == FINALIZING:
        return "running"
    if t.status in (QUEUED, SCHEDULED):
        return "waiting"
    if t.status == DONE:
        return "done"
    if t.status == ERROR:
        return "error"
    return "idle"


def led_tip(t) -> str:
    if t.status == RUNNING and t.waiting:
        return "Menunggu live dimulai"
    if t.status == RUNNING and t.link == "retry":
        return "Terputus, menyambung ulang"
    if t.status == RUNNING and t.link == "lag":
        return "Koneksi lag, mencoba lagi"
    return STATUS_LABEL.get(t.status, "")


def site_name(site: str) -> str:
    return SITE_NAMES.get(site, site)


def _dom(host: str, *domains: str) -> bool:
    return any(host == d or host.endswith("." + d) for d in domains)


def site_of(url: str) -> str:
    return _site_for_host((urlparse(url).hostname or "").lower())


@lru_cache(maxsize=256)
def _site_for_host(host: str) -> str:
    # Many distinct media URLs share one host. Keep a bounded host-only cache;
    # neither task URLs nor credentials are retained, and URL parsing is unchanged.
    if _dom(host, "youtube.com", "youtu.be"):
        return "youtube"
    if _dom(host, "instagram.com"):
        return "instagram"
    if _dom(host, "tiktok.com"):
        return "tiktok"
    if _dom(host, "idn.app"):
        return "idn"
    if _dom(host, "facebook.com", "fb.watch", "fb.com", "fb.me"):
        return "facebook"
    if _dom(host, "x.com", "twitter.com", "t.co"):
        return "x"
    if _dom(host, "spotify.com", "spotify.link"):
        return "spotify"
    if _dom(host, "threads.net", "threads.com"):
        return "threads"
    if _dom(host, "pinterest.com", "pin.it", "pinterest.co.uk", "pinterest.ca", "pinterest.de", "pinterest.fr"):
        return "pinterest"
    if _dom(host, "showroom-live.com"):
        return "showroom"
    return host.removeprefix("www.") or "web"


@dataclass
class Task:
    url: str
    kind: str = "video"  # video | audio | image | live
    id: str = field(default_factory=lambda: uuid.uuid4().hex[:12])
    title: str = ""
    status: str = QUEUED
    path: str = ""
    dest: str = ""
    error: str = ""
    created: float = field(default_factory=time.time)
    finished_at: float = 0.0
    start_at: float = 0.0
    opts: dict = field(default_factory=dict)
    size: int = 0
    files: list = field(default_factory=list)  # hasil banyak file (galeri/foto) untuk pratinjau
    prio: int = 0  # lebih besar = dijalankan lebih dulu
    pinned: bool = False  # disematkan: selalu tampil paling atas
    note: str = ""  # catatan pendek dari pengguna (ikut dicari di Riwayat)
    thumb: str = ""  # path thumbnail di cache
    res: str = ""  # kualitas video yang sedang/sudah diunduh, mis. "720p"
    layer: str = ""  # lapis yang dipakai, mis. "Lapis 2/3 · cookie"
    # data runtime (tidak disimpan kecuali log saat error)
    progress: float = 0.0
    speed: float = 0.0
    eta: Optional[int] = None
    waiting: bool = False  # live: menunggu siaran dimulai
    link: str = ""  # live: "" | "lag" (koneksi tersendat) | "retry" (terputus, menyambung ulang)
    drops: int = 0  # live: berapa kali terputus
    parts: int = 0  # live: jumlah bagian rekaman yang sudah tersimpan
    rec_bytes: int = 0  # live: total byte yang sudah terunduh sejauh ini
    rec_secs: float = 0.0  # live: lama rekaman (detik), 0 = belum diketahui
    log: list = field(default_factory=list)

    @property
    def progress_known(self) -> bool:
        return not self.other_media or bool(self.opts.get("other_progress_known", True))

    @property
    def other_media(self) -> bool:
        return bool(self.opts.get("other_media"))

    @property
    def site(self) -> str:
        return (self.opts.get("other_platform") or site_of(self.url)) if self.other_media else site_of(self.url)

    def to_dict(self) -> dict:
        d = asdict(self)
        for k in ("progress", "speed", "eta", "waiting", "link", "drops", "parts", "rec_bytes", "rec_secs"):
            d.pop(k, None)
        if self.status != ERROR:
            d.pop("log", None)
        return d

    @classmethod
    def from_dict(cls, d: dict) -> "Task":
        names = {f.name for f in fields(cls)}
        return cls(**{k: v for k, v in d.items() if k in names})


def owned_files(t: Task) -> list[str]:
    """File milik unduhan ini yang boleh dihapus: hanya file biasa (bukan folder) di dalam folder tujuannya."""
    import os

    root = os.path.realpath(t.dest) if t.dest else ""
    out = []
    candidates = ([t.path] if t.path else []) + list(t.files or [])
    if t.kind == "live" and t.path:
        candidates.append(t.path + ".chat.json")
    for f in candidates:
        try:
            rp = os.path.realpath(f)
            if f not in out and os.path.isfile(rp) and root and os.path.commonpath([rp, root]) == root:
                out.append(f)
        except (ValueError, OSError):
            continue
    return out


def fix_for(t: Task) -> str:
    """Saran perbaikan dari teks error: 'cookie' (perlu login/akses), 'update' (ekstraktor rusak), atau ''."""
    if t.status != ERROR:
        return ""
    e = (t.error or "").lower()
    if re.search(r"cookie|login|403|private|sign in|forbidden|menolak|diblokir|age|member", e):
        return "cookie"
    if re.search(r"unable to extract|nuxt|extractor|cannot parse|json|no video formats|perbarui", e):
        return "update"
    return ""


FIX_LABEL = {"cookie": "Impor cookie", "update": "Perbarui yt-dlp"}


def report_text(t: Task) -> str:
    """Ringkasan masalah yang mudah disalin dan dikirim (tanpa cookie atau data pribadi)."""
    from . import APP_VERSION

    from .i18n import tr

    log = "\n".join(tr(x) for x in (t.log or [])[-40:])
    chat = f"Chat: {tr(t.opts.get('chat_status', 'Not started'))} | Saved comments: {t.opts.get('chat_count', 0)}\n" if t.kind == "live" or t.opts.get("chat_status") else ""
    quality = (f"Requested quality: {tr(t.opts.get('quality', 'Terbaik'))} "
               f"(source: {t.opts.get('quality_origin', 'legacy')}) | Actual quality: {t.res or '-'}\n"
               if t.kind == "video" else "")
    return (
        f"Media Downloader {APP_VERSION}\n"
        f"{tr('Tautan')}: {t.url}\n{tr('Situs')}: {t.site} | {tr('Jenis')}: {t.kind} | {tr('Lapis')}: {tr(t.layer) if t.layer else '-'}\n"
        f"{quality}{tr('Status')}: {t.status}\n{tr('Pesan')}: {tr(t.error) if t.error else '-'}\n{chat}\n{tr('Log terakhir')}:\n{log or tr('(kosong)')}\n"
    )
