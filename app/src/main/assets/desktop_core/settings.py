from __future__ import annotations

import json
import os
from pathlib import Path

from .paths import data_dir
from .optionaltools import FEATURES, MUSIC_FEATURES, ISLAND_OPTIONS, ISLAND_STYLE_OPTIONS

DEFAULTS = {
    **{key: default for key, _, default in (*FEATURES, *MUSIC_FEATURES)},
    **{key: spec[0] for key, spec in ISLAND_OPTIONS.items()},
    **{key: choices[0][1] for key, choices in ISLAND_STYLE_OPTIONS.items()},
    "music_format": "M4A",
    "music_lyric_delay_ms": 500,
    "music_lyric_animation": "smooth",
    "music_lyric_animation_speed": 30,
    "island_lyric_animation": "follow",
    "music_lyrics_auto_v1": True,
    "island_speed": True,
    "island_lyrics": True,
    "island_monitor": "owner",
    "custom_theme": {},
    "dest_dir": str(Path.home() / "Downloads" / "Media Downloader"),
    "media_search_roots": [],  # remembered folders for on-demand relinking
    "max_parallel": 3,
    "max_live_parallel": 3,       # independent live recording slots; 1 for low-memory PCs
    "geometry": "",
    "live_wait": "Tidak menunggu",
    "live_reconnect": "15 menit",
    "live_from_start": True,
    "live_sync": True,
    "side_collapsed": False,
    "studio_matrix_status": True,  # compact LED digits in Studio status strip
    "studio_matrix_cards": True,   # compact LED digits in Studio progress readouts
    "studio_dock": False,  # floating capsule is the Studio default
    "sponsorblock": False,
    "auto_split_live": "off",  # optional post-record export, no work when disabled
    "drawers": ["Umum"],
    "fragments": 4,
    "aria2": False,
    "sched_on": False,
    "sched_from": "23:00",
    "sched_to": "06:00",
    "sched_speed": "Tanpa batas",
    # Inert compatibility keys for pre-8.44.46 backup files; no Monitor service.
    "watchlist": [],
    "watch_on": False,
    "watch_interval": 90,
    "after_all": "Tidak ada",
    "speed_limit": "Tanpa batas",
    "theme": "Sistem",
    "studio_intro": True,  # optional one-shot startup animation, Studio themes only
    "language": "id",
    "app_name": "Media Downloader",
    "app_logo": "",
    "app_logo_preset": "arrow",
    "show_name": True,
    "show_logo": True,
    "accent": "Biru",
    "watch_clipboard": True,
    "browser_cookies": "Tidak dipakai",
    "mode": "Otomatis",
    "quality": "Terbaik",
    "audio_format": "M4A (tanpa konversi)",
    "audio_lang": "Bawaan",
    "subtitles": False,
    "embed_subs": False,
    "embed_meta": False,
    "playlist": False,
    "naming": "Judul [ID]",
    "naming_custom": "",
    "sub_lang": "Indonesia + Inggris",
    "sub_auto": False,
    "dup_mode": "Tanya",
    "dup_live_history": False,  # completed recording checks only; active URL protection stays on
    "fx_done": True,
    "fx_glow": True,
    "progress_style": "default",
    "fx_wave": True,
    "fx_tint": True,
    "fx_shake": True,
    "fx_fade": True,
    "sound_on": True,
    "hotkey_on": False,            # pintasan global tempel tautan (Windows)
    "hotkey_combo": "Ctrl+Alt+V",
    "sound_done": "chime",         # bunyi saat selesai: "" (mati), ID nada bawaan, atau custom:<hash>
    "sound_fail": "low",           # bunyi saat gagal, pilihannya sama
    "platform_folders": True,
    "compat_best": False,
    "sync_dl_ffmpeg": False,
    "sync_reencode2": False,
    "live_audio_shift2": 0.0,
    "live_trim_secs": 0.0,
    "live_copyts3": False,
    "history_view": "card",
    "fx_parallax": True,
    "show_live_stats": True,
    "live_rw_timeout2": False,
    "power_mode": "balance",       # hemat | balance | performa
    "perf_plugged_only": True,     # Performa hanya berlaku saat dicas; di baterai otomatis turun ke Seimbang
    "perf_system_boost": True,     # Performa: minta Windows prioritas lebih tinggi, tanpa pembatasan daya, tahan tidur
    "fx_menu": True,               # animasi dan bayangan menu melayang
    "diagnostics_enabled": True, # local crash/event and slow-settings logs
    "show_status_strip": True,     # bilah status (laju internet, CPU, RAM, kuota) di halaman Unduhan
    "auto_shots": False,           # screenshot otomatis setelah video selesai (bisa diubah per unduhan di panel kualitas)
    "live_chat": True,             # automatically archive comments
    "idn_archive_chat": False,     # opt-in JKT48Connect provider
    "idn_chat_block_media": True,  # avoid downloading the same live video twice
    "idn_direct_record": True,     # FFmpeg-only for simple resolved HLS; fallback to yt-dlp
    "idn_use_webview2": True,     # embedded Windows runtime, no full browser
    "idn_browser_headless": True, # no browser window during capture
    "idn_use_official_browser": True, # use an isolated browser for authorized chat capture
    "idn_browser_chat": True,      # public IDN WebSocket chat (legacy key)
    "idn_wss_v1": True,           # one-time migration from failed provider
    "offline_chat_v1": True,       # one-time migration from the experimental opt-in
    "live_thumb": False,           # panel kualitas siaran live: simpan thumbnail ke folder "Thumbnail Live"
    "ext_tiktokio": True,
    "ext_tikdownloader": True,
    "ext_ytmp3gg": True,
    "ext_ytmp3gl": True,
    "ext_tvd": True,
    "ext_savetwt": True,
    "ext_spotidown": True,
    "ext_spotimate": True,
    "ext_snapsave": True,
    "ext_threadster": True,
    "ext_pindown": True,
    "ext_indown": True,            # lapis terakhir Instagram: server InDown (pihak ketiga)
    "ext_fastdl": True,            # lapis terakhir Instagram: server FastDL (pihak ketiga)
    "auto_retry": 0,               # ulangi otomatis unduhan biasa yang gagal (0 = mati, maks 3 kali)
    "keep_days": 0,                # hapus otomatis riwayat lebih tua dari N hari (0 = simpan selamanya); sematan dan catatan aman
    "route_rules": "",             # aturan folder tujuan cerdas, satu per baris: kondisi => Subfolder (lihat routing.py)
    "verify_media": False,         # cek berkas selesai lewat ffprobe (ada audio+video, terbaca); rusak = dianggap gagal
    "quota_gb": 0.0,               # rem kuota harian: jeda semua antrean bila data hari ini melewati batas (GB, 0 = mati)
    "watch_folder": "",            # folder impor: file .txt berisi tautan otomatis masuk antrean lalu dipindah ke 'selesai'
    "sound_live": "pop",           # legacy monitor tone, no longer exposed or played
    "tray_progress": True,         # ikon tray menjadi cincin progres saat mengunduh
    "progress_toast": 0,           # notifikasi tiap kelipatan N% per unduhan (0 = mati, 25 atau 50), hanya saat jendela tidak aktif
    "title_progress": True,        # judul jendela menampilkan persen unduhan yang berjalan
    "auto_convert": "",            # setelah video selesai: "" (mati) | mp3 | m4a | p720 | h265 (file asli selalu dipertahankan)
    "shots_n": 10,                 # jumlah screenshot per video (1-10)
    "heavy_vidthumb": True,        # thumbnail dari frame video lewat ffmpeg (fitur berat)
}


# Legacy external-notification settings are retired; never re-export/restore them.
REMOVED_NOTIFICATION_KEYS = frozenset(("hook_on","hook_discord","hook_tg_token","hook_tg_chat"))
_REMOVED_DRAWER = "Notifikasi (Telegram / Discord)"


def retire_notification_settings(data: dict) -> bool:
    changed=bool(REMOVED_NOTIFICATION_KEYS.intersection(data))
    for key in REMOVED_NOTIFICATION_KEYS:
        data.pop(key,None)
    drawers=data.get("drawers")
    if isinstance(drawers,list) and _REMOVED_DRAWER in drawers:
        data["drawers"]=[x for x in drawers if x!=_REMOVED_DRAWER]
        changed=True
    return changed


def atomic_write_json(path: Path, data) -> None:
    tmp = path.with_suffix(path.suffix + ".tmp")
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(data, f, indent=2, ensure_ascii=False)
    os.replace(tmp, path)


class Settings:
    def __init__(self, path: Path | None = None):
        self.path = path or (data_dir() / "settings.json")
        self.data = dict(DEFAULTS)
        try:
            with open(self.path, "r", encoding="utf-8") as f:
                loaded = json.load(f)
            if isinstance(loaded, dict):
                migrated = retire_notification_settings(loaded)
                self.data.update({k: v for k, v in loaded.items() if k in DEFAULTS})
                if not loaded.get("music_lyrics_auto_v1"):
                    self.data["music_online_lyrics"] = True
                    migrated = True
                if not loaded.get("idn_wss_v1"):
                    self.data["idn_browser_chat"] = True
                    self.data["idn_archive_chat"] = False
                    migrated = True
                if not loaded.get("offline_chat_v1"):
                    self.data["live_chat"] = True
                    migrated = True
                if migrated:
                    self.save()
        except (OSError, ValueError):
            pass

    def __getitem__(self, key):
        return self.data[key]

    def __setitem__(self, key, value):
        if key not in DEFAULTS:
            raise KeyError(key)
        self.data[key] = value
        self.save()

    def save(self) -> None:
        try:
            retire_notification_settings(self.data)
            atomic_write_json(self.path, self.data)
        except OSError:
            pass
