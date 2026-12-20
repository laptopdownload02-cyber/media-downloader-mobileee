"""Contract checks for the exact PC v8.44.66 portable policy."""
import hashlib
import json
import pathlib
import sys
import tempfile
import unittest
sys.path.insert(0,str(pathlib.Path(__file__).resolve().parents[1]/"app/src/main/assets"))
from desktop_core import bridge, commands, formats, music

class DesktopParityTests(unittest.TestCase):
    def config(self,work,**extras):
        return dict({"url":"https://www.youtube.com/watch?v=AbCdEf12345","kind":"VIDEO","height":1080,
                "work":work,"layer":"ANONYMOUS"},**extras)
    def test_copied_desktop_files_are_exact(self):
        root=pathlib.Path(bridge.__file__).parent
        provenance=json.loads((root/"PROVENANCE.json").read_text())
        for name,sha in provenance["unchanged_source_sha256"].items():
            self.assertEqual(hashlib.sha256((root/name).read_bytes()).hexdigest(),sha,name)
    def test_exact_selector_and_pc_template(self):
        with tempfile.TemporaryDirectory() as work:
            a=bridge.build_download(self.config(work))
            self.assertEqual(a[a.index("-f")+1],"bv*[height=1080]+ba/bv*[height=1080]+ba/b[height=1080]")
            self.assertEqual(a[a.index("-o")+1],commands.NAMING["Judul [ID]"])
            self.assertNotIn("--cookies",a)
            self.assertEqual(a[-2],"--")
    def test_exact_recovery_and_cookie_order(self):
        with tempfile.TemporaryDirectory() as work:
            cfg=self.config(work)
            cfg.update(layer="NATIVE_RECOVERY",cookie=work+"/auth.txt")
            a=bridge.build_download(cfg)
            self.assertIn("--force-ipv4",a)
            self.assertIn("--cookies",a)
            self.assertIn("height=1080",a[a.index("-f")+1])
            self.assertFalse(any("ytmp3" in v for v in a))
            self.assertIn("--abort-on-unavailable-fragments",a)
    def test_options(self):
        with tempfile.TemporaryDirectory() as work:
            a=bridge.build_download(self.config(work,options={"subtitles":True,"embedSubtitles":True,"automaticSubtitles":True,
              "subtitleLanguage":"ja_en","speedLimit":"2m","naming":"account_title","fragments":2}))
            self.assertIn("--write-subs",a);self.assertIn("--embed-subs",a);self.assertIn("--write-auto-subs",a)
            self.assertEqual(a[a.index("--sub-langs")+1],"ja.*,en.*,-live_chat")
            self.assertEqual(a[a.index("--limit-rate")+1],"2M")
            self.assertEqual(a[a.index("-o")+1],commands.NAMING["Akun - Judul"])
    def test_audio_conversion_and_silent_video(self):
        with tempfile.TemporaryDirectory() as work:
            cfg=self.config(work);cfg.update(kind="AUDIO",height=0,options={"audioFormat":"mp3"})
            a=bridge.build_download(cfg);self.assertEqual(a[a.index("--audio-format")+1],"mp3")
            cfg["options"]={};a=bridge.build_download(cfg);self.assertIn("-x",a);self.assertEqual(a[a.index("--audio-format")+1],"m4a")
            cfg.update(kind="VIDEO",height=720,requiresAudio=False)
            a=bridge.build_download(cfg);self.assertTrue(a[a.index("-f")+1].endswith("/bv[height=720]"))
    def test_live_exact_and_direct(self):
        with tempfile.TemporaryDirectory() as work:
            cfg=self.config(work);cfg.update(kind="LIVE",height=720)
            a=bridge.build_download(cfg);self.assertEqual(a[a.index("-f")+1],"b[height=720]/bv*[height=720]+ba")
            cfg["directExact"]=True
            a=bridge.build_download(cfg);self.assertEqual(a[a.index("-f")+1],"b/bv*+ba")
    def test_pc_metadata_format_parser(self):
        result=formats.parse({"title":"Sample","duration":3,"uploader":"Account","formats":[
            {"height":720,"vcodec":"avc1","acodec":"none","fps":30,"filesize":1000},
            {"vcodec":"none","acodec":"mp4a","filesize":200},
            {"height":1080,"vcodec":"vp9","acodec":"none","fps":60,"filesize":2000}]})
        self.assertEqual([o["h"] for o in result["options"]],[1080,720])
        self.assertEqual(result["options"][0]["size"],2200)
        self.assertEqual(result["options"][0]["label"],"1080p60")
    def test_pc_music_contract(self):
        self.assertEqual(music.search_args("Example artist")[-1],"ytsearch20:Example artist")
        self.assertEqual(music.active_line([1000,2000],1500,500),1)
        self.assertEqual(music.parse_lrc("[00:01.50]A")[0][0],1500)
    def test_pc_music_download_contract(self):
        with tempfile.TemporaryDirectory() as work:
            cfg=self.config(work);cfg.update(kind="AUDIO",height=0,options={"musicStudio":True,"musicFormat":"FLAC","musicCover":True})
            a=bridge.build_download(cfg)
            self.assertEqual(a[a.index("--audio-format")+1],"flac")
            self.assertIn("--write-thumbnail",a);self.assertIn("--embed-metadata",a)
            self.assertIn("--embed-thumbnail",a)
    def test_input_rejection(self):
        with self.assertRaises(ValueError):bridge.valid_url("https://example.org:8080/")
        with self.assertRaises(ValueError):bridge.valid_url("https://credential@example.org/")

if __name__=="__main__":unittest.main()
