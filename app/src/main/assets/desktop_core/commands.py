"""Membangun argumen yt-dlp / gallery-dl dari Task + Settings. Tanpa Qt, mudah diuji."""
from __future__ import annotations

import re
import time
from datetime import datetime, timedelta
from pathlib import Path

from . import cookies
from .mori_adapters import SERVERS as MORI_SERVERS
from .models import Task, site_of
from .paths import bundled_node, data_dir, find_tool
from .settings import Settings

MODES = ["Otomatis", "Video", "Audio", "Gambar", "Rekam live"]
MODE_KIND = {"Video": "video", "Audio": "audio", "Gambar": "image", "Rekam live": "live"}
KIND_DIR = {"video": "Video", "audio": "Audio", "image": "Gambar", "live": "Live"}

QUALITIES = {
    "Terbaik": None, "8K (4320p)": 4320, "4K (2160p)": 2160, "2K (1440p)": 1440,
    "1080p": 1080, "720p": 720, "480p": 480, "360p": 360,
}


def quality_height(q) -> int | None:
    """Tinggi dari nama kualitas ('4K (2160p)', '1440p', 'Terbaik' -> None)."""
    if q in QUALITIES:
        return QUALITIES[q]
    m = re.search(r"(\d{3,4})p", str(q))
    return int(m.group(1)) if m else None
SPEEDS = {
    "Tanpa batas": None,
    "500 KB/s": "500K",
    "1 MB/s": "1M",
    "2 MB/s": "2M",
    "5 MB/s": "5M",
    "10 MB/s": "10M",
    "20 MB/s": "20M",
    "50 MB/s": "50M",
    "100 MB/s": "100M",
}
def _minutes(text: str, default: int) -> int:
    try:
        h, m = str(text).split(":")
        return (int(h) % 24) * 60 + int(m) % 60
    except (ValueError, AttributeError):
        return default


def in_schedule(st: Settings, now: datetime | None = None) -> bool:
    """Apakah sekarang berada di dalam jam jadwal kecepatan (boleh melewati tengah malam)."""
    if not st["sched_on"]:
        return False
    now = now or datetime.now()
    cur = now.hour * 60 + now.minute
    a, b = _minutes(st["sched_from"], 23 * 60), _minutes(st["sched_to"], 6 * 60)
    return (a <= cur < b) if a < b else (cur >= a or cur < b)


def effective_speed(st: Settings, now: datetime | None = None):
    """Batas kecepatan yang berlaku sekarang: jadwal (mis. malam hari) mengalahkan batas biasa."""
    if in_schedule(st, now):
        return SPEEDS.get(st["sched_speed"])
    return SPEEDS.get(st["speed_limit"])


AUDIO_FORMATS = ["M4A (tanpa konversi)", "MP3"]
AUDIO_LANGS = {"Bawaan": None, "Indonesia": "id", "Inggris": "en", "Jepang": "ja"}
BROWSERS = ["Tidak dipakai", "chrome", "edge", "firefox", "brave"]
# Rekam live: berapa lama menunggu kalau siaran belum dimulai (detik; 0 = tanpa batas, None = jangan menunggu)
LIVE_WAIT = {"Tidak menunggu": None, "10 menit": 600, "1 jam": 3600, "Sampai live dimulai": 0}
# Rekam live: berapa lama terus mencoba menyambung ulang kalau siaran terputus (detik; 0 = langsung simpan)
RECONNECT = {"Mati (simpan langsung)": 0, "10 detik": 10, "30 detik": 30, "2 menit": 120, "5 menit": 300, "15 menit": 900, "30 menit": 1800}
NAMING = {
    "Judul [ID]": "%(title)s [%(id)s].%(ext)s",
    "Judul": "%(title)s.%(ext)s",
    "Akun - Judul": "%(uploader)s - %(title)s.%(ext)s",
    "Tanggal - Judul": "%(upload_date)s - %(title)s.%(ext)s",
    "Judul - Akun": "%(title)s - %(uploader)s.%(ext)s",
    "Tanggal - Akun - Judul": "%(upload_date)s - %(uploader)s - %(title)s.%(ext)s",
    "Judul [Kualitas]": "%(title)s [%(resolution)s].%(ext)s",
    "Kustom...": "",  # memakai pola buatan sendiri (pengaturan naming_custom)
}
NAMING_DEFAULT = "Judul [ID]"
# Subtitle: pilihan bahasa -> nilai --sub-langs
SUB_LANGS = {
    "Indonesia + Inggris": "id.*,en.*",
    "Indonesia": "id.*",
    "Inggris": "en.*",
    "Jepang + Inggris": "ja.*,en.*",
    "Semua bahasa": "all",
}
SUB_DEFAULT = "Indonesia + Inggris"


def clean_template(text: str) -> str:
    """Pola nama file buatan sendiri -> pola yang aman untuk yt-dlp. '' kalau tidak layak dipakai."""
    t = (text or "").strip()
    if not t or "/" in t or "\\" in t or ".." in t or "%(" not in t:
        return ""
    t = re.sub(r'[:*?"<>|]', "_", t)
    if "%(ext)s" not in t:
        t += ".%(ext)s"
    return t[:200]


def quality_prefix(o: dict) -> str:
    h = quality_height(o.get("quality"))
    return f"[{h}p] " if h and o.get("_quality_variant") else ""


def naming_template(o: dict) -> str:
    name = o.get("naming")
    if name == "Kustom...":
        template = clean_template(o.get("naming_custom", "")) or NAMING[NAMING_DEFAULT]
    else:
        template = NAMING.get(name) or NAMING[NAMING_DEFAULT]
    # A prefix survives yt-dlp's filename trimming; only add for known conflicts.
    if not any(field in template for field in ("%(resolution)", "%(height)")):
        template = quality_prefix(o) + template
    return template


def norm_url(url: str) -> str:
    """Bentuk baku sebuah tautan untuk membandingkan 'apakah ini video yang sama'."""
    u = (url or "").strip()
    m = re.match(r"https?://(?:www\.|m\.)?youtu\.be/([\w-]{11})", u)
    if not m:
        m = re.match(r"https?://(?:www\.|m\.|music\.)?youtube\.com/(?:watch\?(?:.*&)?v=|shorts/|live/)([\w-]{11})", u)
    if m:
        return "yt:" + m.group(1)
    u = re.sub(r"#.*$", "", u)
    u = re.sub(r"^https?://(www\.|m\.)?", "", u, flags=re.I)
    return u.rstrip("/").lower()


def duplicate_candidates(urls, forced=None, verified_live=(), check_live=False) -> list[str]:
    """Repeat live recordings are allowed by default, not simultaneous duplicate jobs."""
    verified = set(verified_live)
    return [u for u in urls if check_live or
            (forced or ("live" if u in verified else detect_kind(u))) != "live"]


def find_duplicates(tasks, urls, requested_heights=None) -> set[str]:
    """A manually requested video height is duplicated only by the same actual height."""
    import os

    requested_heights = requested_heights or {}
    seen, exact = set(), set()
    for t in tasks:
        if t.status == "done" and (t.path and os.path.exists(t.path) or any(os.path.exists(f) for f in (t.files or [])[:3])):
            ident = norm_url(t.url)
            seen.add(ident)
            if t.kind == "video":
                exact.add((ident, quality_height(t.res)))
    return {u for u in urls if ((norm_url(u), requested_heights[u]) in exact
                                if u in requested_heights else norm_url(u) in seen)}


def mark_quality_variant(task: Task, tasks) -> None:
    """Don't let an existing 720p file with the same title block a new 1080p request."""
    import os

    h = quality_height(task.opts.get("quality"))
    if task.kind != "video" or not h or task.opts.get("playlist"):
        return
    ident = norm_url(task.url)
    dest = os.path.normcase(os.path.abspath(task.dest))
    for other in tasks:
        if other.id == task.id or other.kind != "video" or other.status not in ("done", "error"):
            continue
        actual = quality_height(other.res)
        if not actual or actual == h or norm_url(other.url) != ident:
            continue
        for value in (other.path, *(other.files or [])[:3]):
            if value and os.path.isfile(value) and os.path.normcase(os.path.abspath(os.path.dirname(value))) == dest:
                task.opts["_quality_variant"] = True
                return

# Situs yang memakai rantai lapis (tanpa login -> cookie -> cookie browser -> gallery-dl).
SOCIAL = {"instagram", "tiktok", "facebook", "x", "showroom"}
LAYER_LABEL = {
    "auto": "otomatis",
    "none": "tanpa login",
    "file": "cookie",
    "browser": "cookie browser",
    "tiktok_resolver": "TikTok WebView2 resolver",
    "gallery": "gallery-dl",
    "yt_resume": "yt-dlp · resume / fresh connection",
    "yt_alternate": "yt-dlp · alternative stream",
    "indown": "InDown (server luar)",
    "fastdl": "FastDL (server luar)",
}

LAYER_LABEL.update({k: v[1] + " (external)" for k,v in MORI_SERVERS.items()})
YOUTUBE_RECOVERY_LAYERS = ("yt_resume", "yt_alternate")
EXTERNAL_LAYERS = {
    "instagram": ("indown", "fastdl"), "tiktok": ("tiktokio", "tikdownloader"),
    "youtube": ("ytmp3gg", "ytmp3gl"), "x": ("tvd", "savetwt"),
    "spotify": ("spotidown", "spotimate"), "facebook": ("snapsave",),
    "threads": ("threadster",), "pinterest": ("pindown",),
}
EXTERNAL_KINDS = {"instagram": {"video", "image"}, "tiktok": {"video", "image", "audio"},
    "youtube": {"video", "audio"}, "x": {"video", "image"}, "spotify": {"audio"},
    "facebook": {"video"}, "threads": {"video", "image"}, "pinterest": {"video", "image"}}

# Satu baris per update progres; nilai mentah (byte, byte/detik, detik) supaya mudah diparse.
PROGRESS_TEMPLATE = (
    "download:DL|%(progress.downloaded_bytes)s|%(progress.total_bytes)s"
    "|%(progress.total_bytes_estimate)s|%(progress.speed)s|%(progress.eta)s"
)

IMAGE_EXTS = (".jpg", ".jpeg", ".png", ".webp", ".gif", ".mp4", ".mov", ".webm")


# ---------------------------------------------------------------- deteksi / pembuatan task
IMAGE_SITES = re.compile(
    r"pinterest\.[a-z.]+/pin/|imgur\.com/(?:a|gallery)/|reddit\.com/gallery/|flickr\.com/photos/|"
    r"pixiv\.net/(?:\w+/)?artworks/|deviantart\.com/[^/]+/art/|danbooru\.donmai\.us/posts/|gelbooru\.com/.*page=post"
)


PLAYLIST_RE = re.compile(
    r"youtube\.com/(?:playlist\?(?:.*&)?list=|@[^/]+/(?:videos|shorts|playlists)|channel/[\w-]+/(?:videos|shorts)|c/[^/]+/videos|user/[^/]+/videos)",
    re.I,
)


def filelist_path(task_id: str) -> Path:
    """Berkas daftar hasil unduhan satu tugas: yt-dlp menulis path file akhir ke sini (UTF-8), tidak lewat pipa keluaran."""
    d = data_dir() / "filelists"
    try:
        d.mkdir(parents=True, exist_ok=True)
    except OSError:
        pass
    return d / f"{task_id}.txt"


def is_playlist(url: str) -> bool:
    """Tautan daftar putar/tab video kanal (bukan satu video) yang bisa dipilih isinya."""
    return bool(PLAYLIST_RE.search(url or ""))


def detect_kind(url: str) -> str:
    site = site_of(url)
    path = re.sub(r"^https?://[^/]+", "", url.lower())
    if site == "spotify":
        return "audio"
    if site == "pinterest":
        return "image"
    if site in ("idn", "showroom") or re.search(r"/live(/|\?|$)", path):
        return "live"
    if site == "x":
        if re.search(r"/i/(broadcasts|spaces)/", path):
            return "live"
        if "/photo/" in path:
            return "image"
    if site == "facebook" and re.search(r"/(photo(\.php)?|photos|media/set)(/|\?|$)", path):
        return "image"
    if site == "tiktok" and "/photo/" in path:
        return "image"
    if site == "instagram" and re.search(r"/p/", path):
        return "image"
    host = re.sub(r"^https?://(?:www\.)?([^/]+).*$", r"\1", url.lower())
    # Twitch/Kick: alamat kanal tanpa sub-halaman = siaran langsung
    if re.fullmatch(r"(?:m\.)?twitch\.tv", host) and re.fullmatch(r"/[\w]+/?", path.split("?")[0]):
        return "live"
    if host == "kick.com" and re.fullmatch(r"/[\w-]+/?", path.split("?")[0]):
        return "live"
    # situs galeri gambar yang ditangani gallery-dl
    if IMAGE_SITES.search(url.lower()):
        return "image"
    return "video"


def shortcode(url: str) -> str:
    m = re.search(r"/status(?:es)?/(\d+)", url)
    if m:
        return m[1]
    m = re.search(r"[?&](?:fbid|story_fbid|v|id)=(\d+)", url)
    if m:
        return m[1]
    segs = [s for s in re.sub(r"[?#].*$", "", url).split("/")[3:] if s]
    last = re.sub(r"[^\w\-]", "", segs[-1]) if segs else ""
    return last or time.strftime("%Y%m%d_%H%M%S")


def parse_start(text: str | None) -> float:
    """'HH:MM' -> epoch kemunculan berikutnya; 0.0 kalau kosong/tidak valid."""
    m = re.fullmatch(r"\s*(\d{1,2}):(\d{2})\s*", text or "")
    if not m:
        return 0.0
    h, mi = int(m[1]), int(m[2])
    if h > 23 or mi > 59:
        return 0.0
    now = datetime.now()
    target = now.replace(hour=h, minute=mi, second=0, microsecond=0)
    if target <= now:
        target += timedelta(days=1)
    return target.timestamp()


_TRACKING = re.compile(r"[?&](?:utm_\w+|igsh|igshid|s|t|si|fbclid|is_from_webapp|sender_device|web_id|_r|_t|share_\w+)=[^&#]*")


def clean_url(url: str) -> str:
    """Buang parameter pelacak dari tautan sosmed (TikTok, X, Instagram, YouTube) supaya tidak mengganggu ekstraktor."""
    site = site_of(url)
    if site == "tiktok":
        return url.split("?", 1)[0].split("#", 1)[0]
    if site in ("x", "instagram", "youtube", "facebook"):
        out = _TRACKING.sub("", url)
        if "?" not in out and "&" in out:  # parameter pertama ikut terhapus
            out = out.replace("&", "?", 1)
        return out.rstrip("?&")
    return url


def ytdlp_url(url: str) -> str:
    """TikTok: yt-dlp mengenal bentuk /video/ lebih baik daripada /photo/."""
    if site_of(url) == "tiktok" and "/photo/" in url:
        return url.replace("/photo/", "/video/")
    return url


SECTION_RE = re.compile(r"^\d+(?::\d+){0,2}-\d+(?::\d+){0,2}$")


SITE_NAMES = {"youtube": "YouTube", "tiktok": "TikTok", "instagram": "Instagram", "idn": "IDN",
              "facebook": "Facebook", "x": "X", "showroom": "SHOWROOM", "spotify": "Spotify", "threads": "Threads", "pinterest": "Pinterest"}


def dest_for(st: Settings, kind: str, site: str) -> Path:
    """Folder hasil: <folder unduhan>/<Video|Audio|Gambar|Live>/<Platform> (bisa dimatikan di Pengaturan)."""
    base = Path(st["dest_dir"]) / KIND_DIR[kind]
    if st["platform_folders"]:
        name = _safe_name(SITE_NAMES.get(site, site)) or "Lainnya"
        base = base / name
    return base


def make_task(url: str, kind: str, st: Settings, oneoff: dict | None = None) -> Task:
    oneoff = oneoff or {}
    url = clean_url(url)
    site = site_of(url)
    dest = dest_for(st, kind, site)
    if kind == "image":
        dest = dest / f"{site}_{shortcode(url)}"
    opts = {
        # live: kualitas hanya dari pilihan di panel kualitas; pengaturan global tidak membatasi rekaman live seperti dulu
        "quality": oneoff.get("quality") or ("Terbaik" if kind == "live" else st["quality"]),
        "quality_origin": oneoff.get("quality_origin") or ("explicit" if oneoff.get("quality") else "default"),
        "audio_format": oneoff.get("audio_format") or st["audio_format"],
        "audio_lang": st["audio_lang"],
        "subtitles": st["subtitles"],
        "embed_subs": st["embed_subs"],
        "compat_best": st["compat_best"],
        "sync_dl_ffmpeg": st["sync_dl_ffmpeg"],
        "embed_meta": st["embed_meta"],
        "playlist": st["playlist"],
        "naming": st["naming"],
        "naming_custom": st["naming_custom"],
        "sub_lang": st["sub_lang"],
        "sub_auto": st["sub_auto"],
        "custom_name": oneoff.get("custom_name", ""),
        "playlist_items": oneoff.get("playlist_items", ""),
        "section": oneoff.get("section", ""),
        "max_minutes": oneoff.get("max_minutes", 0),
        "sponsorblock": st["sponsorblock"],
        "uploader": str(oneoff.get("uploader", ""))[:200],
        "preview_title": str(oneoff.get("preview_title", "") or "")[:500],
        "upload_date": str(oneoff.get("upload_date", "") or "")[:10],
        "live_chat": bool(oneoff.get("live_chat", st["live_chat"])),
        "idn_chat_block_media": bool(oneoff.get("idn_chat_block_media", st["idn_chat_block_media"])),
        "idn_use_webview2": bool(oneoff.get("idn_use_webview2", st["idn_use_webview2"])),
        "idn_browser_headless": bool(oneoff.get("idn_browser_headless", st["idn_browser_headless"])),
        "idn_use_official_browser": bool(oneoff.get("idn_use_official_browser", st["idn_use_official_browser"])),
        "idn_browser_chat": bool(oneoff.get("idn_browser_chat", st["idn_browser_chat"])),
        "idn_archive_chat": bool(oneoff.get("idn_archive_chat", st["idn_archive_chat"])),
        "live_thumb": bool(oneoff.get("live_thumb", st["live_thumb"])),
        "live_thumb_root": str(st["dest_dir"]),
        "live_thumb_url": str(oneoff.get("live_thumb_url", "")),
        "live_thumb_title": str(oneoff.get("live_thumb_title", "")),
        "shots": bool(oneoff.get("shots", st["auto_shots"])),
        "shots_n": max(1, min(10, int(st["shots_n"]))),
        "convert": str(oneoff.get("convert", st["auto_convert"]) or ""),
    }
    if kind == "audio" and site == "youtube" and st["music_studio"]:
        opts.update(music_assets=True, music_cover=bool(st["music_cover"]),
                    music_lyrics=bool(st["music_online_lyrics"]), music_catalog=bool(st["music_catalog"]),
                    embed_meta=bool(st["music_tags"] or opts["embed_meta"]))
    short = re.sub(r"^https?://(www\.)?", "", url)
    return Task(
        url=url,
        kind=kind,
        title=short[:80],
        dest=str(dest),
        opts=opts,
        start_at=parse_start(oneoff.get("start_time")),
    )


# ---------------------------------------------------------------- lapis
def _browser(st: Settings) -> str | None:
    b = st["browser_cookies"]
    return b if b in BROWSERS and b != BROWSERS[0] else None


def layers_for(task: Task, st: Settings) -> list[str]:
    """Urutan lapis untuk satu unduhan. Lapis yang tidak tersedia tidak dimasukkan.

    tanpa login -> yt-dlp + file cookie -> yt-dlp + cookie browser -> gallery-dl (+ cookie).
    Untuk gambar, gallery-dl dicoba lebih dulu karena paling andal.
    """
    height = quality_height(task.opts.get("quality")) if task.kind == "video" else None
    exact_video = height is not None
    if task.site == "youtube" and task.kind in ("video", "audio"):
        # Primary: anonymous yt-dlp first. Only a failed attempt may move to
        # imported cookies and then configured browser cookies. No provider call
        # until every eligible local route and recovery attempt has failed.
        out = ["none"]
        if cookies.has_cookies(task.site):
            out.append("file")
        if _browser(st):
            out.append("browser")
        # Two actual local recovery attempts, even when no cookies are configured.
        # External YouTube providers are therefore never layer 2 or 3.
        out.extend(YOUTUBE_RECOVERY_LAYERS)
    elif task.site not in SOCIAL:
        out = ["gallery", "auto"] if (task.kind == "image" and find_tool("gallery-dl")) else ["auto"]
    else:
        out = ["none"]
        if cookies.has_cookies(task.site): out.append("file")
        if _browser(st): out.append("browser")
        # gallery-dl cannot select an exact video height; do not download a
        # lower-resolution video just to try another layer.
        if task.kind in ("video", "image") and not exact_video and find_tool("gallery-dl"):
            if task.kind == "image": out.insert(0, "gallery")
            else: out.append("gallery")
    # External services cannot preserve clipping, playlists, subtitles, etc.
    opts = task.opts
    if (task.kind in EXTERNAL_KINDS.get(task.site, set()) and not opts.get("playlist_items")
            and not opts.get("section") and not opts.get("subtitles") and not opts.get("embed_subs")
            and not (task.site == "youtube" and ("/playlist" in task.url or (opts.get("playlist") and "list=" in task.url)))):
        for name in EXTERNAL_LAYERS.get(task.site, ()):
            if name == "ytmp3gg" and exact_video and height not in (360, 720):
                continue  # this provider only requests 360p/720p
            if st["ext_" + name]: out.append(name)
    return out


# ---------------------------------------------------------------- argumen yt-dlp
def _auth(task: Task, st: Settings, mode: str = "auto") -> list[str]:
    site = task.site
    if site not in cookies.SITES or mode == "none":
        return []
    has_file = cookies.has_cookies(site)
    if mode == "file":
        return ["--cookies", str(cookies.cookie_path(site))] if has_file else []
    if mode == "browser":
        b = _browser(st)
        return ["--cookies-from-browser", b] if b else []
    if has_file:  # auto
        return ["--cookies", str(cookies.cookie_path(site))]
    b = _browser(st)
    return ["--cookies-from-browser", b] if b else []


def _audio_selector(lang: str | None) -> str:
    sel = ["ba[ext=m4a]", "ba"]
    if lang:
        sel.insert(0, f"ba[language^={lang}]")
    return "/".join(sel)


def _video_args(o: dict) -> list[str]:
    h = quality_height(o.get("quality", "Terbaik"))
    exact = h is not None
    if h is None and o.get("compat_best", False):
        h = 1080  # "Terbaik" = 1080p H.264+AAC: paling kompatibel dan sinkron; 2K/4K/8K tetap bisa dipilih manual
    cap = (f"[height={h}]" if exact else f"[height<={h}]") if h else ""
    lang = AUDIO_LANGS.get(o.get("audio_lang", "Bawaan"))
    audio = f"ba[language^={lang}]" if lang else "ba"
    sel = f"bv*{cap}+{audio}/bv*{cap}+ba/b{cap}"
    if not exact:
        sel += "/b"  # automatic quality retains existing compatibility fallback
    return ["-f", sel, "-S", "res,vcodec:h264,acodec:m4a", "--merge-output-format", "mp4"]


def _audio_args(o: dict) -> list[str]:
    if o.get("music_studio"):
        from .music import audio_args
        return audio_args(o.get("music_format", "M4A"))
    sel = _audio_selector(AUDIO_LANGS.get(o.get("audio_lang", "Bawaan")))
    if str(o.get("audio_format", "")).startswith("MP3"):
        return ["-f", sel, "-x", "--audio-format", "mp3", "--audio-quality", "0"]
    return ["-f", sel]


def _safe_name(name: str) -> str:
    return re.sub(r'[\\/:*?"<>|]+', "_", name).strip(" .")[:150]


_STAMP = ["", 0]


def live_stamp() -> str:
    """Cap waktu untuk nama file rekaman; unik walau beberapa live dimulai pada detik yang sama."""
    s = time.strftime("%Y%m%d-%H%M%S")
    if s == _STAMP[0]:
        _STAMP[1] = min(_STAMP[1] + 1, 26)
        return s + chr(96 + _STAMP[1])
    _STAMP[0], _STAMP[1] = s, 0
    return s


def ytdlp_args(
    task: Task,
    st: Settings,
    url: str | None = None,
    live_title: str | None = None,
    auth: str = "auto",
    no_wait: bool = False,
    ipv4: bool = True,
    recovery_auth: str = "auto",
) -> list[str]:
    o = task.opts
    recovery = auth if task.site == "youtube" and task.kind in ("video", "audio") and auth in YOUTUBE_RECOVERY_LAYERS else ""
    auth_mode = recovery_auth if recovery else auth
    a = [
        "--newline", "--progress", "--progress-template", PROGRESS_TEMPLATE,
        "--print", "before_dl:TITLE|%(live_status)s|%(title)s",
        "--print", "before_dl:RES|%(height)s|%(fps)s",
        "--print", "after_move:FILE|%(filepath)s",
        # Nama file dengan karakter non-ASCII (emoji, tanda kutip pintar, huruf beraksen) rusak di pipa keluaran Windows
        # yang bukan UTF-8, sehingga nama file tidak dikenali. --encoding memaksa UTF-8, dan daftar file juga ditulis
        # langsung ke berkas (UTF-8) supaya hasil tiap tugas pasti diketahui.
        "--encoding", "utf-8",
        "--print-to-file", "after_move:%(filepath)s", str(filelist_path(task.id)),
        "--no-simulate", "--windows-filenames", "--trim-filenames", "150",
        "--retries", "10", "--fragment-retries", "10",
        "-P", task.dest,
    ]
    if task.site == "youtube" and task.kind in ("video", "audio"):
        # App settings are authoritative; a user's external yt-dlp config
        # must not silently inject cookies into the anonymous first attempt.
        a.append("--ignore-config")
    node = bundled_node()
    if node:
        a += ["--js-runtimes", f"node:{node}"]
    a += _auth(task, st, auth_mode)
    limit = effective_speed(st)
    if limit:
        a += ["--limit-rate", limit]

    kind = task.kind
    if kind in ("video", "audio"):
        # Track the exact expected output, even if post-processing fails before
        # yt-dlp emits its authoritative after_move result.
        a += ["--print", "before_dl:TARGET|%(filename)s"]
        frag = max(1, min(8, int(st["fragments"])))
        sync = (kind == "video" and task.site == "youtube" and o.get("sync_dl_ffmpeg") and not o.get("no_sync")
                and bool(find_tool("ffmpeg")))
        if recovery:
            # Fresh extraction with the same output template allows yt-dlp to
            # reuse completed tracks and resume .part files when formats match.
            # Avoid extra processes/parallel requests after a transfer failure.
            a += ["--continue", "--part", "--concurrent-fragments", "1",
                  "--abort-on-unavailable-fragments", "--retry-sleep", "http:linear=1:3:1",
                  "--retry-sleep", "fragment:linear=1:3:1", "--retries", "3", "--fragment-retries", "3",
                  "--socket-timeout", "20", "--extractor-retries", "2"]
            if not SECTION_RE.match(str(o.get("section", "")).replace(" ", "")):
                a += ["--downloader", "native"]
            # A different address family/connection can help a failed transfer.
            # Keep normal address selection in the alternative-stage attempt.
            if recovery == "yt_resume":
                a += ["--force-ipv4"]
        else:
            if sync:  # video & audio ditarik dan dimuxing dalam satu proses ffmpeg, seperti merekam live: selalu sejajar
                a += ["--downloader", "ffmpeg", "--downloader-args", "ffmpeg_i:-fflags +genpts"]
            elif frag > 1:  # unduh potongan HLS/DASH secara paralel: jauh lebih cepat untuk video panjang
                a += ["--concurrent-fragments", str(frag)]
            if not sync and st["aria2"] and task.site not in SOCIAL and find_tool("aria2c"):
                a += ["--downloader", "http,https:aria2c", "--downloader-args", "aria2c:-x 8 -s 8 -k 1M"]
        a += _video_args(o) if kind == "video" else _audio_args(o)
        if recovery == "yt_alternate":
            # Prefer a different stream protocol/codec, NOT a lower height.
            # Keep the original -f selector and output naming untouched.
            sort = "res,proto:m3u8_native,vcodec:vp9,acodec:opus" if kind == "video" else "proto:m3u8_native,acodec:opus"
            a += ["-S", sort]
        if o.get("playlist"):
            a.append("--yes-playlist")
            if o.get("playlist_items"):
                a += ["--playlist-items", o["playlist_items"]]
        else:
            a.append("--no-playlist")
        custom = _safe_name(o.get("custom_name", "")) if not o.get("playlist") else ""
        a += ["-o", f"{quality_prefix(o)}{custom}.%(ext)s" if custom else naming_template(o)]
        if o.get("subtitles") or o.get("embed_subs"):
            a += ["--write-subs", "--sub-langs", SUB_LANGS.get(o.get("sub_lang"), SUB_LANGS[SUB_DEFAULT]) + ",-live_chat"]
            if o.get("sub_auto"):
                a.append("--write-auto-subs")
        if o.get("embed_subs"):
            a.append("--embed-subs")
        if o.get("music_studio"):
            a += ["--match-filter", "!is_live & !is_upcoming"]
            # Keep album artwork beside each track, even if its container cannot embed images.
            if o.get("embed_meta"):
                a += ["--embed-metadata"]
            if o.get("music_cover"):
                a += ["--write-thumbnail", "--convert-thumbnails", "jpg"]
                if o.get("embed_meta") and o.get("music_format") in ("M4A", "MP3", "FLAC", "Opus"):
                    a += ["--embed-thumbnail"]
        elif o.get("music_assets"):
            if o.get("embed_meta"):
                a += ["--embed-metadata"]
            if o.get("music_cover"):
                # Preserve the original Audio mode format; the exact-stem cover works with any codec.
                a += ["--write-thumbnail", "--convert-thumbnails", "jpg"]
                if str(o.get("audio_format", "")).startswith("MP3"):
                    a += ["--embed-thumbnail"]
        elif o.get("embed_meta"):
            a += ["--embed-metadata", "--embed-thumbnail", "--convert-thumbnails", "jpg"]
        sec = str(o.get("section", "")).replace(" ", "")
        if SECTION_RE.match(sec):  # potong bagian tertentu, mis. 10:00-12:30
            a += ["--download-sections", f"*{sec}", "--force-keyframes-at-cuts"]
        if o.get("sponsorblock") and task.site == "youtube":
            a += ["--sponsorblock-remove", "sponsor,selfpromo,interaction"]
    elif kind == "image":
        a += ["--ignore-errors", "-o", "%(autonumber)s_%(id)s.%(ext)s"]
        if task.site == "tiktok":
            a += ["--write-thumbnail", "--convert-thumbnails", "jpg"]
    elif kind == "live":
        stamp = live_stamp()
        out = f"{_safe_name(live_title)} {stamp}.%(ext)s" if live_title else f"%(title)s [%(id)s] {stamp}.%(ext)s"
        if task.site == "idn" and live_title:
            # Keep the unique stamp even when yt-dlp trims long filenames.
            short_title = _safe_name(live_title).encode("utf-8")[:110].decode("utf-8", "ignore").rstrip(" .") or "IDN live"
            out = f"{short_title} {stamp}.%(ext)s"
        # YouTube: ikut live yang sudah berjalan tapi tetap ambil dari awal siaran (butuh DVR aktif di siaran itu).
        # Hanya sambungan pertama; sambungan ulang kembali ke live saat ini supaya bagian awal tidak terunduh dobel.
        # YouTube live: HANYA aliran yang sudah menyatu (video+audio dalam satu), direkam satu proses ffmpeg. Unduh video dan
        # audio terpisah (termasuk "dari awal siaran") tidak diizinkan karena bisa tidak sinkron.
        from_start = False
        h = quality_height(o.get("quality", "Terbaik"))
        cap = f"[height<={h}]" if h else ""
        if task.site == "youtube":
            if o.get("allow_split"):  # cadangan: tetap lewat satu proses ffmpeg (--downloader ffmpeg di bawah)
                sel = f"b{cap}/bv*{cap}+ba/b" if cap else "b/bv*+ba"
            else:
                sel = f"b{cap}/b" if cap else "b"
        elif cap:
            sel = f"b{cap}/bv*{cap}+ba/b"
        else:
            sel = "b/bv*+ba"
        a += ["-f", sel, "--no-part", "--no-playlist", "--concurrent-fragments", "4", "-o", out]
        if from_start:
            a += ["--live-from-start"]
        else:
            a += ["--hls-use-mpegts"]
            if task.site == "youtube":  # satu proses ffmpeg memegang semua aliran; timestamp asli aliran tidak ditulis ulang
                a += ["--downloader", "ffmpeg"]
                if st["live_rw_timeout2"]:  # jaringan putus: ffmpeg menyerah setelah 30 dtk tanpa data -> sambung ulang berjalan
                    a += ["--downloader-args", "ffmpeg_i:-rw_timeout 30000000"]
                if st["live_copyts3"]:  # jaga waktu asli siaran: awal video & audio tidak diratakan ke 0 sendiri-sendiri
                    a += ["--downloader-args", "ffmpeg:-copyts"]
        a += ["--retries", "20", "--fragment-retries", "30", "--retry-sleep", "fragment:exp=1:4"]
        if LIVE_WAIT.get(st["live_wait"], None) is not None and not no_wait:
            a += ["--wait-for-video", "10-60"]
        if no_wait and task.site == "youtube":  # menyambung ulang: jangan sampai mengunduh rekaman penuh setelah siaran usai
            a += ["--match-filters", "is_live"]
        if task.site == "tiktok":
            a += ["--referer", "https://www.tiktok.com/"]
        elif task.site == "showroom":
            a += ["--referer", "https://www.showroom-live.com/"]
        if task.site in ("showroom", "idn"):
            # CDN sering timeout lewat IPv6/koneksi lambat: paksa IPv4 (bergantian), batas koneksi lebih longgar
            a += ["--socket-timeout", "40", "--extractor-retries", "3"]
            if ipv4:
                a += ["--force-ipv4"]
    a.append(ytdlp_url(url or task.url))
    return a


def gallery_args(task: Task, st: Settings, url: str | None = None) -> list[str]:
    a = ["-D", task.dest]
    if task.site in cookies.SITES:
        if cookies.has_cookies(task.site):
            a += ["--cookies", str(cookies.cookie_path(task.site))]
        elif _browser(st):
            a += ["--cookies-from-browser", _browser(st)]
    a.append(url or task.url)
    return a


def gallery_candidates(url: str) -> list[str]:
    """Alamat yang dicoba gallery-dl, berurutan. gallery-dl hanya mendukung URL foto/album Facebook,
    bukan /share/ atau /posts/, jadi dari id di alamat asli dibuatkan juga bentuk photo/?fbid=."""
    out = [url]
    if site_of(url) == "tiktok" and "/photo/" in url:
        out.append(url.replace("/photo/", "/video/"))
    if site_of(url) == "facebook" and not re.search(r"/photo(\.php)?/?\?", url):
        m = re.search(r"[?&](?:fbid|story_fbid)=(\d+)", url) or re.search(r"/(?:posts|videos)/(\d+)", url)
        if m:
            out.append(f"https://www.facebook.com/photo/?fbid={m[1]}")
    return out


FB_PHOTO_HINT = (
    "Tidak ada video di postingan ini. Untuk foto Facebook, buka fotonya lalu salin tautannya "
    "(facebook.com/photo/?fbid=...), dan impor cookie Facebook."
)


# ---------------------------------------------------------------- pesan error
_FRIENDLY = [
    ("timed out", "Koneksi ke server siaran habis waktu (timeout). Cek internet/VPN/DNS, atau coba jaringan lain."),
    ("Connection refused", "Koneksi ke server ditolak. Cek internet/VPN/DNS, atau coba jaringan lain."),
    ("confirm you’re not a bot", "YouTube meminta verifikasi. Impor cookie YouTube di Pengaturan."),
    ("confirm you're not a bot", "YouTube meminta verifikasi. Impor cookie YouTube di Pengaturan."),
    ("401 Unauthorized", "Situs menolak sesi (401). Cookie kadaluarsa/ditolak, atau gallery-dl sudah ketinggalan. Impor ulang cookie dan coba Pengaturan > Perbarui gallery-dl."),
    ("HTTP Error 429", "Terlalu banyak permintaan (429). Tunggu sebentar lalu ulangi."),
    ("rate limit", "Terlalu banyak permintaan. Tunggu sebentar lalu ulangi."),
    ("login required", "Konten ini butuh login. Impor cookie situsnya di Pengaturan."),
    ("requires authentication", "Konten ini butuh login. Impor cookie situsnya di Pengaturan."),
    ("confirm your age", "Konten dibatasi umur. Impor cookie akun yang sudah login."),
    ("cannot parse data", "Facebook menolak tautan ini. Pastikan videonya publik atau impor cookie Facebook."),
    ("unable to extract", "yt-dlp belum cocok dengan perubahan situs ini. Coba Pengaturan > Perbarui yt-dlp."),
    ("no video formats", "Tidak ada video yang bisa diambil dari tautan ini."),
    ("not currently live", "Siaran sedang tidak live. Atur Pengaturan > Rekam live kalau mau menunggu sampai mulai."),
    ("is offline", "Siaran sedang offline."),
    ("HTTP Error 403", "Situs menolak akses (403). Impor cookie akun yang masih login, lalu perbarui yt-dlp dan gallery-dl."),
    ("403 Forbidden", "Situs menolak akses (403). Impor cookie akun yang masih login, lalu perbarui yt-dlp dan gallery-dl."),
    ("Private video", "Video privat. Impor cookie akun yang punya akses."),
    ("Unsupported URL", "Tautan ini tidak didukung."),
    ("Video unavailable", "Video tidak tersedia."),
    ("ffmpeg", "ffmpeg tidak ditemukan atau gagal. Taruh ffmpeg di folder aplikasi."),
]


def friendly_error(raw: str) -> str:
    if not raw:
        return "Unduhan gagal. Buka log untuk detailnya."
    for needle, msg in _FRIENDLY:
        if needle.lower() in raw.lower():
            return msg
    return re.sub(r"^ERROR:\s*(\[[^\]]+\]\s*)?", "", raw).strip()[:180]
