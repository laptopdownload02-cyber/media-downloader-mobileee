import pathlib
import sys
import unittest
from unittest.mock import patch
sys.path.insert(0,str(pathlib.Path(__file__).resolve().parents[1]/"app/src/main/assets"))
from desktop_live import directlive, bridge, idn, showroom

MASTER="""#EXTM3U
#EXT-X-STREAM-INF:BANDWIDTH=1000000,RESOLUTION=1280x720,CODECS="avc1.64001f,mp4a.40.2"
720.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1920x1080,CODECS="avc1.64001f,mp4a.40.2"
1080.m3u8
"""
MEDIA="#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4.0,\nseg.ts\n"
END=MEDIA+"#EXT-X-ENDLIST\n"

def reader(url):
    return url,MASTER if url.endswith("master.m3u8") else MEDIA

class LivePortChecks(unittest.TestCase):
    def test_exact_720(self):
        self.assertEqual(directlive.select("https://example.test/master.m3u8",720,read=reader),("https://example.test/720.m3u8",720))
    def test_no_downgrade(self):
        self.assertIsNone(directlive.select("https://example.test/master.m3u8",1440,read=reader))
    def test_best(self):
        self.assertEqual(directlive.select("https://example.test/master.m3u8",read=reader)[1],1080)
    def test_encrypted_rejected(self):
        self.assertIsNone(directlive.select("https://example.test/media.m3u8",read=lambda u:(u,MEDIA+'#EXT-X-KEY:METHOD=AES-128,URI="key"')))
    def test_end_and_unknown(self):
        self.assertEqual(directlive.playlist_state("https://example.test/a.m3u8",read=lambda u:(u,END)),"ended")
        self.assertEqual(directlive.playlist_state("https://example.test/a.m3u8",read=lambda u:(u,"bad")),"unknown")
    def test_domain_binding(self):
        self.assertEqual(bridge.classify("https://www.idn.app/live/a"),"IDN")
        self.assertEqual(bridge.classify("https://idn.app.evil.test/a"),"")
    def test_resolve_exact(self):
        with patch.object(bridge,"fetch",lambda url,ref,timeout=4:reader(url)):
            out=bridge.resolve("https://example.test/master.m3u8",720)
            self.assertEqual(out["state"],"live");self.assertEqual(out["height"],720)
            self.assertEqual(out["heights"],[1080,720])
            self.assertEqual(bridge.resolve("https://example.test/master.m3u8",2160)["state"],"unknown")


class TikTokPublicChecks(unittest.TestCase):
    def room(self):
        from desktop_live import tiktok_public as tt
        room=tt.Room("example")
        room.ingest({"room":{"id":"1234567890123","owner":{"uniqueId":"example"},"status":2,"stream_url":{"flv_pull_url":{"hd":"https://live.tiktokcdn.com/a.flv","sd":"https://live.tiktokcdn.com/b.flv"},"flv_pull_url_params":{"hd":{"height":720},"sd":{"height":480}}}}})
        return room
    def test_room_verified(self):
        self.assertEqual(self.room().room_id,"1234567890123")
        self.assertEqual({s.height for s in self.room().ordered()},{480,720})
    def test_different_owner_rejected(self):
        from desktop_live import tiktok_public as tt
        room=tt.Room("other")
        room.ingest({"room":{"id":"1234567890123","owner":{"uniqueId":"example"},"status":2,"stream_url":{"flv_pull_url":{"hd":"https://live.tiktokcdn.com/a.flv"}}}})
        self.assertFalse(room.streams);self.assertFalse(room.room_id)
    def test_exact_flv(self):
        with patch("desktop_live.tiktok_public.resolve",return_value=self.room()):
            u="https://www.tiktok.com/@example/live"
            out=bridge.resolve(u,480)
            self.assertEqual(out["height"],480)
            self.assertTrue(out["url"].endswith("b.flv"))
            self.assertEqual(out["heights"],[720,480])
            self.assertEqual(bridge.resolve(u,1080)["state"],"unknown")
    def test_hydration_parser(self):
        from desktop_live import tiktok_public as tt
        h=tt.Hydration()
        h.feed('<script id="SIGI_STATE" type="application/json">{"user":{"uniqueId":"example"}}</script>')
        self.assertEqual(h.payloads,[{"user":{"uniqueId":"example"}}])

class ChatChecks(unittest.TestCase):
    def test_start_bound_and_dedupe(self):
        from desktop_live.chat import Timeline
        t=Timeline(100)
        rows=[{"id":"old","create_at":98,"name":"X","comment":"Old"},
              {"id":"new","create_at":101,"name":"Y","comment":"Hello"},
              {"id":"gift","create_at":101,"type":"gift","comment":"Gift"}]
        events=t.events(rows,102,2000)
        self.assertEqual(events,[{"at_ms":1000,"author":"Y","text":"Hello"}])
        self.assertEqual(t.events(rows,105,5000),[])
    def test_unknown_initial_time(self):
        from desktop_live.chat import Timeline
        t=Timeline(100)
        self.assertEqual(t.events([{"id":"old","comment":"Unknown"}],101,1000),[])
        self.assertEqual(t.events([{"id":"new","comment":"New"}],105,5000)[0]["at_ms"],5000)

if __name__=="__main__":unittest.main()
