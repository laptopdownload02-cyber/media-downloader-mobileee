"""Pure helpers for opt-in studio features; no startup work."""
from __future__ import annotations

import datetime as dt
import re
from collections import namedtuple
from pathlib import Path
from urllib.parse import urlparse

# Enable access to a tool, not background execution. All costly tools are off.
FEATURES = (
    ('studio_replay', 'Instant Replay', False),
    ('studio_multiview', 'Live Multiview', False),
    ('studio_highlight', 'Smart Highlight', False),
    ('studio_recovery', 'Recording Recovery', False),
    ('studio_heatmap', 'Chat Heatmap', False),
    ('studio_mini', 'Mini Player', False),
    ('studio_skip', 'Manual SponsorBlock / Skip Segments', False),
    ('studio_remote', 'Remote Control (LAN)', False),
    ('studio_scrub', 'Thumbnail Scrubbing', False),
    ('studio_island', 'Dynamic Island', False),
    ('studio_library', 'Smart Library', True),
    ('studio_theme', 'Theme Studio', True),
    ('studio_normalize', 'Audio Normalization', False),
)
MUSIC_FEATURES = (
    ('music_studio', 'Music Studio / desktop music player', True),
    ('music_online_lyrics', 'Music: automatically find synced lyrics on download / playback (LRCLIB)', True),
    ('music_embed_lyrics', 'Music: embed lyrics into audio (supported formats)', False),
    ('music_catalog', 'Music: match album metadata and artwork (Deezer catalog)', False),
    ('music_art_effects', 'Music: artwork adaptive background', True),
    ('music_motion', 'Music: artwork motion when playing / paused', False),
    ('music_replaygain', 'Music: ReplayGain normalization (existing tags)', False),
    ('music_library', 'Music: library and favorites', True),
    ('music_cover', 'Music: download artwork', True),
    ('music_tags', 'Music: embed track metadata', True),
    ('music_mini', 'Music: mini player', False),
)
# Stored separately from the opt-in switch; all values are logical screen pixels.
ISLAND_OPTIONS = {
    'island_scale': (100, 70, 150),
    'island_opacity': (90, 40, 100),
    'island_margin': (12, 0, 60),
}
ISLAND_STYLE_OPTIONS = {
    "island_style": (("Jam digital matrix","digital"),("Klasik","classic")),
    "island_number_animation": (("Angka bergeser","slide"),("Pixel dissolve","pixel"),("Tanpa animasi","off")),
}
ISLAND_KEYS = frozenset((*ISLAND_OPTIONS, *ISLAND_STYLE_OPTIONS, 'island_speed', 'island_monitor', 'island_lyrics', 'studio_island', 'island_lyric_animation', 'music_lyric_animation', 'music_lyric_animation_speed'))


def island_value(settings, key):
    default, low, high = ISLAND_OPTIONS[key]
    try:
        return max(low, min(high, int(settings[key])))
    except (KeyError, TypeError, ValueError, OverflowError):
        return default


def island_choice(settings, key):
    options=ISLAND_STYLE_OPTIONS[key]
    try:
        value=settings[key]
    except (KeyError, TypeError):
        value=None
    return value if value in tuple(v for _,v in options) else options[0][1]


IslandMetric = namedtuple("IslandMetric","key caption value slots")


def island_metrics(active, speed_enabled):
    """Real download measurements; never synthesize progress or elapsed seconds."""
    from .models import RUNNING, FINALIZING
    from .util import human_speed
    live=[t for t in active if t.kind=="live"]
    regular=[t for t in active if t.kind!="live"]
    fields=[]
    if live:
        elapsed=max(max(0,int(t.rec_secs or 0)) for t in live)
        h,rem=divmod(elapsed,3600);m,s=divmod(rem,60)
        recording=any(t.status==RUNNING and not (t.waiting or t.link) for t in live)
        label="REC" if recording else "RECONNECT" if any(t.link for t in live) else "WAIT LIVE" if any(t.waiting for t in live) else "SAVING"
        if len(live)>1:
            label+=f" · {len(live)}"
        value=f"{h:02d}:{m:02d}:{s:02d}" if h else f"{m:02d}:{s:02d}"
        if not elapsed and not recording and label.startswith(("WAIT","RECONNECT")):
            value="--:--"
        fields.append(IslandMetric("live",label,value,max(5,len(value))))
    if regular:
        known=[t for t in regular if getattr(t,"progress_known",True)]
        value=f"{round(100*min(1.,max(0.,sum(t.progress for t in known)/len(known))))}%" if known else "--%"
        label="SAVING" if all(t.status==FINALIZING for t in regular) else "DOWNLOAD"
        fields.append(IslandMetric("progress",f"{label} · {len(regular)}",value,4))
    if active and speed_enabled:
        speed=sum(max(0,t.speed or 0) for t in active)
        number,unit=human_speed(speed).rsplit(" ",1) if speed else ("0","B/s")
        fields.append(IslandMetric("speed",f"SPEED · {unit}",number,max(5,len(number))))
    return tuple(fields)


def island_position(area, size, margin):
    """Bottom-right of the usable work area, including negative monitor origins."""
    x, y, w, h = area
    sw, sh = size
    return max(x, x + w - sw - margin), max(y, y + h - sh - margin)


THEME_FIELDS = ('bg','surface','card','raised','hover','border','text','muted','accent','accent2')
HEX = re.compile(r'^#[0-9a-fA-F]{6}$')


def validate_theme(value):
    if not isinstance(value, dict) or type(value.get('dark')) is not bool:
        raise ValueError('Invalid theme: dark must be true or false.')
    colors = value.get('colors')
    if not isinstance(colors, dict) or any(not isinstance(colors.get(k), str) or not HEX.fullmatch(colors[k]) for k in THEME_FIELDS):
        raise ValueError('Invalid theme: all ten colors must be #RRGGBB.')
    return {'dark': value['dark'], 'colors': {k: colors[k].lower() for k in THEME_FIELDS}}


def creator(task):
    opts = task.opts or {}
    for k in ('uploader','channel','creator'):
        if isinstance(opts.get(k), str) and opts[k].strip(): return opts[k].strip()
    try:
        parts = [x for x in urlparse(task.url).path.split('/') if x]
        if parts and parts[0].startswith('@'): return parts[0]
        if len(parts)>1 and parts[0] in ('channel','user','c','r'): return parts[1]
        if task.site == 'idn' and len(parts)>1 and parts[1]=='live': return parts[0]
        if task.site == 'instagram' and len(parts)>1 and parts[1] not in ('p','reel','reels','tv') and parts[0] not in ('p','reel','reels','tv','stories'): return parts[0]
    except (ValueError, AttributeError): pass
    return 'Unknown creator'


def group_library(tasks, mode):
    from .models import DONE
    from .librarytools import existing_media
    groups = {}
    for task in tasks:
        if task.status != DONE: continue
        paths = existing_media(task)
        if not paths: continue
        if mode == 'creator': key = creator(task)
        elif mode == 'date':
            try: key = dt.datetime.fromtimestamp(task.finished_at or task.created).strftime('%Y-%m')
            except (ValueError, OverflowError, OSError): key = 'Unknown date'
        elif mode == 'kind': key = task.kind
        else: key = task.site
        groups.setdefault(key, []).append((task, paths))
    return groups


def thumbnail_bucket(ms):
    return max(0, int(ms)//2000*2000)


def thumbnail_args(source, ms):
    return ['-nostdin','-hide_banner','-loglevel','error','-ss',f'{max(0,ms)/1000:.3f}','-i',str(source),'-map','0:v:0','-an','-frames:v','1','-vf','scale=180:100:force_original_aspect_ratio=decrease','-f','image2pipe','-vcodec','mjpeg','pipe:1']


def normalize_args(source, output):
    # Preserve the original video stream and re-encode the first audio stream.
    return ['-nostdin','-n','-hide_banner','-loglevel','error','-i',str(source),'-map','0:v:0?','-map','0:a:0','-c:v','copy','-af','loudnorm=I=-16:TP=-1.5:LRA=11','-c:a','aac','-b:a','160k',str(output)]


def island_content(lyrics_enabled, now_playing, download_text):
    """A single display: playing music has priority, including instrumental breaks."""
    if lyrics_enabled and now_playing is not None:
        lyric, title = now_playing
        return ('lyric', str(lyric or '').strip() or str(title or '').strip() or 'Music')
    return ('download', download_text) if download_text else ('', '')


def island_width(natural_width, screen_width, scale, margin):
    available = max(1, int(screen_width) - 2 * int(margin))
    cap = min(available, max(1, int(screen_width * .65)), max(1, round(660 * scale)))
    return max(1, min(cap, max(round(100 * scale), int(natural_width))))


def island_music_source(sources, source, value):
    """Newest started player wins; older players' position changes cannot steal priority."""
    if value is None:
        sources.pop(source, None)
    else:
        sources[source] = value
    if not sources:
        return None, None
    latest = next(reversed(sources))
    return latest, sources[latest]
