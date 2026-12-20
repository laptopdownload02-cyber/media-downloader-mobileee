"""App-owned subprocess supervisor. No shell, no network, no credentials in logs."""
import os
import selectors
import signal
import subprocess
import sys
import time

STOPPED = 130


def run(cancel_path, argv):
    if not argv:
        return 2
    if os.path.exists(cancel_path):
        return STOPPED
    parent_pid = os.getppid()
    stopped = False
    deadline = None
    stop_phase = 0

    def interrupted(_signal, _frame):
        nonlocal stopped
        stopped = True

    signal.signal(signal.SIGINT, interrupted)
    signal.signal(signal.SIGTERM, interrupted)
    child = subprocess.Popen(argv, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                             stderr=subprocess.STDOUT, start_new_session=True)
    pgid = child.pid  # Popen created a separate session with the child as group leader.
    sel = selectors.DefaultSelector()
    sel.register(child.stdout, selectors.EVENT_READ)

    def group_signal(sig):
        try:
            os.killpg(pgid, sig)
        except ProcessLookupError:
            pass

    pipe_open = True
    exit_seen = None
    try:
        while True:
            now = time.monotonic()
            if os.getppid() != parent_pid or os.path.exists(cancel_path):
                stopped = True
            # SIGINT gives yt-dlp/FFmpeg a chance to finish the current output.
            if stopped and stop_phase == 0:
                group_signal(signal.SIGINT)
                stop_phase, deadline = 1, now + 4
            elif stopped and stop_phase == 1 and now >= deadline:
                group_signal(signal.SIGTERM)
                stop_phase, deadline = 2, now + 2
            elif stopped and stop_phase == 2 and now >= deadline:
                group_signal(signal.SIGKILL)
                stop_phase = 3

            if pipe_open:
                for key, _ in sel.select(0.15):
                    data = os.read(key.fileobj.fileno(), 65536)
                    if data:
                        try:
                            sys.stdout.buffer.write(data)
                            sys.stdout.buffer.flush()
                        except BrokenPipeError:
                            stopped = True
                    else:
                        sel.unregister(key.fileobj)
                        pipe_open = False
            else:
                time.sleep(0.10)

            status = child.poll()
            if status is not None:
                if exit_seen is None:
                    exit_seen = now
                if not pipe_open:
                    break
                # A descendant retaining stdout must not strand the task indefinitely.
                if now - exit_seen > 2:
                    group_signal(signal.SIGKILL)
                    break
    finally:
        group_signal(signal.SIGKILL)
        try:
            child.wait(timeout=2)
        except subprocess.TimeoutExpired:
            group_signal(signal.SIGKILL)
            child.wait()
        sel.close()
        child.stdout.close()
    return STOPPED if stopped else max(0, child.returncode or 0) if child.returncode >= 0 else 1


if __name__ == "__main__":
    if len(sys.argv) < 3:
        raise SystemExit(2)
    raise SystemExit(run(sys.argv[1], sys.argv[2:]))
