"""Public TikTok room parsing, ported from the owned desktop resolver.
No browser injection, external resolver service or protection bypass.
"""
from __future__ import annotations
import json
import re
import urllib.request
from html.parser import HTMLParser
from dataclasses import dataclass, field
from urllib.parse import urlsplit, parse_qs, quote

REFERER = 'https://www.tiktok.com/'
UA = 'Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36'
MAX_BODY = 4_000_000


def room_endpoints(rid):
    if not _id(rid):
        return ()
    return (f'https://webcast.tiktok.com/webcast/room/info?aid=1988&room_id={rid}',
            f'https://www.tiktok.com/api/live/detail/?aid=1988&roomID={rid}')


def endpoint_room(url):
    try:
        p = urlsplit(url)
        if p.scheme != 'https' or not _host(p.hostname, 'tiktok.com'):
            return ''
        key = {'/webcast/room/info': 'room_id', '/api/live/detail': 'roomID'}.get(p.path.rstrip('/'))
        return _id(parse_qs(p.query).get(key, [''])[0]) if key else ''
    except ValueError:
        return ''



def handle(url):
    p = urlsplit(url)
    m = re.fullmatch(r'/@([A-Za-z0-9_.-]+)/live/?', p.path)
    if p.scheme != 'https' or p.hostname not in ('www.tiktok.com', 'tiktok.com', 'm.tiktok.com') or not m or p.username or p.password:
        raise ValueError('Expected a TikTok @account/live URL')
    return m.group(1)


def _host(host, suffix):
    return bool(host and (host == suffix or host.endswith('.' + suffix)))


def media_kind(url):
    if not isinstance(url, str) or len(url) > 16000 or re.search(r'[\x00-\x20\x7f]', url):
        return ''
    try:
        p = urlsplit(url)
        if p.scheme != 'https' or p.username or p.password or p.port not in (None, 443):
            return ''
        if not any(_host(p.hostname, d) for d in ('tiktokcdn.com', 'tiktokcdn-us.com', 'tiktokcdn-eu.com', 'tiktok.com', 'byteoversea.com', 'ibyteimg.com')):
            return ''
        if p.path.lower().endswith('.m3u8'):
            return 'HLS'
        if p.path.lower().endswith('.flv'):
            return 'FLV'
    except ValueError:
        pass
    return ''


def _dict(value):
    if isinstance(value, str) and len(value) <= MAX_BODY:
        try:
            value = json.loads(value)
        except ValueError:
            return {}
    return value if isinstance(value, dict) else {}


def _id(value):
    s = str(value or '')
    return s if re.fullmatch(r'[0-9]{5,24}', s) else ''


def _height(value):
    m = re.match(r'^(?:(\d{2,5})\s*[xX]\s*(\d{2,5})|(\d{2,5})[pP])(?:$|[\s@,;])', str(value or '').strip())
    return int(m.group(2) or m.group(3)) if m else 0


def _params_height(params):
    h = _height(params.get('resolution') or params.get('Resolution'))
    if not h:
        value = params.get('height') or params.get('Height') or params.get('video_height')
        if str(value).isdigit():
            h = int(value)
    return h if 0 < h <= 16384 else 0


@dataclass(frozen=True)
class Stream:
    url: str = field(repr=False)
    kind: str
    height: int = 0
    rank: int = 0
    user_agent: str = field(default=UA, repr=False)


@dataclass
class Room:
    account: str
    room_id: str = ''
    title: str = ''
    streams: dict = field(default_factory=dict, repr=False)
    offline: bool = False
    diagnostics: list = field(default_factory=list, repr=False)
    stream_ids: set = field(default_factory=set, repr=False)
    user_agent: str = field(default=UA, repr=False)

    def add(self, url, height=0, rank=0):
        kind = media_kind(url)
        if not kind:
            return
        item = Stream(url, kind, height, rank, self.user_agent)
        old = self.streams.get(url)
        if old is None or (height, rank) > (old.height, old.rank):
            self.streams[url] = item

    def ordered(self):
        return sorted(self.streams.values(), key=lambda s: (s.rank, s.height, s.kind == 'FLV'), reverse=True)

    def ingest(self, data):
        """Known owner/room fields only. Never harvest arbitrary page URLs."""
        pending = [data]
        count = 0
        while pending and count < 30000:
            obj = pending.pop()
            count += 1
            if isinstance(obj, list):
                pending.extend(obj[:2000]); continue
            if not isinstance(obj, dict):
                continue
            pending.extend(v for v in obj.values() if isinstance(v, (dict, list)))
            # The web hydration structure nests user and liveRoom separately.
            user = _dict(obj.get('user'))
            live_room = _dict(obj.get('liveRoom')) or _dict(obj.get('liveRoomInfo')) or _dict(obj.get('live_room'))
            if self._owner_matches(user):
                self._bind(_id(user.get('roomId') or user.get('room_id') or live_room.get('id') or live_room.get('roomId')))
                if live_room:
                    self._room(live_room, verified=True)
            if self._owner_matches(obj):
                self._bind(_id(obj.get('roomId') or obj.get('room_id')))
            self._room(obj)

    def _owner_matches(self, owner):
        return any(isinstance(owner.get(k), str) and owner[k].casefold() == self.account.casefold()
                   for k in ('uniqueId', 'unique_id', 'display_id', 'displayId'))

    def _bind(self, rid):
        if rid and rid != self.room_id:
            self.room_id = rid
            self.streams.clear()
            self.stream_ids.clear()
            self.offline = False

    def ingest_endpoint(self, data, rid):
        # Only the exact verified room's API response may supply an implicit ID.
        if not rid or rid != self.room_id or not isinstance(data, dict):
            return
        if data.get('status_code', data.get('statusCode', 0)) not in (0, '0', None):
            self.diagnostics.append('API returned nonzero status')
            return
        for key in ('data', 'LiveRoomInfo', 'liveRoomInfo'):
            obj = _dict(data.get(key))
            if not obj:
                continue
            nested = _dict(obj.get('room')) or _dict(obj.get('liveRoomInfo')) or _dict(obj.get('liveRoom')) or _dict(obj.get('live_room')) or obj
            actual = _id(nested.get('room_id') or nested.get('roomId') or nested.get('id_str') or nested.get('id'))
            if actual and actual != rid:
                self.diagnostics.append('API room mismatch')
                continue
            # An endpoint without an ID must explicitly confirm a live/ended state.
            if not actual and nested.get('status', nested.get('liveStatus')) not in (2, '2', 4, '4', 'live', 'ended', 'offline'):
                continue
            self._room(nested, verified=True)
        if self.streams:
            self.diagnostics.append('API stream metadata found')

    def observe_media(self, url):
        # A page can prefetch other creators. Never use an unbound media URL.
        if not media_kind(url):
            return
        if self.offline or not self.room_id:
            return
        p = urlsplit(url)
        ids = set(re.findall(r'(?<![0-9])[0-9]{5,24}(?![0-9])', p.path))
        q = parse_qs(p.query)
        explicit = {_id(x) for k in ('room_id', 'roomID', 'roomId') for x in q.get(k, [])}
        if self.room_id in explicit or ids.intersection(self.stream_ids | {self.room_id}):
            self.add(url)

    def _room(self, obj, verified=False):
        owner = _dict(obj.get('owner')) or _dict(obj.get('ownerInfo')) or _dict(obj.get('anchorInfo'))
        rid = _id(obj.get('room_id') or obj.get('roomId') or obj.get('id_str') or obj.get('id'))
        if owner and any(owner.get(k) for k in ('uniqueId', 'unique_id', 'display_id', 'displayId')):
            if not self._owner_matches(owner):
                return
            verified = True
        if not verified and not (rid and rid == self.room_id):
            return
        if not rid and not self.room_id:
            return
        if verified:
            self._bind(rid)
        status = obj.get('status', obj.get('liveStatus'))
        # Explicit non-live status: never use stale pull URLs. Unknown is not offline.
        if status in (4, '4', 'ended', 'offline'):
            self.offline = True
            self.streams.clear()
            return
        if status in (2, '2', 'live'):
            self.offline = False
        elif self.offline:
            return
        title = obj.get('title') or obj.get('liveRoomTitle')
        if isinstance(title, str) and title.strip():
            self.title = title.strip()[:200]
        stream = _dict(obj.get('stream_url')) or _dict(obj.get('streamUrl')) or _dict(obj.get('stream'))
        for key in ('id_str', 'id', 'stream_id', 'streamId'):
            sid = _id(stream.get(key))
            if sid:
                self.stream_ids.add(sid)
        ranks = {'sd1': 1, 'ld': 1, 'sd2': 2, 'sd': 2, 'hd1': 3, 'hd': 3, 'full_hd1': 4, 'uhd': 4, 'origin': 5, 'origion': 5}
        for key, param_key in (('hls_pull_url', 'hls_pull_url_params'), ('hlsPullUrl', 'hlsPullUrlParams'),
                               ('rtmp_pull_url', 'rtmp_pull_url_params'), ('rtmpPullUrl', 'rtmpPullUrlParams')):
            params = _dict(stream.get(param_key))
            self.add(stream.get(key), _params_height(params), rank=1)
        for key in ('liveUrl', 'live_url'):
            self.add(obj.get(key), rank=1)
        for key, param_key in (('flv_pull_url', 'flv_pull_url_params'), ('hls_pull_url_map', 'hls_pull_url_params'),
                               ('flvPullUrl', 'flvPullUrlParams'), ('hlsPullUrlMap', 'hlsPullUrlParams')):
            for quality, url in _dict(stream.get(key)).items():
                params = _dict(_dict(stream.get(param_key)).get(quality))
                self.add(url, _params_height(params), ranks.get(quality.lower(), 0))
        core = _dict(stream.get('live_core_sdk_data')) or _dict(stream.get('liveCoreSdkData'))
        # Web hydration puts pull_data inside liveRoom.streamData; webcast API
        # uses stream_url.live_core_sdk_data. Accept both on a verified room.
        for source in (core, _dict(obj.get('streamData')) or _dict(obj.get('stream_data')), _dict(obj.get('hevcStreamData')) or _dict(obj.get('hevc_stream_data'))):
            pull = _dict(source.get('pull_data')) or _dict(source.get('pullData'))
            sdk = _dict(pull.get('stream_data')) or _dict(pull.get('streamData')) or source
            options = _dict(pull.get('options'))
            advertised = {}
            qualities = options.get('qualities')
            if isinstance(qualities, list):
                for entry in qualities:
                    q = _dict(entry)
                    key = q.get('sdk_key') or q.get('sdkKey')
                    height = _params_height(q)
                    if isinstance(key, str) and height:
                        advertised[key.lower()] = height
            for quality, item in _dict(sdk.get('data')).items():
                main = _dict(_dict(item).get('main'))
                params = _dict(main.get('sdk_params')) or _dict(main.get('sdkParams'))
                h = _params_height(params) or advertised.get(quality.lower(), 0)
                for key in ('flv', 'hls'):
                    self.add(main.get(key), h, ranks.get(quality.lower(), 0))



class Hydration(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.active=False
        self.parts=[]
        self.payloads=[]
    def handle_starttag(self,tag,attrs):
        if tag=="script":
            self.active=dict(attrs).get("id") in ("SIGI_STATE","__UNIVERSAL_DATA_FOR_REHYDRATION__","__NEXT_DATA__")
            self.parts=[]
    def handle_data(self,data):
        if self.active:self.parts.append(data)
    def handle_endtag(self,tag):
        if tag=="script" and self.active:
            try:self.payloads.append(json.loads("".join(self.parts)))
            except ValueError: pass
            self.active=False
            self.parts=[]

class TikTokRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        p=urlsplit(newurl)
        if p.scheme!="https" or not _host(p.hostname,"tiktok.com") or p.username or p.password or p.port not in (None,443):
            raise ValueError("Unexpected room redirect")
        return super().redirect_request(req,fp,code,msg,headers,newurl)

def read(url, timeout=4):
    p=urlsplit(url)
    if p.scheme!="https" or not _host(p.hostname,"tiktok.com") or p.username or p.password or p.port not in (None,443):
        raise ValueError("Unexpected room domain")
    opener=urllib.request.build_opener(TikTokRedirect())
    req=urllib.request.Request(url,headers={"User-Agent":UA,"Referer":REFERER,"Accept":"application/json,text/html"})
    with opener.open(req,timeout=timeout) as response:
        raw=response.read(MAX_BODY+1)
        if len(raw)>MAX_BODY:raise ValueError("Room metadata too large")
        return raw.decode("utf-8",errors="replace")

def resolve(url):
    account=handle(url)
    room=Room(account)
    try:
        html=read(REFERER+"@"+quote(account,safe="")+"/live")
        parser=Hydration()
        parser.feed(html)
        for data in parser.payloads:room.ingest(data)
        if room.room_id and not room.offline and not room.streams:
            for endpoint in room_endpoints(room.room_id):
                try:room.ingest_endpoint(json.loads(read(endpoint)),room.room_id)
                except (OSError,ValueError):continue
                if room.streams or room.offline:break
    except (OSError,ValueError):pass
    return room
