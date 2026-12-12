#!/usr/bin/env python3
"""Check the actual merged Android APK, not app/src/main or a browser fixture."""
import argparse
from collections import Counter
from html.parser import HTMLParser
from pathlib import Path
import posixpath
import re
from urllib.parse import urlsplit
from zipfile import BadZipFile, ZipFile


ROOT = "assets/catalog"
PAGES = {
    "index.html": (
        {"games", "shop", "settings", "profile", "search", "rail", "launch",
         "center", "dock", "gameOptions", "wifiStatus", "btStatus"},
        {"catalog.css", "catalog.js", "store-media.js", "manage.js", "tv-keyboard.js"},
    ),
    "studio.html": (set(), {"studio.css", "studio.js", "tv-keyboard.js"}),
}
# This is a conservative static check for literal event bindings, not a JS parser.
# It caught the exported TV HTML/JS mismatch that took down Build 351.
BINDING = re.compile(
    r"""(?m)^\s*\$\(\s*["']#([a-zA-Z][\w-]*)["']\s*\)\s*\.\s*(?:on\w+\s*=|addEventListener\s*\()"""
)


class Page(HTMLParser):
    def __init__(self):
        super().__init__()
        self.ids = Counter()
        self.references = set()
        self.scripts = set()

    def handle_starttag(self, tag, attrs):
        values = dict(attrs)
        if values.get("id"):
            self.ids[values["id"]] += 1
        if tag in {"script", "link"}:
            raw = values.get("src" if tag == "script" else "href")
            if raw:
                parsed = urlsplit(raw)
                if not parsed.scheme and not parsed.netloc and parsed.path:
                    relative = posixpath.normpath(parsed.path.lstrip("/"))
                    self.references.add(relative)
                    if tag == "script":
                        self.scripts.add(relative)


def inspect(path):
    errors = []
    with ZipFile(path) as apk:
        entries = Counter(apk.namelist())
        for file in entries:
            if file.startswith(ROOT + "/") and entries[file] > 1:
                errors.append(f"{file}: duplicate ZIP member")
        for name, (mandatory_ids, mandatory_refs) in PAGES.items():
            file = ROOT + "/" + name
            if not entries[file]:
                errors.append(f"{file}: missing")
                continue
            doc = Page()
            doc.feed(apk.read(file).decode("utf-8-sig"))
            doc.close()
            for id_, count in sorted(doc.ids.items()):
                if count > 1:
                    errors.append(f"{name}: duplicate #{id_}")
            for id_ in sorted(mandatory_ids - doc.ids.keys()):
                errors.append(f"{name}: required #{id_} missing")
            for ref in sorted(mandatory_refs - doc.references):
                errors.append(f"{name}: does not load {ref}")
            for ref in sorted(doc.references):
                if ref.startswith("../") or not entries[ROOT + "/" + ref]:
                    errors.append(f"{name}: linked asset {ref} missing from APK")
            # catalog.js is the bootstrap shared by the separate TV/Remote
            # entry pages. Later/dynamic scripts still need behavioral testing.
            if "catalog.js" in doc.scripts and entries[ROOT + "/catalog.js"]:
                script = apk.read(ROOT + "/catalog.js").decode("utf-8-sig")
                for id_ in sorted(set(BINDING.findall(script)) - doc.ids.keys()):
                    errors.append(f"{name}: catalog.js binds #{id_}, but HTML omits it")
    return errors


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", nargs="+", type=Path)
    failures = 0
    for path in parser.parse_args().apk:
        try:
            errors = inspect(path)
        except (OSError, ValueError, BadZipFile) as exc:
            errors = [str(exc)]
        if errors:
            failures += 1
            for error in errors:
                print(f"FAIL {path}: {error}")
        else:
            print(f"PASS {path}: packaged TV/Remote web entry points and bindings")
    return bool(failures)


if __name__ == "__main__":
    raise SystemExit(main())
