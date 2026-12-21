import json, re, os, threading
from yt_dlp import YoutubeDL

ONE_VIDEO = re.compile(r"https?://(?:(?:www\.|m\.|music\.)?youtube\.com/(?:watch\?(?:[^\s#]*&)?v=|shorts/|live/)|youtu\.be/)[\w-]{11}(?:[?&#][^\s]*)?")
_lock = threading.Lock()
_cancel = threading.Event()
STATE = {"busy": False, "percent": 0, "title": "", "message": "Paste a link to begin"}

def begin():
    with _lock:
        if STATE["busy"]:
            return False
        _cancel.clear()
        STATE.update(busy=True, percent=0, title="", message="Reading link…")
        return True

def status():
    return json.dumps(STATE)

def cancel():
    _cancel.set()

def finish(message):
    STATE.update(busy=False, message=message)

def _hook(d):
    if _cancel.is_set():
        raise Exception("Cancelled")
    STATE["title"] = d.get("info_dict", {}).get("title", "")
    total = d.get("total_bytes") or d.get("total_bytes_estimate")
    if d["status"] == "downloading" and total:
        STATE.update(percent=int(d["downloaded_bytes"] * 100 / total), message="Downloading…")
    elif d["status"] == "finished":
        STATE.update(percent=100, message="Processing…")

def run(url, kind, quality, folder, js=""):
    """Download and return file paths, one per line (video then audio for video)."""
    if not ONE_VIDEO.fullmatch(url) or re.search(r"[?&]list=|.https?://", url):
        raise ValueError("Paste one YouTube video link. Playlists, channels and multiple links are not allowed.")
    h = f"[height<={int(quality)}]"
    name = "%(title).150B [%(id)s]" + (".f%(format_id)s" if kind == "video" else "")
    fmt = ("ba[ext=m4a]/ba/18/b" if kind == "audio" else
           f"(bv*[vcodec^=avc1]{h}/bv*[vcodec^=avc1]/18),(ba[ext=m4a]/18)")
    opts = {"outtmpl": os.path.join(folder, name + ".%(ext)s"), "format": fmt,
            "noplaylist": True, "progress_hooks": [_hook], "quiet": True, "noprogress": True,
            "overwrites": True, "retries": 5}
    if js:
        opts["js_runtimes"] = {"quickjs": {"path": js}}
    with YoutubeDL(opts) as ydl:
        info = ydl.extract_info(url, download=True)
        return "\n".join(d["filepath"] for d in info["requested_downloads"])