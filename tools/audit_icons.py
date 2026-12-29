"""Check packaged icon integrity. Only changed/new icons require network access."""
import hashlib
import io
import json
import re
from pathlib import Path
from urllib.parse import urlsplit
from urllib.request import urlopen, Request
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main/assets"
BASELINE = ROOT / "tools/icon-baseline.json"
SOURCES = ROOT / "tools/ui-preview/icon-sources.json"
RETIRED = {"zzz1601", "zzz14160", "zzz54024"}
PREFIXES = (
    "https://raw.githubusercontent.com/Mar-7th/StarRailRes/master/icon/",
    "https://raw.githubusercontent.com/frzyc/genshin-optimizer/master/libs/zzz/assets/src/gen/",
    "https://patchwiki.biligame.com/images/zzz/",
    "https://upload-os-bbs.mihoyo.com/game_record/genshin/",
)


def require(test, message):
    if not test:
        raise ValueError(message)


def allowed(url):
    parts = urlsplit(url)
    return (url.startswith(PREFIXES) and not parts.query and not parts.fragment
            and ".." not in parts.path and re.fullmatch(r"/[a-zA-Z0-9_./-]+[.](?:png|webp)", parts.path))


def transparent_image(data, key):
    with Image.open(io.BytesIO(data)) as image:
        require(image.format in {"PNG", "WEBP"} and max(image.size) <= 2048
                and not getattr(image, "is_animated", False), key + ": unexpected image")
        rgba = image.convert("RGBA")
    require(rgba.getchannel("A").getextrema() == (0, 255), key + ": missing transparent background")
    return rgba


def verify_change(key, url, local):
    # Validate the original and all pixels. No cropping, compositing, or screenshot input.
    require(allowed(url), key + ": expected a direct HTTPS image from an approved repository")
    with urlopen(Request(url), timeout=15) as response:
        require(response.geturl() == url, key + ": redirects are not permitted")
        data = response.read(8 * 1024 * 1024 + 1)
    require(len(data) <= 8 * 1024 * 1024, key + ": original too large")
    original = transparent_image(data, key)
    require(original.size == local.size and original.tobytes() == local.tobytes(),
            key + ": pixels differ from source, use the complete lossless icon")


def values(tree):
    if isinstance(tree, dict):
        for item in tree.values():
            yield from values(item)
    else:
        yield tree


def main():
    baseline = json.loads(BASELINE.read_text(encoding="utf-8"))
    sources = json.loads(SOURCES.read_text(encoding="utf-8"))
    icons = set()
    for path in sorted((ASSETS / "icons").iterdir()):
        key = path.stem
        require(path.suffix == ".webp" and key not in RETIRED and key not in icons,
                "Unsupported, duplicate or retired icon: " + path.name)
        icons.add(key)
        data = path.read_bytes()
        image = transparent_image(data, key)
        digest, origin = baseline.get(key, (None, ""))
        url = sources.get(key, "")
        if hashlib.sha256(data).hexdigest() != digest:
            verify_change(key, url, image)
        elif origin.startswith("https://") or url:
            require(allowed(url) and url == origin, key + ": invalid source")
    require(not (set(sources) - icons), "Unresolved sources")
    require(not (set(baseline) - icons), "Missing bundled assets")
    mapping = json.loads((ASSETS / "icon-map.json").read_text(encoding="utf-8"))
    require(not (set(values(mapping)) - icons), "Dangling icon references")
    print(f"Verified {len(icons)} transparent icons, {len(sources)} direct source URLs")


if __name__ == "__main__":
    main()
