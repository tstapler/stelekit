"""Exposes the `profgen` shipped in the Android SDK's command-line tools; it is on no Maven repository."""

_BUILD = """load("@rules_java//java:defs.bzl", "java_import")
java_import(name = "jars", jars = %s, visibility = ["//visibility:public"])
"""

def _impl(rctx):
    home = rctx.getenv("ANDROID_HOME")
    root = rctx.path(home + "/cmdline-tools") if home else None
    versions = {d.basename: d for d in root.readdir() if d.get_child("lib/profgen").exists} if root and root.exists else {}
    if not versions:
        # Only fail when something builds the release profile, not at loading time.
        rctx.file("BUILD.bazel", 'load("@rules_java//java:defs.bzl", "java_library")\njava_library(name = "jars", visibility = ["//visibility:public"])\n')
        return
    lib = (versions.get("latest") or versions[sorted(versions)[-1]]).get_child("lib")
    # Bazel's own extractor: a host `unzip` is missing on some Windows runners.
    rctx.extract(lib.get_child("profgen-classpath.jar"), output = "classpath_jar")
    manifest = rctx.read("classpath_jar/META-INF/MANIFEST.MF")
    entries = manifest.replace("\r\n", "\n").replace("\n ", "").split("Class-Path: ")[1].split("\n")[0].split(" ")
    jars = []
    for entry in [e for e in entries if e]:
        name = entry.rsplit("/", 1)[1]
        rctx.symlink(lib.get_child(entry), name)
        jars.append(name)
    rctx.file("BUILD.bazel", _BUILD % repr(jars))

android_profgen_repository = repository_rule(implementation = _impl, environ = ["ANDROID_HOME"], local = True)
