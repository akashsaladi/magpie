"""Build app/src/main/assets/gallerydl.zip: gallery-dl and its pure-Python
dependencies, for the Python 3.12 that ships with youtubedl-android.

Run it again to update gallery-dl:  python tools/make_gallerydl_bundle.py
"""

import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

PACKAGES = ["gallery-dl", "requests", "urllib3", "idna", "certifi", "charset-normalizer"]
OUT = Path(__file__).resolve().parent.parent / "app" / "src" / "main" / "assets" / "gallerydl.zip"


def main():
    with tempfile.TemporaryDirectory() as tmp:
        subprocess.run([sys.executable, "-m", "pip", "download", "--only-binary=:all:",
                        "--platform", "any", "--python-version", "3.12", "--implementation", "py",
                        "--no-deps", "-d", tmp, *PACKAGES], check=True)
        wheels = sorted(Path(tmp).glob("*.whl"))
        version = next(w.name.split("-")[1] for w in wheels if w.name.startswith("gallery_dl-"))
        OUT.parent.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(OUT, "w", zipfile.ZIP_DEFLATED) as out:
            out.writestr("GALLERYDL_VERSION", version)
            for wheel in wheels:
                with zipfile.ZipFile(wheel) as whl:
                    for item in whl.infolist():
                        if not item.is_dir():
                            out.writestr(item.filename, whl.read(item))
    print(f"wrote {OUT} (gallery-dl {version}, {OUT.stat().st_size // 1024} KB)")


if __name__ == "__main__":
    main()
