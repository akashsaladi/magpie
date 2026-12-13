<div align="center">

<img src="android/art/icon-rounded.png" width="120" alt="Magpie icon: a glass letter M whose centre is a download arrow">

# Magpie

**A one-word command (`mag`, or `magpie`) and an Android app that save a video, the photos in a post, or any file from a link**

[![Python](https://img.shields.io/badge/Python-3.10%2B-3776AB?logo=python&logoColor=white)](https://www.python.org/)
[![yt-dlp](https://img.shields.io/badge/yt--dlp-2026.12-red)](https://github.com/yt-dlp/yt-dlp)
[![gallery-dl](https://img.shields.io/badge/gallery--dl-1.32-blue)](https://github.com/mikf/gallery-dl)
[![FFmpeg](https://img.shields.io/badge/FFmpeg-needed%20for%20merging-007808?logo=ffmpeg&logoColor=white)](https://ffmpeg.org/)
[![Android APK](https://img.shields.io/github/v/release/akashsaladi/magpie?label=Android%20APK&logo=android&logoColor=white&color=3DDC84)](https://github.com/akashsaladi/magpie/releases/latest)

[Overview](#overview) •
[How it works](#how-it-works) •
[Quick start](#quick-start) •
[Usage](#usage) •
[Android app](#android-app) •
[Troubleshooting](#troubleshooting)

</div>

---

## Table of contents

- [Overview](#overview)
- [How it works](#how-it-works)
- [Quick start](#quick-start)
- [Usage](#usage)
- [Android app](#android-app)
- [Project structure](#project-structure)
- [Output files](#output-files)
- [Troubleshooting](#troubleshooting)
- [Team](#team)
- [Acknowledgements](#acknowledgements)
- [License](#license)

---

## Overview

Copy a link, type `mag`, and the video, photos or file land in your Downloads folder. It works for posts on YouTube, X, Instagram, Reddit, Pinterest and the other sites yt-dlp or gallery-dl support, and for plain file links like `.zip`, `.pdf`, `.exe` or images.

What's in it:

- **`magpie.py`**: the downloader. It checks whether a link is a plain file or a web page. Files are saved directly, pages go to yt-dlp, and if yt-dlp finds no video, gallery-dl looks for photos.
- **`magpie.cmd`** and **`mag.cmd`**: small Windows launchers, so you can type `magpie` or the shorter `mag` in any terminal.
- **`android/`**: the same downloader as a phone app, with a Material 3 and liquid-glass design. Share a link to it from any app.

The name comes from the magpie, a bird known for picking up shiny things and carrying them home.

> **Bottom line:** it is a thin wrapper around yt-dlp, gallery-dl and a direct downloader, so it can only get what those can reach. DRM streaming services (Netflix, Prime, Hotstar) won't download. Login-only posts need your browser cookies, passed with `-c`.

For personal use only. Respect each site's terms and the creator's copyright.

---

## How it works

```mermaid
flowchart LR
    A["Link<br/>(argument, file or clipboard)"] --> B{"Open the link.<br/>Is it a web page?"}
    B -- "No: plain file" --> C["Stream it to disk<br/>with a progress bar"]
    B -- "Yes, or blocked" --> D["yt-dlp finds the video<br/>FFmpeg merges video + audio"]
    D -- "No video found" --> F["gallery-dl saves<br/>the post's photos"]
    C --> E["Saved in Downloads"]
    D --> E
    F --> E
```

1. **Collect links:** from the command line, from a text file (`-f`), or from your clipboard if you gave none.
2. **Check the link:** it opens the link and reads the `Content-Type` header. A web page or a stream playlist goes to yt-dlp. Anything else is treated as a file.
3. **Plain files** are saved under the name the server gives (or the name in the URL). If a file with that name already exists, it adds ` (1)`, ` (2)` and so on instead of overwriting.
4. **Videos** are downloaded at the best resolution available. At the same resolution it prefers H.264 MP4, which plays on almost anything. FFmpeg joins the video and audio into one `.mp4`.
5. **Photos:** when yt-dlp finds no video (a photo-only post on X, for example), gallery-dl downloads the full-size images instead. With `-i` it skips yt-dlp and uses gallery-dl straight away, which gets every photo and video in a mixed post.

---

## Quick start

### Prerequisites

- Python 3.10 or newer
- FFmpeg on your PATH (needed to merge video + audio and to make mp3s)
- Optional: Node.js or Deno. YouTube needs a JavaScript runtime to list every format, and `mag` uses whichever one it finds.

### 1. Clone the repository

```bash
git clone https://github.com/akashsaladi/magpie.git
cd magpie
```

### 2. Install dependencies

Windows:

```powershell
python -m pip install -r requirements.txt
winget install Gyan.FFmpeg
```

macOS / Linux:

```bash
python3 -m pip install -r requirements.txt
brew install ffmpeg        # macOS
sudo apt install ffmpeg    # Ubuntu / Debian
```

### 3. Make `mag` a command

Windows: run this inside the `magpie` folder to add it to your user PATH, then open a new terminal.

```powershell
$dir = (Get-Location).Path
$raw = (Get-Item HKCU:\Environment).GetValue('Path', $null, 'DoNotExpandEnvironmentNames')
Set-ItemProperty HKCU:\Environment Path ($raw.TrimEnd(';') + ';' + $dir) -Type ExpandString
```

macOS / Linux: add an alias to `~/.bashrc` or `~/.zshrc`.

```bash
alias mag='python3 /path/to/magpie/magpie.py'
```

### 4. Run

```powershell
mag "https://x.com/someone/status/123"
```

The file is saved in your Downloads folder and its full path is printed at the end.

---

## Usage

| Command | What it does |
|---|---|
| `mag` | Downloads the link(s) you just copied |
| `mag "URL"` | Downloads one link (put it in quotes, since `&` in a link breaks PowerShell and cmd) |
| `mag "URL1" "URL2"` | Downloads several links one after another |
| `mag -i "URL"` | Every photo and video in a post, through gallery-dl (good for mixed posts and galleries) |
| `mag -a "URL"` | Audio only, saved as mp3 (192 kbps) |
| `mag -q 720 "URL"` | Video at most 720p (any height works: 480, 1080, 2160) |
| `mag -o D:\Movies "URL"` | Saves into another folder |
| `mag -f links.txt` | Downloads every link found in a text file |
| `mag -p "PLAYLIST_URL"` | Downloads a whole playlist (without `-p` you get only the one video) |
| `mag -c firefox "URL"` | Uses your browser's login cookies (`firefox`, `chrome`, `edge`, `brave`) |
| `mag --open "URL"` | Opens the folder when finished |
| `mag --update` | Updates yt-dlp and gallery-dl. Run this first when a site suddenly stops working |
| `mag -h` | Shows all options |

**Changing the default folder:** set the `MAGPIE_DIR` environment variable, for example:

```powershell
[Environment]::SetEnvironmentVariable('MAGPIE_DIR', 'D:\Downloads', 'User')
```

---

## Android app

The `android/` folder is Magpie for phones (Android 10 and newer). It makes the same decisions as the desktop tool: plain file links download directly, pages go to yt-dlp, and gallery-dl takes over when a post has no video.

**Download:** get the APK from the [latest release](https://github.com/akashsaladi/magpie/releases/latest). Most phones need `Magpie-<version>-arm64-v8a.apk`. Open it on your phone and allow installs from your browser or file manager when Android asks.

**Ways to send it a link**

- Share a link from any app (X, Instagram, YouTube, a browser) and pick **Download with Magpie**. With "Start when shared" on, it starts straight away.
- Select a link in any text and pick **Download with Magpie** from the menu.
- Copy a link and open the app; it offers the copied link.

**Features**

| Screen | What you can do |
|---|---|
| Home | Paste a link; choose Auto, Video, Audio (MP3 with cover art) or Photos; pick a quality (Best, 4K, 1080p, 720p, 480p); watch live progress; cancel, retry, open or share |
| Library | Everything you downloaded, with thumbnails, search, filters (videos, audio, photos, files), open, share, copy source link, delete |
| Settings | System, light or dark theme; colours from your wallpaper; liquid glass on or off; default mode and quality; 1 to 3 downloads at once; whole playlists; English subtitles; skip YouTube sponsor segments; update yt-dlp inside the app; clear temp files |

Downloads keep going in the background with a progress notification. Files land where other apps can see them: videos in `Movies/Magpie`, photos in `Pictures/Magpie`, audio in `Music/Magpie`, everything else in `Download/Magpie`.

**Design and memory.** The cards and the floating tab bar are liquid glass: they blur and bend the colours behind them, with a light edge highlight ([Kyant's backdrop library](https://github.com/Kyant0/AndroidLiquidGlass)). Refraction needs Android 13; Android 12 gets blur only, and older phones get plain cards. Python and FFmpeg run as separate processes only while a download is running, so the app itself stays small: about 29 MB of RAM when idle on the test emulator.

### Build the APK

You need Android Studio (or the Android SDK with platform 36) and its bundled JDK.

```powershell
cd android
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat assembleRelease
```

The APKs are in `android/app/build/outputs/apk/release/`:

| APK | For |
|---|---|
| `app-arm64-v8a-release.apk` | Almost every modern phone. Use this one |
| `app-armeabi-v7a-release.apk` | Older 32-bit phones |
| `app-x86_64-release.apk` | The Android emulator on a PC |

Each is about 50 to 60 MB, because it carries its own Python, yt-dlp, FFmpeg and gallery-dl. The release build is signed with your local debug key, which is fine for installing on your own phone but not for the Play Store.

To update the bundled gallery-dl, run `python tools/make_gallerydl_bundle.py` inside `android/` and rebuild. yt-dlp updates itself from **Settings → Update yt-dlp**.

---

## Project structure

```
magpie/
├── README.md          ← you are here
├── requirements.txt   ← yt-dlp (with its optional extras) and gallery-dl
├── magpie.py          ← the downloader
├── magpie.cmd         ← Windows launcher so "magpie" works in any terminal
├── mag.cmd            ← the same launcher under a shorter name
└── android/           ← the phone app
    ├── art/                             ← the logo and the 512 px icon
    ├── tools/make_gallerydl_bundle.py   ← packs gallery-dl for the app's Python
    ├── tools/make_icons.py              ← cuts the logo into launcher, themed and notification icons
    └── app/src/main/
        ├── assets/gallerydl.zip         ← gallery-dl and its pure-Python dependencies
        └── java/com/akashsaladi/magpie/
            ├── engine/        ← link checks, yt-dlp, gallery-dl, saving to the phone
            ├── service/       ← background downloads and notifications
            ├── data/          ← tasks, history and settings
            └── ui/            ← screens, theme and the liquid-glass pieces
```

---

## Output files

| File | What it contains |
|---|---|
| `Downloads\<title> [<id>].mp4` | A downloaded video. Long titles are cut to about 90 characters. The id keeps names apart, and a video you already have is skipped |
| `Downloads\<title> [<id>].mp3` | Audio from `mag -a` |
| `Downloads\<post id>_<n>.jpg` | Photos saved by gallery-dl, numbered in post order (the name pattern can differ by site). A photo you already have is skipped |
| `Downloads\<file name>` | A plain file, under the server's name. Repeats get ` (1)`, ` (2)` |
| `*.part` | A file still downloading. Removed automatically if a download fails |

---

## Troubleshooting

| Problem | Fix |
|---|---|
| `'mag' is not recognized` | Open a new terminal after adding the folder to PATH, or run `python magpie.py "URL"` inside the folder |
| `Unsupported URL` and `gallery-dl found no images either` | Neither tool knows the site, or the post is text only. Look for a direct file link instead |
| A post with both a video and photos only gave the video | Run it again with `mag -i "URL"` |
| A site worked yesterday but fails today | `mag --update` |
| Private, age-restricted or login-only post | `mag -c firefox "URL"`. Firefox works best. On Windows, newer Chrome and Edge encrypt cookies in a way yt-dlp often can't read, so `-c chrome` may fail even when Chrome is closed |
| Video has no sound | Check that `ffmpeg -version` works. Some posts simply have no audio track |
| `The token '&' is not allowed` | Put the link in quotes, or copy it and just type `mag` |
| Android: "App not installed" | Use the `arm64-v8a` APK. If an older Magpie build signed on another computer is installed, uninstall it first |
| Android: the first download sits on "Starting engine" | The first download unpacks Python and FFmpeg inside the app. That happens once and can take a little while on slower phones |
| Android: a site stopped working | Settings → Update yt-dlp |

---

## Team

| Name | Role | GitHub |
|---|---|---|
| **Harsha Siva Akash Saladi** | Author | [@akashsaladi](https://github.com/akashsaladi) |

---

## Acknowledgements

- [yt-dlp](https://github.com/yt-dlp/yt-dlp), which handles every video site
- [gallery-dl](https://github.com/mikf/gallery-dl), for photo posts and galleries
- [FFmpeg](https://ffmpeg.org/), for merging and converting
- [youtubedl-android](https://github.com/JunkFood02/youtubedl-android), which packs Python, yt-dlp and FFmpeg for Android
- [Kyant's AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass), for the glass effects

---

## License

No license chosen yet. This is a personal tool.
