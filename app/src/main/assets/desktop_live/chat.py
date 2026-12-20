"""Read-only SHOWROOM comment capture. Optional, local only, estimated timeline."""
import math
import json
import time
import sys
from urllib.parse import urlparse
from . import showroom

def normalize(row):
    if not isinstance(row, dict):
        return None
    if row.get('gift_id') or str(row.get('type', '')).lower() in ('gift', 'gifting', 'sticker'):
        return None
    text = row.get('comment')
    if not isinstance(text, str) or not text.strip():
        return None
    try:
        stamp = float(row.get('create_at') or row.get('created_at') or 0)
        if stamp > 1e12:
            stamp /= 1000
        if not math.isfinite(stamp) or stamp < 0:
            stamp = 0
    except (ValueError, TypeError):
        stamp = 0
    author = str(row.get('name') or 'Viewer')[:160]
    text = text[:4000]
    identity = str(row.get('comment_id') or row.get('id') or '')
    key = ('id', identity) if identity else ('row', str(row.get('user_id') or author), stamp, text)
    return key, stamp, author, text


class ShowroomSource:
    def __init__(self, url, cookie_file=None):
        p = urlparse(url)
        if p.scheme not in ('http', 'https') or not (p.hostname == 'showroom-live.com' or (p.hostname or '').endswith('.showroom-live.com')):
            raise ValueError('Not a SHOWROOM room')
        self.url = url
        self.base = 'https://www.showroom-live.com'
        self.opener = showroom._opener(cookie_file)
        self.room = None

    def poll(self):
        if self.room is None:
            self.room, _ = showroom.find_room_id(self.opener, self.base, self.url, showroom.room_key(self.url), 6)
            if not self.room:
                raise RuntimeError('Room not found')
        result = showroom._get(self.opener, f'{self.base}/api/live/comment_log?room_id={self.room}', self.url, 6)
        if not isinstance(result, dict) or not isinstance(result.get('comment_log'), list):
            raise RuntimeError('Chat endpoint unavailable')
        return result['comment_log']



class Timeline:
    def __init__(self,start):
        self.start=start
        self.seen=set()
        self.initialized=False
    def events(self,rows,now,elapsed):
        result=[]
        for key,stamp,author,text in sorted((v for r in rows if (v:=normalize(r)) is not None),key=lambda v:v[1]):
            if key in self.seen:continue
            if len(self.seen)>=20000:break
            self.seen.add(key)
            if (stamp and stamp<self.start) or (not self.initialized and not stamp):continue
            result.append({"at_ms":max(0,int(elapsed-max(0,now-stamp)*1000 if stamp else elapsed)),"author":author,"text":text})
        self.initialized=True
        return result

def capture(url,output):
    p=urlparse(url)
    if p.scheme!="https" or p.hostname not in ("www.showroom-live.com","showroom-live.com") or p.username or p.password:
        raise ValueError("Not a public SHOWROOM room")
    source=ShowroomSource(url)
    start=time.time()
    anchor=time.monotonic()
    timeline=Timeline(start)
    size=0
    failures=0
    with open(output,"x",encoding="utf-8") as stream:
        while size<2_000_000 and len(timeline.seen)<20000 and failures<8:
            try:
                rows=source.poll()
                now=time.time()
                for row in timeline.events(rows,now,(time.monotonic()-anchor)*1000):
                    line=json.dumps(row,ensure_ascii=False)+"\n"
                    size+=len(line.encode("utf-8"))
                    if size>=2_000_000:return
                    stream.write(line)
                stream.flush()
                failures=0
            except (OSError,RuntimeError,ValueError):failures+=1
            time.sleep(5)

if __name__=="__main__":
    try:capture(sys.argv[1],sys.argv[2])
    except (KeyboardInterrupt,OSError,ValueError):pass
