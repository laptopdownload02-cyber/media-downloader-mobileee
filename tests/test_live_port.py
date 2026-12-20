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

if __name__=="__main__":unittest.main()
