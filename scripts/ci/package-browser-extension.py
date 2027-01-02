#!/usr/bin/env python3
"""Pack the Chrome extension for a release: SteleKit-<version>-chrome-extension.zip.

It holds the files of `browser_extension_resources` in browser-extension/BUILD.bazel, so the zip and the copy
inside the app can't differ. manifest.json is at the top, as "Load unpacked" and the Chrome Web Store want it.
The same files always give the same bytes.

Usage: package-browser-extension.py <version> <outdir>
"""
import ast
import json
import pathlib
import sys
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[2]
EXTENSION = ROOT / "browser-extension"
TARGET = "browser_extension_resources"


def bundled_files(build_file):
    """The `resources` of TARGET. BUILD files parse as Python; anything but a plain list of strings is an error."""
    for node in ast.parse(build_file.read_text()).body:
        if isinstance(node, ast.Expr) and isinstance(node.value, ast.Call):
            args = {k.arg: k.value for k in node.value.keywords}
            if "name" in args and ast.literal_eval(args["name"]) == TARGET:
                return sorted(ast.literal_eval(args["resources"]))
    raise ValueError(f"{build_file} has no {TARGET}")


def package(version, outdir, extension=EXTENSION):
    names = bundled_files(extension / "BUILD.bazel")
    json.loads((extension / "manifest.json").read_text())  # Chrome refuses the whole folder over one comma
    outdir = pathlib.Path(outdir)
    outdir.mkdir(parents=True, exist_ok=True)
    out = outdir / f"SteleKit-{version}-chrome-extension.zip"
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as archive:
        for name in names:
            entry = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
            entry.compress_type = zipfile.ZIP_DEFLATED
            entry.external_attr = 0o644 << 16
            archive.writestr(entry, (extension / name).read_bytes())
    return out


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    print(package(sys.argv[1], sys.argv[2]))
