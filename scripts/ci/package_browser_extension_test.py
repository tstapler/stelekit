#!/usr/bin/env python3
"""Run: python3 scripts/ci/package_browser_extension_test.py"""
import importlib.util
import json
import os
import pathlib
import re
import tempfile
import unittest
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("package_ext", os.path.join(HERE, "package-browser-extension.py"))
pe = importlib.util.module_from_spec(spec)
spec.loader.exec_module(pe)

WORKFLOW = pathlib.Path(HERE, "../../.github/workflows/release.yml")


class PackageBrowserExtensionTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.temp = pathlib.Path(temp.name)

    def test_zipHoldsTheBundledFiles_withTheManifestAtTheTop(self):
        out = pe.package("v1.2.3", self.temp)
        self.assertEqual(out.name, "SteleKit-v1.2.3-chrome-extension.zip")
        with zipfile.ZipFile(out) as z:
            self.assertEqual(z.namelist(), pe.bundled_files(pe.EXTENSION / "BUILD.bazel"))
            self.assertIn("manifest.json", z.namelist())
            for name in z.namelist():
                self.assertEqual(z.read(name), (pe.EXTENSION / name).read_bytes(), name)

    def test_everyFileThatTheExtensionNamesIsInTheZip(self):
        with zipfile.ZipFile(pe.package("v1.2.3", self.temp)) as z:
            names = set(z.namelist())
            manifest = json.loads(z.read("manifest.json"))
            wanted = {manifest["background"]["service_worker"], *manifest["icons"].values()}
            for name in names:
                folder = pathlib.PurePosixPath(name).parent
                text = z.read(name).decode() if name.endswith((".js", ".html")) else ""
                if name.endswith(".js"):
                    found = re.findall(r"""(?:from|import)\s*\(?\s*["'](\.[^"']+)["']""", text)
                else:
                    found = [f for f in re.findall(r'(?:src|href)="([^"#]+)"', text) if "://" not in f]
                wanted |= {os.path.normpath(folder / f) for f in found}
        self.assertEqual(wanted - names, set())
        self.assertGreater(len([w for w in wanted if w.endswith(".js")]), 2, "the search for imports finds nothing")

    def test_sameFilesGiveTheSameBytes(self):
        first = pe.package("v1", self.temp / "a").read_bytes()
        self.assertEqual(first, pe.package("v1", self.temp / "b").read_bytes())

    def test_missingFileAndUnknownListAreErrors(self):
        (self.temp / "manifest.json").write_text("{}")
        build = self.temp / "BUILD.bazel"
        build.write_text('java_library(name = "browser_extension_resources", resources = ["gone.js"])')
        with self.assertRaises(FileNotFoundError):
            pe.package("v1", self.temp / "out", self.temp)
        build.write_text('java_library(name = "other", resources = [])')
        with self.assertRaises(ValueError):
            pe.package("v1", self.temp / "out", self.temp)
        build.write_text('java_library(name = "browser_extension_resources", resources = glob(["**"]))')
        with self.assertRaises(ValueError):
            pe.package("v1", self.temp / "out", self.temp)

    def test_releaseAttachesTheZip_listsIt_andCountsIt(self):
        workflow = WORKFLOW.read_text()
        self.assertIn("scripts/ci/package-browser-extension.py", workflow)
        self.assertEqual(workflow.count("-chrome-extension.zip"), 2, "one row in each download table")
        rows = workflow.count("SteleKit-${VER}-", 0, workflow.index("### Linux Installation"))
        self.assertIn(f"EXPECTED={rows} ", workflow)


if __name__ == "__main__":
    unittest.main()
