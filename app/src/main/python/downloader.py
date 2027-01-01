import html, json, mimetypes, os, re, threading
from concurrent.futures import ThreadPoolExecutor
from urllib.parse import unquote, urljoin, urlsplit
from yt_dlp import YoutubeDL
from yt_dlp.networking import Request
from yt_dlp.utils import sanitize_filename

CONNECTIONS = 8            # parts of one file downloaded at the same time
PART = 2 * 1024 * 1024     # size of each part
LINK = re.compile(r"https?://[^\s<>\"']+", re.I)
_lock = threading.Lock()
_cancel = threading.Event()
IDLE = "Paste a link to begin"
STATE = {"busy": False, "percent": 0, "title": "", "message": IDLE}
NEEDS_BROWSER = "NEEDS_BROWSER"
_reset_timer = None

def begin():
    with _lock:
        if STATE["busy"]:
            return False
        _cancel.clear()
        if _reset_timer:
            _reset_timer.cancel()
        STATE.update(busy=True, percent=0, title="", message="Reading link…")
        return True

def status():
    return json.dumps(STATE)

def cancel():
    _cancel.set()

def finish(message):
    """Show the result for 5 seconds, then go back to the normal screen."""
    global _reset_timer
    with _lock:
        STATE.update(busy=False, message=message)
        _reset_timer = threading.Timer(5, _reset)
        _reset_timer.daemon = True
        _reset_timer.start()

def _reset():
    with _lock:
        if not STATE["busy"]:
            STATE.update(percent=0, title="", message=IDLE)

def waiting(message):
    STATE.update(percent=0, message=message)

def find_link(text):
    """Shared text often looks like 'Watch this! https://…' - keep only the link."""
    m = LINK.search(text or "")
    if not m:
        raise ValueError("Paste a link that starts with http:// or https://")
    url = m.group(0).rstrip(".,;!)]}")
    host = (urlsplit(url).hostname or "").lower()
    if host in ("wa.me", "whatsapp.com") or host.endswith(".whatsapp.com") or host.endswith(".whatsapp.net"):
        raise ValueError("WhatsApp videos are private and have no download link. Save them from inside WhatsApp.")
    return url

def _check_cancel():
    if _cancel.is_set():
        raise Exception("Cancelled")

def _hook(d):
    _check_cancel()
    STATE["title"] = d.get("info_dict", {}).get("title", "")
    total = d.get("total_bytes") or d.get("total_bytes_estimate")
    if d["status"] == "downloading":
        if total:
            STATE.update(percent=min(100, int(d["downloaded_bytes"] * 100 / total)), message="Downloading…")
        else:
            STATE["message"] = f"Downloading… {d.get('downloaded_bytes', 0) / 1048576:.1f} MB"
    elif d["status"] == "finished":
        STATE.update(percent=100, message="Processing…")

# ---- Faster downloads: fetch several parts of one file at the same time ----
def _parallel(ydl, url, path, headers=None):
    """Return True if saved. False means the caller should download the normal way."""
    headers = {**(headers or {}), "Accept-Encoding": "identity"}

    def open_range(first, last):
        response = ydl.urlopen(Request(url, headers={**headers, "Range": f"bytes={first}-{last}"}))
        match = re.match(r"bytes (\d+)-\d+/(\d+)", response.headers.get("Content-Range") or "")
        if response.status != 206 or not match or int(match.group(1)) != first:
            response.close()
            raise OSError("The server does not send parts")
        return response, int(match.group(2))

    try:
        response, total = open_range(0, 0)
        response.close()
    except Exception:
        _check_cancel()
        return False
    if total < 2 * PART:
        return False

    part, done, lock, failed = path + ".part", [0], threading.Lock(), threading.Event()

    def fetch(first):
        position, last = first, min(first + PART, total) - 1
        for _ in range(3):  # a retry continues where the part stopped
            if failed.is_set():
                return
            try:
                response, size = open_range(position, last)
                try:
                    if size != total:
                        raise OSError("The file changed during the download")
                    with open(part, "r+b") as out:
                        out.seek(position)
                        while position <= last:
                            _check_cancel()
                            chunk = response.read(min(64 * 1024, last - position + 1))
                            if not chunk:
                                break
                            out.write(chunk)
                            position += len(chunk)
                            with lock:
                                done[0] += len(chunk)
                                STATE.update(percent=done[0] * 100 // total, message="Downloading…")
                finally:
                    response.close()
                if position > last:
                    return
            except Exception:
                if _cancel.is_set():
                    break
        failed.set()

    with open(part, "wb") as out:
        out.truncate(total)
    with ThreadPoolExecutor(CONNECTIONS) as pool:
        list(pool.map(fetch, range(0, total, PART)))
    if failed.is_set() or _cancel.is_set():
        os.remove(part)
        _check_cancel()
        STATE.update(percent=0, message="Downloading…")
        return False
    os.replace(part, path)
    return True

class FastYDL(YoutubeDL):
    """yt-dlp, but plain files (video, audio) are downloaded in parallel parts."""
    def dl(self, name, info, subtitle=False, test=False):
        if not (subtitle or test) and info.get("protocol") in ("http", "https"):
            STATE["title"] = info.get("title") or ""
            if _parallel(self, info["url"], name, info.get("http_headers")):
                return True, True
        return super().dl(name, info, subtitle, test)

# Format choice. Android can only join H.264/H.265 video with AAC audio into MP4,
# so separate streams are used only when they are that kind.
def _has_video(f):
    return f.get("vcodec") != "none" and f.get("ext") not in ("mhtml", "jpg", "png", "webp", "m4a", "mp3")

def _audio_only(f):
    return f.get("acodec") != "none" and (f.get("vcodec") == "none" or f.get("ext") in ("m4a", "mp3"))

def _can_mux(f):
    return (f.get("vcodec") or "avc").startswith(("avc", "h264", "hev", "hvc", "h265"))

def _is_aac(f):
    return (f.get("acodec") or "").startswith(("mp4a", "aac")) or (not f.get("acodec") and f.get("ext") in ("m4a", "mp4"))

def _select(kind):
    def select(ctx):
        formats = list(ctx["formats"])  # sorted from worst to best
        audio = [f for f in formats if _audio_only(f)]
        aac = [f for f in audio if _is_aac(f)]
        video = [f for f in formats if _has_video(f)]
        single = [f for f in video if f.get("acodec") != "none"]
        silent = [f for f in video if f.get("acodec") == "none"]
        if kind == "audio":
            # No separate audio: take a video, the app then keeps only its sound
            best = (aac or audio or single)
            if not best:
                raise ValueError("This link has no sound to save.")
            yield best[-1]
            return
        pair = [f for f in silent if _can_mux(f)]
        if pair and aac and (not single or formats.index(pair[-1]) > formats.index(single[-1])):
            yield pair[-1]
            yield aac[-1]
        elif single:
            yield single[-1]
        elif silent and not audio:  # a video that has no sound at all, such as a GIF
            yield silent[-1]
        elif formats and not audio:
            yield formats[-1]
        else:
            raise ValueError("No video format that this phone can save was found.")
    return select

def _options(folder, js):
    opts = {"outtmpl": os.path.join(folder, "%(title).80B [%(id).40B].neonf%(format_id).40s.%(ext)s"),
            "noplaylist": True, "playlist_items": "1", "progress_hooks": [_hook], "quiet": True,
            "noprogress": True, "no_color": True, "overwrites": True, "retries": 5,
            "restrictfilenames": False, "windowsfilenames": True,
            "concurrent_fragment_downloads": CONNECTIONS}  # for streamed (HLS, DASH) videos
    if js:
        opts["js_runtimes"] = {"quickjs": {"path": js}}
    return opts

def _media(url, kind, quality, folder, js, headers=None, title=""):
    opts = _options(folder, js)
    if headers:
        opts["http_headers"] = headers
    if title:  # a caught media link has no useful name of its own, so use the page's
        name = sanitize_filename(title)[:60].replace("%", "%%")
        opts["outtmpl"] = os.path.join(folder, name + " [%(id).40B].neonf%(format_id).40s.%(ext)s")
    opts["format"] = _select(kind)
    # "res" is the shorter side, so vertical videos (Reels, Shorts) are limited correctly
    opts["format_sort"] = ([f"res:{int(quality)}"] if kind == "video" else []) + ["vcodec:h264", "acodec:aac", "proto:https"]
    with FastYDL(opts) as ydl:
        info = ydl.extract_info(url, download=True)
    items = [e for e in info.get("entries") or [] if e] if info.get("_type") == "playlist" else [info]
    files = [d["filepath"] for e in items[:1] for d in e.get("requested_downloads") or []]
    if not files:
        raise ValueError("No downloadable video was found at this link.")
    return files

def _file_name(response, final_url):
    header = response.headers.get("Content-Disposition") or ""
    m = (re.search(r"filename\*=(?:UTF-8'')?\"?([^\";]+)", header, re.I)
         or re.search(r"filename=\"?([^\";]+)", header, re.I))
    name = unquote(m.group(1)) if m else unquote(urlsplit(final_url).path.rsplit("/", 1)[-1])
    name = sanitize_filename(name.strip()).lstrip(".") or "download"
    stem, ext = os.path.splitext(name)
    if not ext:
        mime = (response.headers.get("Content-Type") or "").split(";")[0].strip()
        ext = mimetypes.guess_extension(mime) or ".bin"
    return stem.encode()[:120].decode(errors="ignore") + ext[:12]

def _file(url, folder, js):
    """Save whatever the link points to. Web pages are handed to yt-dlp instead."""
    with YoutubeDL(_options(folder, js)) as ydl:
        response = ydl.urlopen(Request(url))
        try:
            mime = (response.headers.get("Content-Type") or "").lower()
            if not mime.startswith(("text/html", "application/xhtml", "application/vnd.apple.mpegurl",
                                    "application/x-mpegurl", "audio/mpegurl", "application/dash+xml")):
                name = _file_name(response, response.url)
                path = os.path.join(folder, name)
                total = int(response.headers.get("Content-Length") or 0)
                done = 0
                STATE["title"] = name
                # Images, PDF, ZIP, APK, MP3 and other large files: use parallel parts if allowed
                if total >= 2 * PART and not response.headers.get("Content-Encoding"):
                    response.close()
                    if _parallel(ydl, response.url, path):
                        return [path]
                    response = ydl.urlopen(Request(url))
                with open(path, "wb") as out:
                    while chunk := response.read(256 * 1024):
                        _check_cancel()
                        out.write(chunk)
                        done += len(chunk)
                        if total:
                            STATE.update(percent=min(100, done * 100 // total), message="Downloading…")
                        else:
                            STATE["message"] = f"Downloading… {done / 1048576:.1f} MB"
                if total and done < total and not response.headers.get("Content-Encoding"):
                    raise ValueError("The download stopped early. Try again.")
                return [path]
        finally:
            response.close()
    return _media(url, "video", 1080, folder, js)

def _explain(error):
    text = re.sub(r"\x1b\[[0-9;]*m", "", str(error))
    low = text.lower()
    if "cancelled" in low:
        return "Cancelled"
    if "unsupported url" in low or "no video could be found" in low or "there is no video" in low:
        return "No downloadable video was found at this link."
    if "drm" in low:
        return "This video is copy-protected (DRM) and cannot be downloaded."
    if any(w in low for w in ("log in", "login", "sign in", "private", "cookies", "empty media response")):
        return "This post is private or the site asks for a login, so it cannot be downloaded."
    return re.sub(r"^ERROR:\s*", "", text)[:300]

# ---- Web scraping, used when yt-dlp does not know the site ----
MEDIA = re.compile(r"""https?://[^\s"'<>\\]+?\.(?:m3u8|mpd|mp4|webm|m4v|mov)(?:\?[^\s"'<>\\]*)?(?=["'\s<>\\]|$)""", re.I)
TAG = re.compile(r"""<(?:video|source)\b[^>]*?\s(?:data-)?src\s*=\s*["']([^"']+)""", re.I)
META = re.compile(r"""<meta[^>]+(?:og:video(?::(?:secure_)?url)?|twitter:player:stream)["'][^>]*?content\s*=\s*["']([^"']+)""", re.I)

def _rank(urls):
    """Best first: stream lists (master ones before others), then plain files."""
    def score(url):
        path = urlsplit(url).path.lower()
        stream = path.endswith((".m3u8", ".mpd"))
        return (not stream, not (stream and "master" in path))
    return sorted(dict.fromkeys(urls), key=score)

def find_media(page, base):
    """Every video link written in a page, including ones hidden inside scripts."""
    text = page.replace("\\/", "/").replace("\\u002F", "/").replace("\\u002f", "/").replace("\\u0026", "&")
    found = [urljoin(base, html.unescape(u)) for u in META.findall(text) + TAG.findall(text)]
    found += [html.unescape(u) for u in MEDIA.findall(text)]
    return _rank(u for u in found if u.startswith(("http://", "https://")) and MEDIA.match(u))

def _try_each(candidates, kind, quality, folder, js, title):
    for url, headers in candidates[:8]:
        _check_cancel()
        for old in os.listdir(folder):
            os.remove(os.path.join(folder, old))
        try:
            return _media(url, "video" if kind == "file" else kind, quality, folder, js, headers, title)
        except Exception:
            _check_cancel()
    return None

def _scrape(url, kind, quality, folder, js):
    STATE["message"] = "Searching the page for the video…"
    try:
        with YoutubeDL(_options(folder, js)) as ydl:
            response = ydl.urlopen(Request(url))
            try:
                base = response.url
                page = response.read(5 * 1024 * 1024).decode("utf-8", "replace")
            finally:
                response.close()
    except Exception:
        _check_cancel()
        return None  # the site refused a plain request; the in-app browser may still work
    title = re.search(r"<title[^>]*>(.*?)</title>", page, re.I | re.S)
    title = html.unescape(title.group(1)).strip() if title else ""
    found = [(u, {"Referer": base}) for u in find_media(page, base)]
    return _try_each(found, kind, quality, folder, js, title)

def _may_browse(url, error):
    """Only for "video not found" cases, never for private, login or DRM ones."""
    host = (urlsplit(url).hostname or "").lower()
    if host == "instagram.com" or host.endswith(".instagram.com"):
        return False
    return any(w in str(error).lower() for w in (
        "unsupported url", "no video", "no downloadable video", "unable to extract", "http error 403"))

def run(url, kind, quality, folder, js=""):
    """Download and return file paths, one per line (video then audio when they are separate)."""
    url = find_link(url)  # its messages are already readable
    try:
        try:
            files = _file(url, folder, js) if kind == "file" else _media(url, kind, quality, folder, js)
        except Exception as e:
            _check_cancel()
            if not _may_browse(url, e):
                raise
            files = _scrape(url, kind, quality, folder, js)
            if not files:
                raise ValueError(NEEDS_BROWSER)
        _check_cancel()
        return "\n".join(files)
    except Exception as e:
        raise ValueError(_explain(e)) from None

def run_found(found, title, kind, quality, folder, js=""):
    """Download a video link that the in-app browser saw. found is JSON: [{url, headers}], newest first."""
    try:
        headers = {item["url"]: item["headers"] for item in json.loads(found)}
        STATE["message"] = "Downloading…"
        files = _try_each([(u, headers[u]) for u in _rank(headers)], kind, quality, folder, js, title)
        if not files:
            raise ValueError("The video on this page could not be saved. It may be protected.")
        return "\n".join(files)
    except Exception as e:
        raise ValueError(_explain(e)) from None
