"""On-demand music metadata, lyrics and search helpers. No background startup work."""
from __future__ import annotations
import bisect
import json
import math
import os
import re
import subprocess
import shutil
import tempfile
import unicodedata
import urllib.parse
import urllib.error
import urllib.request
from pathlib import Path

AUDIO_EXTS = frozenset(('.mp3','.m4a','.flac','.opus','.ogg','.wav','.aac','.mka'))
FORMATS = ('M4A','MP3','Opus','FLAC','WAV')
STAMP = re.compile(r'\[(\d{1,4}):(\d{2})(?:[.:](\d{1,3}))?\]')
WORD = re.compile(r'<(\d{1,4}):(\d{2})(?:[.:](\d{1,3}))?>')
VIDEO_ID = re.compile(r'^[A-Za-z0-9_-]{11}$')


def ms(match):
    m,s,frac = match.groups()
    return (int(m)*60+int(s))*1000+int((frac or '').ljust(3,'0'))


def parse_lrc(text):
    """Multiple timestamps, embedded offset, enhanced LRC word timestamps."""
    offset = re.search(r'^\[offset:\s*([+-]?\d+)\]',text,re.M|re.I)
    shift = -max(-600000,min(600000,int(offset.group(1)))) if offset else 0
    rows = []
    for line in text.splitlines()[:15000]:
        # Only leading timestamps belong to the line; bracketed text within lyrics is literal.
        line = line.lstrip('\ufeff \t')
        stamps = []
        pos = 0
        while (stamp := STAMP.match(line, pos)) is not None:
            stamps.append(stamp)
            pos = stamp.end()
        if not stamps: continue
        content = line[pos:].strip()
        words=[]; markers=list(WORD.finditer(content))
        for i, mark in enumerate(markers):
            part=content[mark.end():markers[i+1].start() if i+1<len(markers) else len(content)]
            if part: words.append((max(0,ms(mark)+shift),part))
        cleaned=WORD.sub('',content).strip()
        if words and content[:markers[0].start()].strip():words.insert(0,(max(0,ms(stamps[0])+shift),content[:markers[0].start()]))
        for stamp in stamps:
            rows.append((max(0,ms(stamp)+shift),cleaned,words if len(stamps)==1 else []))
    return sorted(rows,key=lambda r:r[0]) if any(r[1] for r in rows) else []


def active_line(times, position, offset=0):
    return bisect.bisect_right(times,position+offset)-1


DEFAULT_LYRIC_DELAY_MS = 500


def lyric_delay(settings):
    try:return max(-5000,min(5000,int(settings['music_lyric_delay_ms'])))
    except (KeyError,TypeError,ValueError,OverflowError):return DEFAULT_LYRIC_DELAY_MS


def lyric_line_times(rows):
    """Explicit first-word timing can be later than a line's display timestamp."""
    result=[]
    for start,text,words in rows:
        first=start
        if words and text and norm(''.join(w for _,w in words))==norm(text):
            first=max(start,words[0][0])
        result.append(max(result[-1] if result else 0,first))
    return result


def timing_rate(value):
    try:value=float(value)
    except (ValueError,TypeError,OverflowError):return 1.0
    return value if math.isfinite(value) and .8<=value<=1.2 else 1.0


def lyric_clock(position, offset=0, rate=1.0):
    """Map actual audio position to lyric timestamps; negative offset delays lyrics."""
    return position*timing_rate(rate)+offset


def lyric_seek(stamp, offset=0, rate=1.0):
    rate=timing_rate(rate)
    pos=max(0,math.ceil((stamp-offset)/rate))
    # Avoid floating point round-off at an exact boundary.
    if pos and lyric_clock(pos-1,offset,rate)>=stamp:pos-=1
    if lyric_clock(pos,offset,rate)<stamp:pos+=1
    return pos


def playback_delay(offset, rate=1.0):
    """Signed delay in actual audio milliseconds (not scaled lyric clock)."""
    return round(-offset / timing_rate(rate))


def offset_for_delay(delay, rate=1.0):
    """Positive delay moves every lyric transition later in the audio."""
    return round(-max(-30000, min(30000, int(delay))) * timing_rate(rate))


def next_lyric_time(times, position, offset=0, rate=1.0):
    index = active_line(times, lyric_clock(position, offset, rate)) + 1
    if index >= len(times):
        return None
    # First integer audio position at which the next line becomes active.
    return lyric_seek(times[index], offset, rate)


def calibrate_lyrics(first, second=None):
    """Anchors: (actual audio milliseconds, source lyric milliseconds)."""
    audio,stamp=first
    rate=1.0
    if second is not None:
        delta=second[0]-audio
        if abs(delta)<10000:raise ValueError('Choose two lines at least 10 seconds apart.')
        rate=(second[1]-stamp)/delta
        if not math.isfinite(rate) or not .8<=rate<=1.2:raise ValueError('These anchors do not describe a plausible timing drift.')
    offset=round(stamp-audio*rate)
    if abs(offset)>30000:raise ValueError('Timing correction exceeds 30 seconds; check the lyric edition.')
    return offset,rate


def audio_args(fmt):
    fmt = str(fmt).lower()
    if fmt not in {f.lower() for f in FORMATS}: raise ValueError('Unsupported music format')
    args=['-f','ba[ext=m4a]/ba' if fmt=='m4a' else 'ba','-x','--audio-format',fmt]
    if fmt in ('mp3','opus'): args += ['--audio-quality','0']
    return args


def youtube_url(url):
    try:
        u=urllib.parse.urlsplit(url)
        return u.scheme=='https' and u.hostname in ('youtube.com','www.youtube.com','music.youtube.com','m.youtube.com','youtu.be') and not u.username and not u.password and u.port in (None,443)
    except ValueError: return False


def search_args(query):
    query=query.strip()
    if not query or len(query)>500: raise ValueError('Enter a song or artist (maximum 500 characters).')
    if '://' in query and not youtube_url(query): raise ValueError('Use a YouTube link, or type the song and artist.')
    target=query if youtube_url(query) else 'ytsearch20:'+query
    return ['--ignore-config','--flat-playlist','--dump-single-json','--skip-download','--no-warnings','--socket-timeout','8','--retries','1','--playlist-end','100','--encoding','utf-8','--',target]


def search_results(value):
    if not isinstance(value,dict): return []
    entries=value.get('entries') if isinstance(value.get('entries'),list) else [value]
    result=[]; seen=set()
    for item in entries[:100]:
        if not isinstance(item,dict): continue
        id=str(item.get('id') or '')
        if not VIDEO_ID.fullmatch(id) or id in seen or item.get('live_status') in ('is_live','is_upcoming') or item.get('is_live'): continue
        seen.add(id)
        result.append({'url':'https://www.youtube.com/watch?v='+id,'title':str(item.get('track') or item.get('title') or id), 'artist':str(item.get('artist') or item.get('channel') or item.get('uploader') or ''),'duration':item.get('duration') or 0})
    return result


def metadata(path):
    """Read tags from local media without ffprobe or a network request."""
    import mutagen
    f=mutagen.File(str(path),easy=True)
    tags={}
    if f is not None:
        for key in ('title','artist','album','albumartist','genre','date','tracknumber','discnumber','composer','isrc'):
            value=f.get(key,[])
            if value: tags[key]=str(value[0] if isinstance(value,list) else value)
        tags['duration']=float(getattr(f.info,'length',0) or 0)
        tags['bitrate']=int(getattr(f.info,'bitrate',0) or 0)
        tags['sample_rate']=int(getattr(f.info,'sample_rate',0) or 0)
        tags['bits_per_sample']=int(getattr(f.info,'bits_per_sample',0) or 0)
    # RIFF/WAV tags written by FFmpeg are not always exposed by mutagen.
    if Path(path).suffix.lower()=='.wav':
        from .paths import find_tool
        exe=find_tool('ffprobe')
        if exe:
            try:
                raw=subprocess.run([exe,'-v','error','-show_format','-of','json',str(path)],capture_output=True,timeout=5,creationflags=getattr(subprocess,'CREATE_NO_WINDOW',0))
                fmt=json.loads(raw.stdout).get('format',{})
                for k,v in fmt.get('tags',{}).items():
                    if k.lower() in ('title','artist','album','genre','date','track','composer') and v:tags.setdefault('tracknumber' if k.lower()=='track' else k.lower(),str(v))
                tags.setdefault('duration',float(fmt.get('duration',0)))
            except (OSError,ValueError,subprocess.TimeoutExpired):pass
    return tags


def display_tags(path, tags=None):
    """Derive a conservative song identity from common YouTube filenames, without altering tags."""
    result = dict(metadata(path) if tags is None else tags)
    title = str(result.get('title') or Path(path).stem)
    title = re.sub(r'\s*\[[A-Za-z0-9_-]{11}\]$', '', title).strip()
    title = re.sub(r'\s*[\[(](?:official(?: music)? video|official audio|lyric(?:s)? video|official lyric(?:s)? video|audio|lyrics)[\])]$', '', title, flags=re.I).strip()
    if ' - ' in title:
        artist, track = (part.strip() for part in title.split(' - ', 1))
        known = str(result.get('artist') or '')
        if artist and track and (not known or norm(known.removesuffix(' - Topic')) == norm(artist)):
            result['artist'], title = artist, track
    result['title'] = title or Path(path).stem
    if result.get('artist'):
        result['artist'] = re.sub(r'\s+-\s+Topic$', '', str(result['artist']), flags=re.I)
    return result


def youtube_id_for_file(path):
    """Only use the exact 11-character video ID recorded in the default filename."""
    m = re.search(r'\[([A-Za-z0-9_-]{11})\]$', Path(path).stem)
    return m.group(1) if m else ''


def recover_youtube_cover(path, request=None):
    """On-demand artwork recovery for an existing download; never redownload audio."""
    if cover_bytes(path): return True
    vid = youtube_id_for_file(path)
    if not vid: return False
    from PIL import Image
    import io
    request = request or urllib.request.urlopen
    for variant in ('maxresdefault', 'hqdefault'):
        try:
            req = urllib.request.Request(f'https://i.ytimg.com/vi/{vid}/{variant}.jpg', headers={'User-Agent':'MediaDownloader/8.44.24'})
            with request(req, timeout=6) as r: raw = r.read(8_000_001)
            if len(raw)>8_000_000: continue
            with Image.open(io.BytesIO(raw)) as im:
                if im.width*im.height>16_000_000 or im.width<240 or im.height<180: continue
                im.thumbnail((1600,1600)); out=io.BytesIO(); im.convert('RGB').save(out,'JPEG',quality=92)
            target=Path(path).with_suffix('.cover.jpg')
            try:
                with target.open('xb') as f: f.write(out.getvalue())
            except FileExistsError: pass
            return bool(cover_bytes(path))
        except (OSError, ValueError): continue
    return False


def cover_bytes(path):
    """Prefer exact-stem sidecar, then embedded artwork. Never take another song's cover."""
    import mutagen
    p=Path(path)
    for ext in ('.cover.jpg','.jpg','.jpeg','.png','.webp'):
        candidate=p.with_suffix(ext)
        if candidate.is_file() and candidate.stat().st_size <= 12_000_000: return candidate.read_bytes()
    f=mutagen.File(str(p))
    if not f: return b''
    if getattr(f,'pictures',[]): return bytes(f.pictures[0].data)
    tags=f.tags or {}
    if hasattr(tags,'getall'):
        pictures=tags.getall('APIC')
        if pictures:return bytes(pictures[0].data)
    covers=tags.get('covr',[])
    if covers:return bytes(covers[0])
    if tags.get('metadata_block_picture'):
        import base64
        from mutagen.flac import Picture
        return Picture(base64.b64decode(tags['metadata_block_picture'][0])).data
    return b''


def read_lyrics(path,duration=0):
    """Prefer usable timed sidecars or embedded timed text over plain lyrics."""
    p=Path(path)
    plain=''
    for ext in ('.lrc','.ttml','.matched.lrc','.txt'):
        q=p.with_suffix(ext)
        try:
            if not q.is_file() or q.stat().st_size > 1_000_000:continue
            text=q.read_text(encoding='utf-8-sig',errors='replace')
        except OSError:continue
        if valid_timed_lyrics(text,duration):return text
        if text.strip() and not plain and not parse_lyrics(text):plain=text
    try:
        import mutagen
        f=mutagen.File(str(p)); tags=f.tags if f else None
        candidates=[]
        if tags:
            if hasattr(tags,'getall'):
                candidates.extend(str(frame.text) for frame in tags.getall('USLT'))
            for key in ('lyrics','unsyncedlyrics','\xa9lyr'):
                try:v=tags.get(key)
                except (KeyError,ValueError,TypeError):continue
                if v:candidates.append(str(v[0] if isinstance(v,list) else v))
        for text in candidates:
            if valid_timed_lyrics(text,duration):return text
            if text.strip() and not plain and not parse_lyrics(text):plain=text
    except Exception:pass
    return plain


def norm(s):
    return ' '.join(re.findall(r'\w+',unicodedata.normalize('NFKC',str(s)).casefold()))


def lyric_match(data,title,artist,duration):
    if not isinstance(data,dict):return False
    try: delta=abs(float(data.get('duration',0))-float(duration))
    except (ValueError,TypeError):return False
    return (bool(norm(title) and norm(artist)) and norm(data.get('trackName',''))==norm(title) and norm(data.get('artistName',''))==norm(artist) and 0<float(duration) and delta<=2)


def valid_timed_lyrics(text,duration=0):
    if not isinstance(text,str) or len(text)>1_000_000:return False
    rows=parse_lyrics(text)
    if not any(row[1] for row in rows):return False
    try:seconds=float(duration or 0)
    except (ValueError,TypeError):seconds=0
    return not seconds or rows[-1][0]<=seconds*1000+2000


def choose_lyrics(rows,tags):
    """Reject mismatched editions and ambiguous equally close timed results."""
    title,artist,duration=tags.get('title',''),tags.get('artist',''),tags.get('duration',0)
    album=norm(tags.get('album',''))
    ranked=[]
    for data in rows:
        if not lyric_match(data,title,artist,duration):continue
        actual_album=norm(data.get('albumName',''))
        if album and actual_album and album!=actual_album:continue
        synced=data.get('syncedLyrics') or ''
        plain=data.get('plainLyrics') or ''
        if not valid_timed_lyrics(synced,duration):synced=''
        if not isinstance(plain,str) or len(plain)>1_000_000:plain=''
        if synced or plain:
            ranked.append(((not bool(synced),not bool(album and album==actual_album),round(abs(float(data['duration'])-float(duration)),3)),synced,plain))
    if not ranked:return '', ''
    ranked.sort(key=lambda item:item[0]); best=ranked[0]
    tied=[item for item in ranked if item[0]==best[0]]
    if len({item[1] for item in tied})>1:return '', ''
    return best[1],best[2]


def lookup_lyrics(tags, request=None):
    title,artist,duration=tags.get('title',''),tags.get('artist',''),tags.get('duration',0)
    if not title or not artist or not duration:return '', ''
    try:
        if not math.isfinite(float(duration)) or float(duration)<=0:return '', ''
    except (ValueError,TypeError):return '', ''
    request=request or urllib.request.urlopen
    def get(endpoint,params):
        req=urllib.request.Request('https://lrclib.net/api/'+endpoint+'?'+urllib.parse.urlencode(params),headers={'User-Agent':'MediaDownloader/8.44.26 (lyrics lookup)'})
        with request(req,timeout=8) as r:
            raw=r.read(1_000_001)
            if len(raw)>1_000_000:raise ValueError('Lyrics response too large')
            return json.loads(raw)
    params={'track_name':title,'artist_name':artist,'duration':round(float(duration))}
    if tags.get('album'):params['album_name']=tags['album']
    try:exact=get('get',params)
    except urllib.error.HTTPError as exc:
        if exc.code!=404:raise
        exact=None
    result=choose_lyrics([exact],tags)
    if result[0]:return result
    # LRCLIB search fallback, as used by the reference Mornye provider; never relax identity/duration.
    try:
        matches=get('search',{'q':artist+' '+title})
        if isinstance(matches,list):
            best=choose_lyrics(matches[:100],tags)
            if best[0]:return best
            if not result[1]:return best
    except (OSError,ValueError):
        if not result[1]:raise
    return result


def save_text(path,text):
    if not text or len(text)>1_000_000:return False
    p=Path(path)
    try:
        with p.open('x',encoding='utf-8') as f:f.write(text)
        return True
    except FileExistsError:return False


def fetch_sidecars(path, embed=False):
    p=Path(path)
    if not p.is_file() or p.suffix.lower() not in AUDIO_EXTS:return False
    tags=display_tags(p)
    local=read_lyrics(p,tags.get('duration',0))
    if valid_timed_lyrics(local,tags.get('duration',0)):
        if embed:embed_lyrics(p,local)
        return True
    synced,plain=lookup_lyrics(tags)
    if synced:
        # Never overwrite imported or hand-edited lyrics. Preserve a separately matched result.
        target=p.with_suffix('.lrc')
        if target.exists():target=p.with_suffix('.matched.lrc')
        save_text(target,synced)
    if plain:save_text(p.with_suffix('.txt'),plain)
    if embed and (synced or plain):embed_lyrics(p,synced or plain)
    return bool(synced or plain or local)


def gain_factor(path):
    """ReplayGain attenuation only: avoid clipping/boosting above unity."""
    try:
        import mutagen
        f=mutagen.File(str(path));tags=f.tags or {}
        value=tags.get('replaygain_track_gain') or tags.get('----:com.apple.iTunes:replaygain_track_gain')
        if not value and hasattr(tags,'getall'):
            value=next((x.text for x in tags.getall('TXXX') if x.desc.lower()=='replaygain_track_gain'),None)
        if isinstance(value,list):value=value[0]
        if isinstance(value,bytes):value=value.decode('utf-8','replace')
        gain=float(re.search(r'[+-]?\d+(?:\.\d+)?',str(value)).group())
        return min(1.,10**(max(-30,min(0,gain))/20))
    except Exception:return 1.


def edit_tags(path,values):
    import mutagen
    def change(working):
        f=mutagen.File(str(working),easy=True)
        if f is None:raise ValueError('Unsupported audio file')
        if f.tags is None:f.add_tags()
        for k,v in values.items():
            if k not in ('title','artist','album','albumartist','genre','date','tracknumber','discnumber','composer','isrc'):continue
            if v.strip():f[k]=[v.strip()]
            elif k in f:del f[k]
        f.save()
    atomic_audio_edit(path,change)


def duration_text(value):
    try: n=max(0,int(float(value)))
    except (TypeError,ValueError,OverflowError):n=0
    return f'{n//60}:{n%60:02d}'


def music_state():
    from .paths import data_dir
    path=data_dir()/'music-library.json'
    try:
        if path.stat().st_size>8_000_000:raise ValueError('library too large')
        data=json.loads(path.read_text(encoding='utf-8'))
        if not isinstance(data,dict):raise ValueError('library invalid')
    except (OSError,ValueError):data={}
    return {k:data.get(k,d) if isinstance(data.get(k,d),type(d)) else d for k,d in (('imports',[]),('favorites',[]),('playlists',{}),('played',{}),('offsets',{}),('lyric_rates',{}))}


def update_music_state(fn):
    from .paths import data_dir
    from .settings import atomic_write_json
    data=music_state();fn(data);atomic_write_json(data_dir()/'music-library.json',data)
    return data


def task_for_track(url, settings, fmt='M4A', lyrics=False):
    from .commands import make_task
    if not youtube_url(url):raise ValueError('Only YouTube and YouTube Music are supported for audio downloads.')
    if fmt not in FORMATS:raise ValueError('Unsupported audio format')
    task=make_task(url,'audio',settings)
    task.dest=str(Path(settings['dest_dir'])/'Music')
    task.opts.update(music_studio=True,music_format=fmt,music_lyrics=bool(lyrics),music_catalog=bool(settings["music_catalog"]),music_cover=bool(settings['music_cover']),
                     embed_meta=bool(settings['music_tags']),playlist=False,subtitles=False,embed_subs=False,
                     sponsorblock=False,naming='Judul [ID]',naming_custom='',custom_name='',convert='')
    return task


def atomic_audio_edit(path, change):
    """Do not overwrite a user's original on failed edits or concurrent changes."""
    p=Path(path);before=p.stat()
    fd,tmp=tempfile.mkstemp(prefix='.md-music-',suffix=p.suffix,dir=p.parent);os.close(fd)
    try:
        shutil.copy2(p,tmp);change(Path(tmp));after=p.stat()
        if (after.st_size,after.st_mtime_ns)!=(before.st_size,before.st_mtime_ns):raise OSError('Audio changed while editing')
        os.replace(tmp,p)
    finally:
        try:os.unlink(tmp)
        except OSError:pass


def embed_lyrics(path,text):
    if not text or len(text)>1_000_000:raise ValueError('Invalid lyric text')
    from mutagen import File
    from mutagen.id3 import ID3,USLT
    from mutagen.mp4 import MP4
    def change(p):
        f=File(str(p))
        if f is None:raise ValueError('Unsupported lyrics format')
        if f.tags is None:f.add_tags()
        if isinstance(f.tags,ID3):
            f.tags.delall('USLT:Media Downloader:und');f.tags.add(USLT(encoding=3,lang='und',desc='Media Downloader',text=text))
        elif isinstance(f,MP4):f.tags['\xa9lyr']=[text]
        elif p.suffix.lower() in ('.flac','.opus','.ogg'):f.tags['lyrics']=[text]
        else:raise ValueError('Lyrics remain as sidecar; this audio format cannot embed them here')
        f.save()
    atomic_audio_edit(path,change)


def catalog_match(entries,tags):
    """Require a unique album release, or a matching known album/ISRC."""
    if not tags.get('title') or not tags.get('artist') or not tags.get('duration'):return None
    candidates=[]
    for item in entries[:20]:
        if not isinstance(item,dict):continue
        artist=item.get('artist') or {};album=item.get('album') or {}
        if not isinstance(artist,dict) or not isinstance(album,dict):continue
        if norm(item.get('title',''))!=norm(tags['title']) or norm(artist.get('name',''))!=norm(tags['artist']):continue
        try:
            if abs(float(item.get('duration',0))-float(tags['duration']))>3:continue
        except (ValueError,TypeError):continue
        if tags.get('album') and norm(album.get('title',''))!=norm(tags['album']):continue
        if not str(item.get('id','')).isdigit():continue
        if tags.get('isrc') and item.get('isrc') and norm(tags['isrc'])!=norm(item['isrc']):continue
        candidates.append(item)
    if not candidates:return None
    album_ids={str((c.get('album') or {}).get('id') or '') for c in candidates}
    if len(album_ids)!=1 or '' in album_ids:return None
    return candidates[0]


def _get_json(url):
    req=urllib.request.Request(url,headers={'User-Agent':'MediaDownloader/8.44.22'})
    with urllib.request.urlopen(req,timeout=10) as r:return json.loads(r.read(2_000_001))


def catalog_metadata(tags):
    query=urllib.parse.urlencode({'q':str(tags.get('artist',''))+' '+str(tags.get('title','')),'limit':15})
    result=_get_json('https://api.deezer.com/2.0/search/track?'+query)
    rows=result.get('data',[]) if isinstance(result,dict) else []
    candidate=catalog_match(rows,tags) if isinstance(rows,list) else None
    if not candidate:return None
    item=_get_json('https://api.deezer.com/2.0/track/'+str(candidate['id']))
    return item if catalog_match([item],tags) else None


def fetch_catalog_cover(url):
    """Only accept Deezer CDN artwork and verify JPEG bytes."""
    from PIL import Image
    import io
    u=urllib.parse.urlsplit(url);host=u.hostname or ''
    if u.scheme!='https' or not (host=='dzcdn.net' or host.endswith('.dzcdn.net')) or u.username or u.password or u.port not in (None,443):raise ValueError('Unsupported cover URL')
    req=urllib.request.Request(url,headers={'User-Agent':'MediaDownloader/8.44.22'})
    with urllib.request.urlopen(req,timeout=10) as r:blob=r.read(8_000_001)
    if len(blob)>8_000_000:raise ValueError('Cover too large')
    with Image.open(io.BytesIO(blob)) as img:
        if img.width*img.height>16_000_000:raise ValueError('Cover dimensions too large')
        img.thumbnail((1600,1600));out=io.BytesIO();img.convert('RGB').save(out,'JPEG',quality=92);return out.getvalue()


def enrich_catalog(path,cover=True,write_tags=True):
    """Optional Deezer catalog enrichment; does not stream audio from Deezer."""
    p=Path(path);tags=display_tags(p)
    item=catalog_metadata(tags)
    if not item:return False
    album=item.get('album') or {};values={}
    for k,v in {'album':album.get('title'),'date':item.get('release_date'),'tracknumber':item.get('track_position'),'discnumber':item.get('disk_number'),'isrc':item.get('isrc')}.items():
        if v and not tags.get(k):values[k]=str(v)
    cover_data=b''
    if cover:
        url=album.get('cover_xl') or album.get('cover_big') or ''
        if url:
            try:cover_data=fetch_catalog_cover(url)
            except Exception:pass
    if write_tags and (values or cover_data):
        from mutagen import File
        from mutagen.id3 import ID3,APIC
        from mutagen.mp4 import MP4,MP4Cover
        from mutagen.flac import FLAC,Picture
        import base64
        def change(working):
            f=File(str(working),easy=True)
            if f is not None:
                if f.tags is None:f.add_tags()
                for key,value in values.items():
                    try:f[key]=[value]
                    except (KeyError,ValueError,TypeError):pass
                f.save()
            if not cover_data:return
            f=File(str(working))
            if f is None:return
            if f.tags is None:f.add_tags()
            if isinstance(f.tags,ID3):
                f.tags.delall('APIC');f.tags.add(APIC(encoding=3,mime='image/jpeg',type=3,desc='Album cover',data=cover_data))
            elif isinstance(f,MP4):f.tags['covr']=[MP4Cover(cover_data,imageformat=MP4Cover.FORMAT_JPEG)]
            elif isinstance(f,FLAC):
                pic=Picture();pic.type=3;pic.mime='image/jpeg';pic.data=cover_data;f.clear_pictures();f.add_picture(pic)
            elif p.suffix.lower() in ('.opus','.ogg'):
                pic=Picture();pic.type=3;pic.mime='image/jpeg';pic.data=cover_data;f.tags['metadata_block_picture']=[base64.b64encode(pic.write()).decode('ascii')]
            else:return
            f.save()
        try:atomic_audio_edit(p,change)
        except (OSError,ValueError):pass
    if cover_data:
        try:
            with p.with_suffix('.cover.jpg').open('xb') as f:f.write(cover_data)
        except FileExistsError:pass
    return True


def ttml_time(value):
    try:
        if value.endswith('ms'):return round(float(value[:-2]))
        if value.endswith('s'):return round(float(value[:-1])*1000)
        units=value.split(':')
        if len(units)==3:return round((float(units[0])*3600+float(units[1])*60+float(units[2]))*1000)
        if len(units)==2:return round((float(units[0])*60+float(units[1]))*1000)
    except (TypeError,ValueError,OverflowError):pass
    return None


def parse_lyrics(text):
    """Basic TTML clock/seconds timings plus LRC and enhanced LRC."""
    if not text.lstrip().startswith('<'):return parse_lrc(text)
    if len(text)>1_000_000 or '<!DOCTYPE' in text.upper() or '<!ENTITY' in text.upper():return []
    from xml.etree import ElementTree as ET
    try:root=ET.fromstring(text)
    except ET.ParseError:return []
    result=[]
    for p in root.iter():
        if p.tag.rsplit('}',1)[-1]!='p':continue
        start=ttml_time(p.get('begin',''));words=[]
        if start is None:continue
        line=''.join(p.itertext()).strip()
        if not line:continue
        for span in p.iter():
            if span is p or span.tag.rsplit('}',1)[-1]!='span':continue
            stamp=ttml_time(span.get('begin',''));word=''.join(span.itertext())+(span.tail or '')
            if stamp is not None and word:words.append((max(0,stamp),word))
        result.append((max(0,start),line,words))
    return sorted(result,key=lambda r:r[0])
