#!/usr/bin/env python3
"""Writes or checks the wasmJs and iOS klib locks from their .deps.json files, without Gradle.

Reads Gradle Module Metadata (.module) from the Maven repositories, picks each target's variants and
resolves versions the way Gradle does (highest wins), listing klibs in Gradle's order. Metadata
features these dependencies do not use (version ranges, rejects, capabilities, POM parents) are
errors, not guesses.
"""

import argparse
import collections
import difflib
import io
import json
import os
import pathlib
import re
import sys
import zipfile

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))  # `python3 -I` leaves the script's directory off the path

from klib_graph import Graph  # noqa: E402
from klib_maven import IOS_TARGETS, Repository, Request, ResolveError, artifact_path, sha256_of  # noqa: E402


def coordinate(text, constraint=False):
    parts = text.split(":")
    version = parts[2] if len(parts) > 2 else None
    return Request(f"{parts[0]}:{parts[1]}", version, False, constraint, False, frozenset())


def klib_npm(data):
    """npm packages a klib asks the bundler for (its package.json, if any)."""
    with zipfile.ZipFile(io.BytesIO(data)) as klib:
        if "package.json" not in klib.namelist():
            return {}
        manifest = json.loads(klib.read("package.json"))
    return manifest.get("dependencies", {})


def build_lock(deps, repository):
    main = deps["api"] + deps["common"] + deps["wasm"]
    test = deps["api"] + deps["common"] + deps["common_test"] + deps["wasm"] + deps["test_wasm"]
    constraints = [coordinate(c, constraint=True) for c in deps["test_constraints"]]
    scopes = {
        "compile": ("kotlin-api", [coordinate(c) for c in main]),
        "link": ("kotlin-runtime", [coordinate(c) for c in main]),
        "test_compile": ("kotlin-api", [coordinate(c) for c in test] + constraints),
        "test_link": ("kotlin-runtime", [coordinate(c) for c in test] + constraints),
    }
    classpaths = {
        scope: Graph(repository, usage, roots, deps["excludes"]).resolve().klibs()
        for scope, (usage, roots) in scopes.items()
    }

    artifacts = {}
    for klibs in classpaths.values():
        for gav, path, sha, _ in klibs:
            artifacts.setdefault(path, {"gav": gav, "path": path, "sha256": sha})

    npm = dict(deps["npm"])
    for _, _, _, data in classpaths["link"]:
        for package, version in klib_npm(data).items():
            if npm.setdefault(package, version) != version:
                raise ResolveError(f"npm package {package}: both {npm[package]} and {version} are requested")

    skiko = deps["skiko_runtime"]
    versions = [g.rsplit(":", 1)[1] for g, *_ in classpaths["compile"] if g.rsplit(":", 1)[0] == skiko["version_of"]]
    if not versions:
        raise ResolveError(f"{skiko['version_of']} is not on the compile classpath")
    name = skiko["artifact"].split(":")[1]
    path = artifact_path(skiko["artifact"], versions[0], f"{name}-{versions[0]}.jar")

    return {
        "artifacts": list(artifacts.values()),
        **{scope: [g for g, *_ in klibs] for scope, klibs in classpaths.items()},
        "skiko_runtime": {"path": path, "sha256": sha256_of(repository.fetch(path))},
        "npm": dict(sorted(npm.items())),
    }


def build_ios_lock(deps, ios, repository, target):
    """One iOS target's compile classpath; it takes the shared dependencies and repositories from `deps`.

    With `ios_test` it also lists `test_artifacts`: the closure of the main roots plus the test roots,
    in compile order. Its versions are the ones the test binary links, so it replaces `artifacts` there.
    """
    roots = [coordinate(c) for c in deps["api"] + deps["common"] + ios["ios"]]

    def artifacts_of(roots):
        graph = Graph(repository, "kotlin-api", roots, deps["excludes"], target=target)
        found = {
            path: {"name": path.rsplit("/", 1)[1].removesuffix(".klib"), "path": path, "sha256": sha}
            for _, path, sha, _ in graph.resolve().klibs()
        }
        return [found[path] for path in sorted(found)]

    lock = {"artifacts": artifacts_of(roots)}
    if ios.get("ios_test"):
        lock["test_artifacts"] = artifacts_of(roots + [coordinate(c) for c in ios["ios_test"]])
    return lock


def render(lock):
    return json.dumps(lock, indent=4) + "\n"


# --- MODULE.bazel -------------------------------------------------------------

_PLATFORM_SUFFIXES = ("", "-jvm", "-android", "-desktop")


def module_bazel_drift(deps, module_bazel, ios=()):
    """Direct wasm or iOS dependencies for which any JVM or Android pin in MODULE.bazel is another version."""
    pinned = collections.defaultdict(set)
    code = "\n".join(line.split("#", 1)[0] for line in module_bazel.splitlines())
    for group, name, version in re.findall(r'"([\w.\-]+):([\w.\-]+):([\w.\-]+)"', code):
        pinned[f"{group}:{name}"].add(version)

    declared = {}
    lists = [deps[k] for k in ("test_wasm", "api", "wasm", "common", "common_test", "test_constraints")]
    for text in [t for texts in [*lists, ios] for t in texts]:
        r = coordinate(text)
        if r.version:
            declared[r.module] = r.version

    allowed = deps["differs_from_module_bazel"]
    problems, differing = [], set()
    for module, version in sorted(declared.items()):
        theirs = set().union(*(pinned.get(module + suffix, set()) for suffix in _PLATFORM_SUFFIXES))
        if theirs and theirs != {version}:
            differing.add(module)
            recorded = allowed.get(module, {})
            if (recorded.get("wasm"), recorded.get("module_bazel")) != (version, sorted(theirs)):
                source = "ios.deps.json" if any(t.startswith(module + ":") for t in ios) else "wasmjs.deps.json"
                problems.append(f"{module}: {source} has {version}, MODULE.bazel has {sorted(theirs)}")
    problems += [f"{m}: listed in differs_from_module_bazel but no longer differs" for m in sorted(set(allowed) - differing)]
    return problems


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--check", action="store_true", help="fail if the lock is out of date")
    mode.add_argument("--write", action="store_true", help="rewrite the lock")
    parser.add_argument("--deps", default=HERE / "wasmjs.deps.json", type=pathlib.Path)
    parser.add_argument("--lock", default=HERE / "wasmjs.lock.json", type=pathlib.Path)
    parser.add_argument("--ios-deps", default=HERE / "ios.deps.json", type=pathlib.Path)
    parser.add_argument("--ios-lock-dir", default=HERE, type=pathlib.Path, help="holds <target>.lock.json per iOS target")
    parser.add_argument("--module-bazel", default=HERE.parents[1] / "MODULE.bazel", type=pathlib.Path)
    cache = os.environ.get("KLIB_LOCK_CACHE") or pathlib.Path.home() / ".cache/stelekit-klib-lock"
    parser.add_argument("--cache", default=cache)
    args = parser.parse_args(argv)

    deps = json.loads(args.deps.read_text())
    ios = json.loads(args.ios_deps.read_text())
    drift = module_bazel_drift(deps, args.module_bazel.read_text(), ios["ios"] + ios.get("ios_test", []))
    if drift:
        print("Versions differ between the .deps.json files and MODULE.bazel:\n  " + "\n  ".join(drift))
        print("Align them, or record a deliberate difference in differs_from_module_bazel.")
        return 1
    try:
        repository = Repository(deps["repositories"], args.cache)
        locks = [(args.lock, render(build_lock(deps, repository)))]
        for target in IOS_TARGETS:
            lock = render(build_ios_lock(deps, ios, repository, target))
            locks.append((args.ios_lock_dir / f"{target}.lock.json", lock))
    except ResolveError as e:
        print(f"error: {e}")
        return 1

    stale = False
    for path, text in locks:
        current = path.read_text() if path.is_file() else ""
        if args.write:
            path.write_text(text)
            print(f"{path}: {'unchanged' if text == current else 'updated'}")
        elif text != current:
            stale = True
            sys.stdout.writelines(
                difflib.unified_diff(current.splitlines(True), text.splitlines(True), "committed", "resolved")
            )
            print(f"{path} is out of date. Run scripts/ci/check-klib-lock.sh --write and commit the result.")
        else:
            print(f"{path} is up to date.")
    return 1 if stale else 0


if __name__ == "__main__":
    sys.exit(main())
