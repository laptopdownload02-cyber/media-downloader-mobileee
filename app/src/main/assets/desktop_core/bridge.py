"""Use the PC command and analyzer policy through an Android-native runtime.
Only bounded app-private inputs; no third-party fallback or browser cookie mining.
"""
from __future__ import annotations
import json
import os
import sys
import tempfile
import subprocess
from pathlib import Path
from urllib.parse import urlsplit
from . import commands, formats, cookies, music
from .settings import Settings

LAYER={"ANONYMOUS":"none","COOKIES":"file","NATIVE_RECOVERY":"yt_resume","ALTERNATE_NATIVE":"yt_alternate"}
KINDS={"VIDEO":"video","AUDIO":"audio","LIVE":"live"}
NAMING={"title_id":"Judul [ID]","title":"Judul","date":"Tanggal - Judul","quality":"Judul [Kualitas]","account_title":"Akun - Judul","title_account":"Judul - Akun","date_account_title":"Tanggal - Akun - Judul"}
AUDIO={"m4a":"M4A (tanpa konversi)","mp3":"MP3"}
LANG={"default":"Bawaan","id":"Indonesia","en":"Inggris","ja":"Jepang"}
SUB_LANG={"id_en":"Indonesia + Inggris","id":"Indonesia","en":"Inggris","ja_en":"Jepang + Inggris","all":"Semua bahasa"}
SPEED={"unlimited":"Tanpa batas","500k":"500 KB/s","1m":"1 MB/s","2m":"2 MB/s","5m":"5 MB/s","10m":"10 MB/s"}

def valid_url(url):
    if not isinstance(url,str) or len(url)>16000 or any(ord(c)<=32 for c in url):
        raise ValueError("Invalid URL")
    p=urlsplit(url)
    if p.scheme!="https" or not p.hostname or p.username or p.password or p.port not in (None,443):
        raise ValueError("HTTPS public URL required")
    return url

def session(cfg):
    work=Path(cfg["work"]).resolve()
    work.mkdir(parents=True,exist_ok=True)
    os.environ["MD_WORK"]=str(work)
    st=Settings(work/"desktop-options.json")
    # No arbitrary persisted settings are trusted by this adapter.
    st.data.update({"dest_dir":str(work),"browser_cookies":"Tidak dipakai",
        "aria2":False,"sponsorblock":False,"fragments":1,"music_studio":False,
        "platform_folders":False,"live_wait":"Tidak menunggu","live_from_start":False})
    for key in st.data:
        if key.startswith("ext_"):st.data[key]=False
    opt=cfg.get("options") or {}
    st.data.update({
        "audio_format":AUDIO.get(opt.get("audioFormat"),AUDIO["m4a"]),
        "audio_lang":LANG.get(opt.get("audioLanguage"),LANG["default"]),
        "subtitles":bool(opt.get("subtitles")),
        "embed_subs":bool(opt.get("embedSubtitles")),
        "sub_auto":bool(opt.get("automaticSubtitles")),
        "sub_lang":SUB_LANG.get(opt.get("subtitleLanguage"),SUB_LANG["id_en"]),
        "embed_meta":bool(opt.get("metadata")),
        "speed_limit":SPEED.get(opt.get("speedLimit"),SPEED["unlimited"]),
        "fragments":max(1,min(4,int(opt.get("fragments",1)))),
        "naming":NAMING.get(opt.get("naming"),NAMING["title_id"]),
        "compat_best":bool(opt.get("compatibleBest")),
        "live_from_start":bool(opt.get("liveFromStart")),
    })
    # This snapshot is private and read-only for the subprocess. Never query Android browsers.
    cookie=cfg.get("cookie","")
    def authorized(task,settings,mode="auto"):
        return ["--cookies",cookie] if cookie and mode in ("auto","file") else []
    commands._auth=authorized
    return st

def build_download(cfg):
    original=valid_url(cfg["url"])
    url=valid_url(cfg.get("inputUrl") or original)
    kind=KINDS[cfg["kind"]]
    h=int(cfg.get("height",0))
    if h<0 or h>4320:raise ValueError("Invalid resolution")
    st=session(cfg)
    task=commands.make_task(original,kind,st,{"quality":f"{h}p" if h else "Terbaik","quality_origin":"explicit" if h else "default"})
    task.dest=str(Path(cfg["work"]).resolve())
    opt=cfg.get("options") or {}
    if kind=="audio" and opt.get("musicStudio"):
        fmt=str(opt.get("musicFormat","M4A"))
        if fmt not in music.FORMATS:raise ValueError("Unsupported music format")
        task.opts.update(music_studio=True,music_format=fmt,music_cover=bool(opt.get("musicCover")),embed_meta=True)
    auth=LAYER[cfg["layer"]]
    if auth in commands.YOUTUBE_RECOVERY_LAYERS and task.site!="youtube":
        auth="file" if cfg.get("cookie") else "none"
    recovery_auth="file" if cfg.get("cookie") else "none"
    args=commands.ytdlp_args(task,st,url=url,auth=auth,recovery_auth=recovery_auth,no_wait=True)
    # The PC selects audio-only streams. Android also accepts a direct muxed
    # source and explicitly extracts its audio rather than saving video as music.
    if kind=="audio":
        idx=args.index("-f")+1
        args[idx]+="/b"
        if "-x" not in args:
            args[-1:-1]=["-x","--audio-format","m4a"]
    if kind=="video" and not cfg.get("requiresAudio",True):
        selector=args.index("-f")+1
        cap=f"[height={h}]" if h else ""
        args[selector]+=f"/bv{cap}"

    # Desktop's live policy can fall back to a lower height. A selected Android
    # rendition is never silently downgraded; direct selected FLV/HLS may lack
    # format height metadata, but Java validates the actual saved video.
    if kind=="live" and h:
        i=args.index("-f")+1
        args[i]=f"b[height={h}]/bv*[height={h}]+ba"
    if cfg.get("directExact") and kind=="live":
        args[args.index("-f")+1]="b/bv*+ba"
    if cfg.get("referer"):
        args[-1:-1]=["--referer",valid_url(cfg["referer"])]
    # Android must not read implicit yt-dlp configuration. Accept only explicit
    # network URL, avoid argument injection, keep the desktop output template.
    args[-1:]=["--",args[-1]]
    return args

def runtime_args(cfg):
    return [cfg.get("python") or sys.executable,cfg["yt"],"--ignore-config","--no-cache-dir","--no-color",
            "--ffmpeg-location",cfg["ffmpeg"],"--js-runtimes","quickjs:"+cfg["quickjs"]]

def preview(cfg):
    url=valid_url(cfg["url"])
    session(cfg)
    args=runtime_args(cfg)+["--dump-single-json","--skip-download","--no-playlist",
          "--no-warnings","--ignore-no-formats-error","--socket-timeout","10","--retries","1","--extractor-retries","1"]
    if cfg.get("cookie"):args+=["--cookies",cfg["cookie"]]
    args+=["--",commands.ytdlp_url(url)]
    # Stdout is private, and neither signed URLs nor raw extractor JSON reach UI logs.
    with tempfile.TemporaryFile() as out:
        try:
            result=subprocess.run(args,stdout=out,stderr=None,timeout=45)
        except subprocess.TimeoutExpired:
            print("MD_ERROR|timeout",flush=True);return 2
        if out.tell()>12*1024*1024:
            print("MD_ERROR|metadata_size",flush=True);return 2
        out.seek(0)
        try:info=json.load(out)
        except (ValueError,UnicodeError):return result.returncode or 2
    if result.returncode or not isinstance(info,dict):return result.returncode or 2
    if info.get("_type")=="playlist" and not info.get("formats"):return 2
    parsed=formats.parse(info)
    if not parsed.get("title") and not parsed.get("options"):return 2
    fmts=info.get("formats") or [info]
    parsed["audio"]=any(f.get("acodec") not in (None,"none","") for f in fmts if isinstance(f,dict))
    # Some generic direct MP4 sources don't declare codecs/heights before reading.
    # 'Best available' is offered, and MediaExtractor validates the actual file.
    parsed["direct"]=bool(info.get("direct") or info.get("extractor")=="generic")
    parsed["video"]=bool(parsed["options"] or any(f.get("vcodec") not in (None,"none","") for f in fmts if isinstance(f,dict)) or parsed["direct"])
    print(json.dumps(parsed,ensure_ascii=False,separators=(",",":")),flush=True)
    return 0

def music_search(cfg):
    args=runtime_args(cfg)+music.search_args(str(cfg.get("query","")))
    # PC search_args ends in -- then target. Attach explicit imported cookies only on retry.
    if cfg.get("cookie"):args[-2:-2]=["--cookies",cfg["cookie"]]
    with tempfile.TemporaryFile() as out:
        try:result=subprocess.run(args,stdout=out,stderr=None,timeout=45)
        except subprocess.TimeoutExpired:print("MD_ERROR|timeout");return 2
        if out.tell()>12*1024*1024:return 2
        out.seek(0)
        try:data=json.load(out)
        except (ValueError,UnicodeError):return result.returncode or 2
    if result.returncode:return result.returncode
    print(json.dumps(music.search_results(data),ensure_ascii=False,separators=(",",":")),flush=True)
    return 0

def music_lyrics(cfg):
    tags={key:cfg.get(key,"") for key in ("title","artist","album","duration")}
    try:synced,_plain=music.lookup_lyrics(tags)
    except (OSError,ValueError):return 2
    print(json.dumps({"synced":synced if music.valid_timed_lyrics(synced,tags["duration"]) else ""},ensure_ascii=False),flush=True)
    return 0

def main():
    operation, path=sys.argv[1:3]
    with open(path,encoding="utf-8") as f:cfg=json.load(f)
    if operation=="preview":return preview(cfg)
    if operation=="music_search":return music_search(cfg)
    if operation=="music_lyrics":return music_lyrics(cfg)
    if operation=="download":
        args=build_download(cfg)
        # Replace the bridge with yt-dlp in the same supervised process group.
        os.execv(cfg.get("python") or sys.executable,runtime_args(cfg)+args)
    if operation=="plan":
        print(json.dumps(build_download(cfg),ensure_ascii=False));return 0
    raise ValueError("Unknown operation")

if __name__=="__main__":
    try:raise SystemExit(main())
    except (OSError,ValueError,KeyError,TypeError) as e:
        print("MD_ERROR|desktop_policy_"+type(e).__name__,flush=True)
        raise SystemExit(2)
