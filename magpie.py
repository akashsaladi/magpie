#!/usr/bin/env python3
"""Magpie: download a video, image post or any file from a link into your Downloads folder.

Video pages (YouTube, X, Instagram, Reddit and many more) go through yt-dlp.
If yt-dlp finds no video, gallery-dl tries to save the post's images.
Plain file links (zip, pdf, exe, mp4, images...) are downloaded directly.
"""

import argparse
import importlib
import mimetypes
import os
import re
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from email.message import Message
from pathlib import Path

UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
      "(KHTML, like Gecko) Chrome/131.0 Safari/537.36")
PAGE_TYPES = ("text/html", "application/xhtml+xml")
STREAM_TYPES = ("mpegurl", "dash+xml")  # stream playlists, yt-dlp handles these
DEFAULT_DIR = Path(os.environ.get("MAGPIE_DIR") or Path.home() / "Downloads")
PACKAGES = {"yt_dlp": "yt-dlp[default]", "gallery_dl": "gallery-dl"}

EXAMPLES = """examples:
  mag                         download the link you just copied
  mag "https://x.com/..."     download a post's video, or its images if it has no video
  mag -i "URL"                every image and video in a post (gallery-dl only)
  mag -a "URL"                audio only, saved as mp3
  mag -q 720 "URL"            video, at most 720p
  mag -o D:\\Movies "URL"      save into another folder
  mag -f links.txt            download every link in a text file
  mag -c firefox "URL"        use your Firefox login (private or age-restricted posts)
  mag --update                update yt-dlp and gallery-dl when a site stops working
"""


class NoVideo(Exception):
    """yt-dlp could not get a video from the link."""


def ensure(module):
    try:
        return importlib.import_module(module)
    except ImportError:
        print(f"{PACKAGES[module]} is missing for this Python, installing it...")
        subprocess.run([sys.executable, "-m", "pip", "install", "-U", PACKAGES[module]], check=True)
        importlib.invalidate_caches()
        return importlib.import_module(module)


def find_links(text):
    return re.findall(r"https?://[^\s\"'<>]+", text)


def clipboard_text():
    if os.name == "nt":
        cmd = ["powershell", "-NoProfile", "-Command", "Get-Clipboard"]
    elif sys.platform == "darwin":
        cmd = ["pbpaste"]
    else:
        cmd = ["xclip", "-o", "-selection", "clipboard"]
    try:
        return subprocess.run(cmd, capture_output=True, text=True, timeout=10).stdout
    except (OSError, subprocess.SubprocessError):
        return ""


def probe(url):
    """Open the link. Return the response if it is a plain file, else None."""
    resp = None
    # some sites block a browser user agent coming from a script, so try plain too
    for headers in ({"User-Agent": UA}, {}):
        try:
            resp = urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=20)
            break
        except urllib.error.HTTPError as e:
            if e.code not in (401, 403, 406, 429):
                return None
        except (urllib.error.URLError, OSError, ValueError):
            return None  # let yt-dlp try, it reports errors better
    if resp is None:
        return None
    ctype = resp.headers.get_content_type()
    if ctype in PAGE_TYPES or any(t in ctype for t in STREAM_TYPES):
        resp.close()
        return None
    return resp


def file_name(resp):
    msg = Message()
    msg["content-disposition"] = resp.headers.get("Content-Disposition", "")
    name = msg.get_filename()
    if not name:
        name = urllib.parse.unquote(Path(urllib.parse.urlparse(resp.geturl()).path).name)
    name = re.sub(r'[<>:"/\\|?*\x00-\x1f]', "_", name or "").strip(" .") or "download"
    stem, ext = os.path.splitext(name)
    if not ext:
        ext = mimetypes.guess_extension(resp.headers.get_content_type()) or ""
    return stem[:150] + ext


def unique_path(folder, name):
    path = folder / name
    n = 1
    while path.exists():
        path = folder / f"{Path(name).stem} ({n}){Path(name).suffix}"
        n += 1
    return path


def size(n):
    for unit in ("B", "KB", "MB"):
        if n < 1024:
            return f"{n:.0f} B" if unit == "B" else f"{n:.1f} {unit}"
        n /= 1024
    return f"{n:.2f} GB"


def show_progress(done, total, secs):
    speed = size(done / secs if secs > 0 else 0) + "/s"
    if total:
        line = f"  {done * 100 / total:5.1f}%  {size(done)} / {size(total)}  {speed}"
    else:
        line = f"  {size(done)}  {speed}"
    print("\r" + line.ljust(55), end="", flush=True)


def download_file(resp, folder):
    path = unique_path(folder, file_name(resp))
    part = path.with_name(path.name + ".part")
    total = int(resp.headers.get("Content-Length") or 0)
    done, start, last = 0, time.time(), 0.0
    print(f"  File: {path.name}")
    try:
        with resp, open(part, "wb") as f:
            while chunk := resp.read(1 << 16):
                f.write(chunk)
                done += len(chunk)
                if time.time() - last > 0.3:
                    show_progress(done, total, time.time() - start)
                    last = time.time()
        show_progress(done, total, time.time() - start)
        print()
        if total and done < total:
            raise OSError(f"connection dropped at {done} of {total} bytes")
    except BaseException:
        print()
        part.unlink(missing_ok=True)
        raise
    part.replace(path)
    return path


def saved_paths(info):
    if not info:
        return []
    if info.get("entries") is not None:  # playlist
        return [p for entry in info["entries"] for p in saved_paths(entry)]
    return [d["filepath"] for d in info.get("requested_downloads", []) if d.get("filepath")]


def download_media(url, folder, args):
    yt_dlp = ensure("yt_dlp")

    class YDL(yt_dlp.YoutubeDL):
        # hold the error back: gallery-dl may still get images from this link
        error = None

        def report_error(self, message, *a, **kw):
            self.error = message
            self.trouble(None, *a, **kw)

    opts = {
        "paths": {"home": str(folder)},
        "outtmpl": "%(title).90B [%(id)s].%(ext)s",
        "windowsfilenames": True,
        "noplaylist": not args.playlist,
    }
    # YouTube needs a JavaScript runtime for all formats; deno is the default, node also works
    runtimes = {name: {"path": None} for name in ("deno", "node") if shutil.which(name)}
    if runtimes:
        opts["js_runtimes"] = runtimes
    if args.audio:
        opts["format"] = "ba/b"
        opts["postprocessors"] = [{"key": "FFmpegExtractAudio",
                                   "preferredcodec": "mp3", "preferredquality": "192"}]
    else:
        # best resolution; at equal resolution prefer h264 mp4 so it plays everywhere
        opts["format"] = "bv*+ba/b"
        opts["format_sort"] = [f"res:{args.quality}" if args.quality else "res",
                               "vcodec:h264", "ext:mp4:m4a"]
        opts["merge_output_format"] = "mp4"
    if args.cookies:
        opts["cookiesfrombrowser"] = (args.cookies,)
    with YDL(opts) as ydl:
        try:
            info = ydl.extract_info(url, download=True)
        except yt_dlp.utils.DownloadError as e:
            raise NoVideo(ydl.error or str(e)) from None
    return [fix_extension(Path(p), url) for p in saved_paths(info)]


def download_images(url, folder, args):
    """Save every image (and video) in a post with gallery-dl. Returns the saved paths."""
    ensure("gallery_dl")
    cmd = [sys.executable, "-m", "gallery_dl", "-D", str(folder)]
    if args.cookies:
        cmd += ["--cookies-from-browser", args.cookies]
    cmd.append(url)
    env = dict(os.environ, PYTHONIOENCODING="utf-8")
    saved = []
    # gallery-dl prints one path per file; "# path" means it was already there
    with subprocess.Popen(cmd, stdout=subprocess.PIPE, text=True, encoding="utf-8",
                          errors="replace", env=env) as proc:
        for line in proc.stdout:
            line = line.strip()
            if not line:
                continue
            old = line.startswith("# ")
            path = Path(line[2:] if old else line)
            print(f"  {'Already have' if old else 'Got'}: {path.name}")
            saved.append(path)
    if not saved:
        raise RuntimeError("gallery-dl found no images either")
    return saved


def fix_extension(path, url):
    """yt-dlp names plain files it can't identify '.unknown_video'; use the link's extension."""
    if path.suffix != ".unknown_video" or not path.exists():
        return path
    ext = Path(urllib.parse.urlparse(url).path).suffix or ".bin"
    target = unique_path(path.parent, path.stem + ext)
    path.rename(target)
    return target


def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(errors="replace")  # odd characters in titles

    p = argparse.ArgumentParser(
        prog="mag", epilog=EXAMPLES, formatter_class=argparse.RawDescriptionHelpFormatter,
        description="Magpie: download a video, the photos in a post, or any file from a link. Type mag or magpie.")
    p.add_argument("urls", nargs="*", help="links to download (leave out to use the copied link)")
    p.add_argument("-i", "--images", action="store_true", help="save every image and video in a post, using gallery-dl")
    p.add_argument("-a", "--audio", action="store_true", help="save audio only, as mp3")
    p.add_argument("-q", "--quality", type=int, metavar="HEIGHT", help="max video height, e.g. 720 or 1080")
    p.add_argument("-o", "--out", type=Path, default=DEFAULT_DIR, help=f"folder to save into (default: {DEFAULT_DIR})")
    p.add_argument("-f", "--file", type=Path, help="text file with links, one per line")
    p.add_argument("-p", "--playlist", action="store_true", help="download a whole playlist, not just one video")
    p.add_argument("-c", "--cookies", metavar="BROWSER", help="use logins from a browser: firefox, chrome, edge, brave")
    p.add_argument("--open", action="store_true", help="open the folder when done")
    p.add_argument("--update", action="store_true", help="update yt-dlp and gallery-dl to the newest versions")
    args = p.parse_args()

    if args.update:
        return subprocess.run([sys.executable, "-m", "pip", "install", "-U", *PACKAGES.values()]).returncode

    urls = list(args.urls)
    if args.file:
        urls += find_links(args.file.read_text(encoding="utf-8", errors="ignore"))
    elif not urls:
        urls = find_links(clipboard_text())
        if urls:
            print("Using the link you copied.")
    if not urls:
        print("No link given, and there is no link on the clipboard.\nTry: mag \"https://...\"  (or mag -h for help)")
        return 1

    args.out.mkdir(parents=True, exist_ok=True)
    saved, failed = [], []
    for i, url in enumerate(urls, 1):
        print(f"\n[{i}/{len(urls)}] {url}")
        try:
            resp = None if args.audio or args.images else probe(url)
            if resp:
                saved.append(download_file(resp, args.out))
            elif args.images:
                saved += download_images(url, args.out, args)
            else:
                try:
                    saved += download_media(url, args.out, args)
                except NoVideo as no_video:
                    if args.audio:
                        raise
                    print("  No video here, looking for images...")
                    try:
                        saved += download_images(url, args.out, args)
                    except Exception as e:
                        raise RuntimeError(f"{no_video}\n  {e}") from None
        except KeyboardInterrupt:
            print("\nStopped.")
            return 130
        except Exception as e:
            print(f"  Failed: {e}")
            failed.append(url)

    print()
    for path in saved:
        print(f"Saved: {path}")
    if failed:
        print(f"\n{len(failed)} link(s) failed:")
        for url in failed:
            print(f"  {url}")
    if args.open and saved and os.name == "nt":
        os.startfile(args.out)
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
