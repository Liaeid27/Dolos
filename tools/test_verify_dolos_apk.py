"""Regression examples for the packaged web entry-point release guard."""
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from zipfile import ZipFile

from verify_dolos_apk import inspect, PAGES, ROOT


def fixture(apk_path, omit_id=None, script="", omit_asset=None):
    files = {}
    for page, (ids, refs) in PAGES.items():
        html = "".join(f'<div id="{name}"></div>' for name in sorted(ids - {omit_id}))
        for name in sorted(refs):
            if name.endswith(".js"):
                html += f'<script src="{name}"></script>'
            else:
                html += f'<link rel="stylesheet" href="{name}">'
            files[name] = script if name == "catalog.js" else ""
        files[page] = html
    with ZipFile(apk_path, "w") as archive:
        for name, value in files.items():
            if name != omit_asset:
                archive.writestr(ROOT + "/" + name, value)


class VerifyAPKTest(unittest.TestCase):
    def setUp(self):
        self.temp = TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.apk = Path(self.temp.name) / "dolos-test.apk"

    def test_consistent_payload(self):
        fixture(self.apk, script='$("#games").onclick = controls;')
        self.assertEqual(inspect(self.apk), [])

    def test_351_stale_tv_html_and_new_js(self):
        fixture(self.apk, script='$("#quick").onclick = controls;\n$("#actionsKey").onclick = quickActions;\n')
        self.assertEqual(inspect(self.apk), [
            "index.html: catalog.js binds #actionsKey, but HTML omits it",
            "index.html: catalog.js binds #quick, but HTML omits it",
        ])

    def test_guarded_optional_bindings_do_not_require_id(self):
        fixture(self.apk, script='const quick = $("#quick"); if (quick) quick.onclick = controls;')
        self.assertEqual(inspect(self.apk), [])

    def test_missing_linked_asset(self):
        fixture(self.apk, omit_asset="manage.js")
        self.assertEqual(inspect(self.apk), ["index.html: linked asset manage.js missing from APK"])

    def test_missing_essential_shelf(self):
        fixture(self.apk, omit_id="rail")
        self.assertEqual(inspect(self.apk), ["index.html: required #rail missing"])


if __name__ == "__main__":
    unittest.main()
