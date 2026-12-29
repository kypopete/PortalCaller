#!/usr/bin/env python3
"""Packs every game and the built apps into dist/, with the catalog.json that Portal Hub reads.

    python3 tools/build_catalog.py --base https://github.com/.../releases/download/build-12/ \
        --app hub=path/to/hub.apk
"""
import argparse
import hashlib
import json
import re
import shutil
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
FIXED_DATE = (2020, 1, 1, 0, 0, 0)  # The same files always give the same zip, so only real changes update.
MAX_GAME_BYTES = 60 * 1024 * 1024


def sha256(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def pack(folder, target):
    skip = {"game.json", "art.png"}
    files = sorted(p for p in folder.rglob("*") if p.is_file() and p.name[0] != "." and str(p.relative_to(folder)) not in skip)
    with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED) as z:
        for path in files:
            info = zipfile.ZipInfo(path.relative_to(folder).as_posix(), FIXED_DATE)
            info.compress_type = zipfile.ZIP_DEFLATED
            z.writestr(info, path.read_bytes())


def art(folder, item, dist):
    source = folder / "art.png"
    if source.exists():
        name = f"{item['id']}-art.png"
        shutil.copy(source, dist / name)
        item.update(art=name, artSha256=sha256(source))


def game(folder, dist):
    about = json.loads((folder / "game.json").read_text(encoding="utf-8"))
    if not re.fullmatch(r"[a-z0-9][a-z0-9-]{0,40}", folder.name):
        sys.exit(f"games/{folder.name}: use lower-case letters, numbers and dashes for the folder name")
    if not (folder / "index.html").exists():
        sys.exit(f"games/{folder.name}: needs an index.html")
    target = dist / f"{folder.name}.zip"
    pack(folder, target)
    if target.stat().st_size > MAX_GAME_BYTES:
        sys.exit(f"games/{folder.name}: over 60 MB, which every Portal would download")
    item = {"id": folder.name, "type": "game", "title": about["title"], "tagline": about["tagline"],
            "colour": about["colour"], "file": target.name, "sha256": sha256(target)}
    art(folder, item, dist)
    return item


def app(name, apk, dist):
    folder = ROOT / name
    about = json.loads((folder / "app.json").read_text(encoding="utf-8"))
    # Gradle writes this beside each APK it builds.
    version = json.loads((Path(apk).parent / "output-metadata.json").read_text(encoding="utf-8"))["elements"][0]
    target = dist / f"{about['id']}.apk"
    shutil.copy(apk, target)
    item = {**about, "file": target.name, "sha256": sha256(target),
            "versionCode": version["versionCode"], "versionName": version["versionName"]}
    art(folder, item, dist)
    return item


def main():
    args = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    args.add_argument("--base", required=True)
    args.add_argument("--app", action="append", default=[], metavar="FOLDER=APK")
    args.add_argument("--dist", default=str(ROOT / "dist"))
    args = args.parse_args()

    dist = Path(args.dist)
    shutil.rmtree(dist, ignore_errors=True)
    dist.mkdir(parents=True)
    items = [app(*entry.split("=", 1), dist) for entry in args.app]
    items += [game(p.parent, dist) for p in sorted((ROOT / "games").glob("*/game.json"))]
    (dist / "catalog.json").write_text(json.dumps({"schema": 1, "base": args.base, "items": items}, indent=2), encoding="utf-8")
    print(f"{len(items)} items in {dist}")


if __name__ == "__main__":
    main()
