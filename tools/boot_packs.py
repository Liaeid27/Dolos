"""Prepare an external Android resource overlay, or audit a built APK. Python 3 + FFmpeg."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import zipfile

PARTS = ("medley", "after", "down", "hold")


def digest(data):
    return hashlib.sha256(data).hexdigest()


def decode(ffmpeg, path, still):
    args = [ffmpeg, "-nostdin", "-v", "error", "-xerror", "-i", str(path)]
    if still:
        pixels = subprocess.check_output(args + ["-frames:v", "1", "-pix_fmt", "rgba", "-f", "rawvideo", "-"])
        if len(pixels) != 1280 * 720 * 4 or path.read_bytes()[16:24] != bytes.fromhex("00000500000002d0"):
            raise ValueError("expected 720p PNG")
        return digest(pixels)
    probe = subprocess.run(args + ["-map", "0:v:0", "-map", "0:a:0", "-f", "null", "-",
                                   "-progress", "pipe:1"], check=True, stdout=subprocess.PIPE, text=True)
    if not any(int(n) > 0 for n in re.findall(r"^frame=(\d+)", probe.stdout, re.M)):
        raise ValueError("empty movie")


def prepare(args):
    root, dest = args.root.resolve(), args.dest.resolve()
    if dest.exists() or Path(__file__).resolve().parents[1] in dest.parents:
        raise ValueError("choose a new destination outside the checkout")
    manifest = json.loads(args.manifest.read_text("utf-8-sig"))
    catalog = []
    files = {}
    for key, group in manifest.items():
        pack = {}
        try:
            if not re.fullmatch("[1-9][0-9]{0,8}", key) or set(group) != set(PARTS):
                raise ValueError("invalid ID or incomplete pack")
            for part in PARTS:
                name, sha = group[part]
                src = (root / name).resolve()
                still = part == "hold"
                if root not in src.parents or digest(src.read_bytes()) != sha:
                    raise ValueError("source outside root or wrong SHA-256")
                decode(args.ffmpeg, src, still)
                target = ("drawable-nodpi/" if still else "raw/") + "dolos_" + part + "_" + key
                pack[target + (".png" if still else ".mp4")] = (src, sha)
        except (ValueError, TypeError, OSError, subprocess.CalledProcessError) as err:
            print("Skipped", key, err)
            continue
        catalog.append("dolos_medley_" + key)
        files.update(pack)
    if not catalog:
        raise ValueError("no complete pack, use the standard build")
    dest.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=dest.parent) as tmp:
        base = Path(tmp) / "bundle"
        for name, (src, sha) in files.items():
            path = base / "res" / name
            path.parent.mkdir(exist_ok=True, parents=True)
            shutil.copyfile(src, path)
            if digest(path.read_bytes()) != sha:
                raise ValueError("source changed during import")
        xml = base / "res/values/dolos_packages.xml"
        xml.parent.mkdir()
        xml.write_text('<resources><string-array name="dolos_packages" translatable="false">' +
                       ''.join('<item>' + k + '</item>' for k in catalog) + '</string-array></resources>', 'utf8')
        index = {name: data[1] for name, data in files.items()}
        index["values/dolos_packages.xml"] = digest(xml.read_bytes())
        (base / "hashes.json").write_text(json.dumps(index, sort_keys=True), "utf8")
        base.rename(dest)
    print("Imported", len(catalog), "complete packs", catalog)


def audit(args):
    index = json.loads((args.bundle / "hashes.json").read_text("utf8"))
    index.pop("values/dolos_packages.xml")
    expected = {Path(k).name: v for k, v in index.items()}
    with zipfile.ZipFile(args.apk) as apk, tempfile.TemporaryDirectory() as tmp:
        media = [n for n in apk.namelist() if re.search(r"/dolos_(medley|after|down|hold)_\d+\.", n)]
        if args.public:
            if media:
                raise ValueError("private resources in public build")
            for n in apk.namelist():
                if digest(apk.read(n)) in expected.values():
                    raise ValueError("private asset in public build: " + n)
            print("Public APK clean", args.apk.name)
            return
        if not expected or len(media) != len(expected):
            raise ValueError("unexpected number of assets")
        for entry in media:
            name = Path(entry).name
            data = apk.read(entry)
            sha = expected.pop(name)
            if digest(data) == sha:
                print(name, "SHA256", sha)
            elif name.endswith(".png"):
                # AAPT may losslessly repack PNGs.
                path = Path(tmp) / name
                path.write_bytes(data)
                src = args.bundle / "res/drawable-nodpi" / name
                pixels = decode(args.ffmpeg, path, True)
                if digest(src.read_bytes()) != sha or pixels != decode(args.ffmpeg, src, True):
                    raise ValueError(name)
                print(name, "RGBA SHA256", pixels)
            else:
                raise ValueError(name)
        if expected:
            raise ValueError("missing assets")
        print("Verified", len(media), "assets")


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--ffmpeg", default="ffmpeg")
    commands = cli.add_subparsers(required=True)
    importer = commands.add_parser("prepare")
    for field in ("manifest", "root", "dest"):
        importer.add_argument(field, type=Path)
    importer.set_defaults(run=prepare)
    check = commands.add_parser("audit")
    check.add_argument("bundle", type=Path)
    check.add_argument("apk", type=Path)
    check.add_argument("--public", action="store_true")
    check.set_defaults(run=audit)
    options = cli.parse_args()
    options.run(options)
