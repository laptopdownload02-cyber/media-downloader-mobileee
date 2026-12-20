import os
import pathlib
import subprocess
import sys
import tempfile
import time
import unittest

RUNNER = pathlib.Path(__file__).resolve().parents[1] / "app/src/main/assets/supervise.py"


class SupervisorChecks(unittest.TestCase):
    def launch(self, marker, code):
        return subprocess.Popen([sys.executable, str(RUNNER), str(marker), sys.executable, "-u", "-c", code],
                                stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    def test_forward_output_and_exit(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = self.launch(pathlib.Path(tmp) / "cancel", "print('actual output'); raise SystemExit(7)")
            out, _ = p.communicate(timeout=10)
            self.assertEqual(p.returncode, 7)
            self.assertIn(b"actual output", out)
    def test_cancel_before_spawn(self):
        with tempfile.TemporaryDirectory() as tmp:
            marker = pathlib.Path(tmp) / "cancel"; marker.touch()
            p = self.launch(marker, "print('must not start')")
            out, _ = p.communicate(timeout=10)
            self.assertEqual(p.returncode, 130)
            self.assertNotIn(b"must not start", out)
    def test_cancel_process_group(self):
        with tempfile.TemporaryDirectory() as tmp:
            marker = pathlib.Path(tmp) / "cancel"
            p = self.launch(marker, "import subprocess,sys,time,signal; "
                   "signal.signal(signal.SIGINT,signal.SIG_IGN); "
                   "c=subprocess.Popen([sys.executable,'-c','import time; time.sleep(60)']); "
                   "print(c.pid,flush=True); time.sleep(60)")
            child_pid = int(p.stdout.readline().strip())
            marker.touch()
            out, _ = p.communicate(timeout=12)
            self.assertEqual(p.returncode, 130)
            # A killed but unreaped child can temporarily be a zombie, not active.
            try:
                status = pathlib.Path(f"/proc/{child_pid}/stat").read_text().split(") ",1)[1].split(" ")[0]
                self.assertEqual(status, "Z")
            except FileNotFoundError:
                pass
    def test_normal_success(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = self.launch(pathlib.Path(tmp) / "cancel", "print('ok')")
            out, _ = p.communicate(timeout=10)
            self.assertEqual(p.returncode, 0)
            self.assertIn(b"ok", out)

if __name__ == "__main__": unittest.main()
