"""Maven side of resolve_lock.py: downloads, Gradle version ordering and metadata parsing."""

import collections
import hashlib
import http.client
import os
import pathlib
import random
import re
import time
import email.utils
import urllib.error
import urllib.request
from xml.etree import ElementTree


class ResolveError(Exception):
    pass


class NotFound(ResolveError):
    pass


class Repository:
    """Maven repositories tried in order, with an on-disk cache of what they returned."""

    def __init__(self, urls, cache, attempts=6, base_delay=2.0, max_delay=60.0, sleep=time.sleep, rng=None):
        self.urls = urls
        self.attempts, self.base_delay, self.max_delay = attempts, base_delay, max_delay
        self.sleep = sleep
        self.random = rng or random.Random()
        self.cache = pathlib.Path(cache)
        self.memory = {}

    def fetch(self, path, sha256=None):
        if path not in self.memory:
            cached = self.cache / path
            data = cached.read_bytes() if cached.is_file() else None
            if data is None or (sha256 and sha256_of(data) != sha256):
                data = self._download(path)
                cached.parent.mkdir(parents=True, exist_ok=True)
                partial = cached.with_name(f"{cached.name}.{os.getpid()}.part")
                partial.write_bytes(data)
                partial.replace(cached)
            self.memory[path] = data
        data = self.memory[path]
        if sha256 and sha256_of(data) != sha256:
            raise ResolveError(f"{path}: sha256 {sha256_of(data)} differs from the published {sha256}")
        return data

    def _download(self, path):
        """Tries each repository in order; only a 404 (or other permanent 4xx) retires one for this path.

        Network errors, 408/429 and 5xx back off exponentially with jitter, or for as long as Retry-After asks.
        """
        pending, errors, missing = list(self.urls), {}, set()
        for attempt in range(self.attempts):
            wait = 0.0
            for url in list(pending):
                try:
                    with urllib.request.urlopen(f"{url}/{path}", timeout=60) as response:
                        return response.read()
                except (OSError, http.client.HTTPException) as e:  # the latter: a truncated body
                    errors[url] = f"{url}: {e}"
                    if _is_permanent(e):
                        pending.remove(url)
                        if _is_missing(e):
                            missing.add(url)
                    else:
                        wait = max(wait, _retry_after(e))
            if not pending:
                break
            if attempt + 1 < self.attempts:
                backoff = min(self.max_delay, self.base_delay * 2**attempt) * self.random.uniform(0.5, 1.0)
                self.sleep(min(self.max_delay, max(wait, backoff)))
        if len(missing) == len(self.urls):
            raise NotFound(f"{path} is in none of the repositories")
        raise ResolveError(f"cannot download {path}:\n  " + "\n  ".join(errors.values()))


def _is_missing(error):
    """HTTP 404, or its file:// equivalent."""
    if isinstance(error, urllib.error.HTTPError):
        return error.code == 404
    return isinstance(getattr(error, "reason", None), FileNotFoundError)


def _is_permanent(error):
    """A 404 or other client error that retrying will not fix (not 408/429)."""
    if isinstance(error, urllib.error.HTTPError):
        return 400 <= error.code < 500 and error.code not in (408, 429)
    return _is_missing(error)


def _retry_after(error):
    """Seconds a Retry-After header asks for (delta or HTTP date), else 0."""
    value = error.headers.get("Retry-After") if isinstance(error, urllib.error.HTTPError) and error.headers else None
    if not value:
        return 0.0
    try:
        return max(0.0, float(value))
    except ValueError:
        try:
            return max(0.0, email.utils.parsedate_to_datetime(value).timestamp() - time.time())
        except (ValueError, TypeError):
            return 0.0


def sha256_of(data):
    return hashlib.sha256(data).hexdigest()


def artifact_path(module, version, file_name):
    group, name = module.split(":")
    # These come from downloaded metadata and become URL and cache paths. An empty group segment
    # (a leading dot) would make the path absolute.
    for part in (*group.split("."), name, version, file_name):
        if not re.fullmatch(r"[\w.+\-]+", part) or part.startswith(".") or ".." in part:
            raise ResolveError(f"{module}:{version}: unsafe path component {part!r}")
    return f"{group.replace('.', '/')}/{name}/{version}/{file_name}"


# --- versions -----------------------------------------------------------------

_SPECIAL = {"dev": -1, "rc": 1, "snapshot": 2, "final": 3, "ga": 4, "release": 5, "sp": 6}


def version_parts(version):
    return re.findall(r"\d+|[^\d.\-_+]+", version)


def conflict_order(a, b):
    """Which of two requested versions wins: Gradle compares the part before any qualifier first."""
    base = [re.split(r"[-+_]", v, maxsplit=1)[0] for v in (a, b)]
    return compare_versions(*base) or compare_versions(a, b)


def compare_versions(a, b):
    """Gradle's version ordering: <0, 0 or >0."""
    left, right = version_parts(a), version_parts(b)
    for x, y in zip(left, right):
        if x == y:
            continue
        if x.isdigit() and y.isdigit():
            if int(x) != int(y):
                return int(x) - int(y)
            continue
        if x.isdigit() or y.isdigit():
            return 1 if x.isdigit() else -1
        rank = _SPECIAL.get(x.lower(), 0) - _SPECIAL.get(y.lower(), 0)
        if rank:
            return rank
        return -1 if x < y else 1
    if len(left) == len(right):
        return 0
    longer, sign = (left, 1) if len(left) > len(right) else (right, -1)
    return sign if longer[min(len(left), len(right))].isdigit() else -sign


# --- metadata -----------------------------------------------------------------

Request = collections.namedtuple("Request", "module version strictly constraint platform excludes")


def parse_request(dependency, constraint):
    module = f"{dependency['group']}:{dependency['module']}"
    spec = dependency.get("version", {})
    if spec.get("rejects"):
        raise ResolveError(f"{module}: version 'rejects' is not supported")
    if dependency.get("requestedCapabilities"):
        raise ResolveError(f"{module}: requested capabilities are not supported")
    strictly = spec.get("strictly")
    version = strictly or spec.get("requires") or spec.get("prefers")
    if spec.get("prefers", version) != version:
        raise ResolveError(f"{module}: 'prefers' that differs from the required version is not supported")
    if version and re.search(r"[\[\]\(\),+]|^latest\.", version):
        raise ResolveError(f"{module}: dynamic version {version} is not supported")
    category = dependency.get("attributes", {}).get("org.gradle.category")
    if category == "enforced-platform":
        raise ResolveError(f"{module}: enforcedPlatform is not supported")
    excludes = frozenset(f"{e.get('group', '*')}:{e.get('module', '*')}" for e in dependency.get("excludes", []))
    return Request(module, version, bool(strictly), constraint, category == "platform", excludes)


def is_excluded(module, excludes):
    group, name = module.split(":")
    return any(pattern in excludes for pattern in (module, f"{group}:*", f"*:{name}", "*:*"))


def intersect_excludes(left, right):
    """Patterns matching exactly the modules both sets exclude."""
    both = set()
    for a in left:
        for b in right:
            parts = [x if y in ("*", x) else y if x == "*" else None for x, y in zip(a.split(":"), b.split(":"))]
            if None not in parts:
                both.add(":".join(parts))
    return frozenset(both)


# Kotlin target -> (name in errors, {attribute: (required value, value assumed when absent)}).
# kotlin-stdlib's native variant names no native target.
TARGETS = {
    "wasmJs": ("wasmJs", {"org.jetbrains.kotlin.platform.type": ("wasm", None), "org.jetbrains.kotlin.wasm.target": ("js", "js")}),
    **{
        target: (label, {"org.jetbrains.kotlin.platform.type": ("native", None), "org.jetbrains.kotlin.native.target": (target, target)})
        for target, label in [("ios_simulator_arm64", "iOS simulator"), ("ios_arm64", "iOS device"), ("ios_x64", "iOS x64")]
    },
}

IOS_TARGETS = ["ios_simulator_arm64", "ios_arm64", "ios_x64"]


def select_variant(metadata, usage, platform, module, target="wasmJs"):
    """The variant a compile ('kotlin-api') or runtime ('kotlin-runtime') classpath of `target` gets."""
    label, required = TARGETS[target]
    matches = []
    for variant in metadata.get("variants", []):
        attributes = variant.get("attributes", {})
        category = attributes.get("org.gradle.category", "library")
        offered = attributes.get("org.gradle.usage")
        if platform:
            wanted = "java-api" if usage == "kotlin-api" else "java-runtime"
            if category == "platform" and offered == wanted:
                matches.append((0, variant))
            continue
        if category != "library" or any(attributes.get(k, default) != v for k, (v, default) in required.items()):
            continue
        if offered == usage:
            matches.append((0, variant))
        elif usage == "kotlin-api" and offered == "kotlin-runtime":
            matches.append((1, variant))
    if matches:
        best = min(rank for rank, _ in matches)
        matches = [v for rank, v in matches if rank == best]
    if len(matches) != 1:
        found = [v["name"] for v in matches] or [v["name"] for v in metadata.get("variants", [])]
        problem = "several" if matches else "no"
        raise ResolveError(f"{module}: {problem} {label} variant for {usage}; candidates {found}")
    return matches[0]


def pom_metadata(gav, pom, usage):
    """Metadata for a module published without Gradle metadata: no klib, just its dependencies."""
    project = ElementTree.fromstring(pom)
    for element in project.iter():
        element.tag = element.tag.rsplit("}", 1)[-1]
    for unsupported in ("parent", "dependencyManagement", "distributionManagement/relocation"):
        if project.find(unsupported) is not None:
            raise ResolveError(f"{gav} has only a POM, with {unsupported}; not supported")
    scopes = {"compile"} if usage == "kotlin-api" else {"compile", "runtime"}
    dependencies = []
    for d in project.findall("dependencies/dependency"):
        if d.findtext("scope", "compile") not in scopes or d.findtext("optional") == "true":
            continue
        group, name, version = (d.findtext(key, "") for key in ("groupId", "artifactId", "version"))
        if not version or "${" in group + name + version or d.find("exclusions") is not None:
            raise ResolveError(f"{gav}: POM dependency {group}:{name} needs features that are not supported")
        dependencies.append({"group": group, "module": name, "version": {"requires": version}})
    return {"pom": True, "variants": [{"name": "pom", "dependencies": dependencies}]}
