"""Android path adapter: app-private work paths only; no Windows discovery."""
import os
from pathlib import Path
def data_dir():
    path=Path(os.environ["MD_WORK"])
    path.mkdir(parents=True,exist_ok=True)
    return path
def find_tool(name):
    return os.environ.get("MD_FFMPEG") if name=="ffmpeg" else None
def bundled_node():
    return None
def ytdlp_command():
    return None
