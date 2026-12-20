"""Hermetic tests: a fake Maven repository on disk, reached over file:// URLs."""

import contextlib
import hashlib
import io
import http.server
import json
import pathlib
import threading
import sys
import tempfile
import unittest
import zipfile

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))

import resolve_lock  # noqa: E402
from klib_graph import Graph  # noqa: E402
from klib_maven import (  # noqa: E402
    Repository,
    ResolveError,
    artifact_path,
    compare_versions,
    conflict_order,
)

API, RUNTIME = "kotlin-api", "kotlin-runtime"


def dep(coordinate, **extra):
    group, module, version = coordinate.split(":")
    return {"group": group, "module": module, "version": {"requires": version}, **extra}


class FakeMaven:
    def __init__(self, root):
        self.root = pathlib.Path(root)

    def put(self, coordinate, name, data):
        module, version = coordinate.rsplit(":", 1)
        path = self.root / artifact_path(module, version, name)
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)

    def library(self, coordinate, api=(), runtime=None, constraints=(), manifest=True, npm=None):
        """A library with wasmJs api and runtime variants and one api variant per iOS target, each with its own klib."""
        name, version = coordinate.split(":")[1:]
        buffer = io.BytesIO()
        with zipfile.ZipFile(buffer, "w") as klib:
            klib.writestr("default/manifest" if manifest else "placeholder", coordinate)
            if npm:
                klib.writestr("package.json", json.dumps({"dependencies": npm}))
        data = buffer.getvalue()
        file = f"{name}-{version}.klib"
        self.put(coordinate, file, data)
        files = [{"name": file, "url": file, "sha256": hashlib.sha256(data).hexdigest()}]
        variants = [
            {
                "name": usage,
                "attributes": {"org.gradle.usage": usage, "org.jetbrains.kotlin.platform.type": "wasm"},
                "dependencies": list(deps),
                "dependencyConstraints": list(constraints),
                "files": files,
            }
            for usage, deps in ((API, api), (RUNTIME, api if runtime is None else runtime))
        ]
        for target in resolve_lock.IOS_TARGETS:
            ios = {"org.jetbrains.kotlin.platform.type": "native", "org.jetbrains.kotlin.native.target": target}
            native = f"{name}-{target}-{version}.klib"
            self.put(coordinate, native, data)
            variants.append(dict(
                variants[0],
                name=target,
                attributes={"org.gradle.usage": API, **ios},
                files=[{**files[0], "name": native, "url": native}],
            ))
        self.module(coordinate, variants)

    def module(self, coordinate, variants):
        name, version = coordinate.split(":")[1:]
        self.put(coordinate, f"{name}-{version}.module", json.dumps({"variants": variants}).encode())

    def pom(self, coordinate, body=""):
        name, version = coordinate.split(":")[1:]
        self.put(coordinate, f"{name}-{version}.pom", f"<project>{body}</project>".encode())


class ResolverTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.dir = pathlib.Path(temp.name)
        self.maven = FakeMaven(self.dir / "repo")
        self.url = (self.dir / "repo").as_uri()

    def resolve(self, *roots, usage=API, excludes=()):
        repository = Repository([self.url], self.dir / "cache")
        graph = Graph(repository, usage, [resolve_lock.coordinate(r) for r in roots], excludes)
        return [gav for gav, *_ in graph.resolve().klibs()]


class GraphTest(ResolverTest):
    def test_consumers_are_listed_before_their_dependencies(self):
        self.maven.library("g:base:1.0")
        self.maven.library("g:top:1.0", api=[dep("g:base:1.0")])
        self.assertEqual(self.resolve("g:base:1.0", "g:top:1.0"), ["g:top:1.0", "g:base:1.0"])

    def test_highest_version_wins_and_the_loser_takes_its_dependencies_along(self):
        self.maven.library("g:old-only:1.0")
        self.maven.library("g:lib:1.0", api=[dep("g:old-only:1.0")])
        self.maven.library("g:lib:1.1")
        self.maven.library("g:user:1.0", api=[dep("g:lib:1.1")])
        self.assertEqual(self.resolve("g:lib:1.0", "g:user:1.0"), ["g:user:1.0", "g:lib:1.1"])

    def test_compile_and_runtime_follow_their_own_variant(self):
        self.maven.library("g:internal:1.0")
        self.maven.library("g:lib:1.0", api=[], runtime=[dep("g:internal:1.0")])
        self.assertEqual(self.resolve("g:lib:1.0"), ["g:lib:1.0"])
        self.assertEqual(self.resolve("g:lib:1.0", usage=RUNTIME), ["g:lib:1.0", "g:internal:1.0"])

    def test_available_at_redirects_to_the_platform_module(self):
        self.maven.library("g:lib-wasm-js:1.0")
        redirect = {"group": "g", "module": "lib-wasm-js", "version": "1.0", "url": "unused"}
        self.maven.module(
            "g:lib:1.0",
            [
                {
                    "name": "wasmJs",
                    "attributes": {"org.gradle.usage": API, "org.jetbrains.kotlin.platform.type": "wasm"},
                    "available-at": redirect,
                },
                {"name": "jvm", "attributes": {"org.gradle.usage": "java-api"}},
            ],
        )
        self.assertEqual(self.resolve("g:lib:1.0"), ["g:lib-wasm-js:1.0"])

    def test_wasi_variant_is_not_taken(self):
        self.maven.module(
            "g:lib:1.0",
            [
                {
                    "name": "wasi",
                    "attributes": {
                        "org.gradle.usage": API,
                        "org.jetbrains.kotlin.platform.type": "wasm",
                        "org.jetbrains.kotlin.wasm.target": "wasi",
                    },
                }
            ],
        )
        with self.assertRaisesRegex(ResolveError, "no wasmJs variant"):
            self.resolve("g:lib:1.0")

    def test_a_constraint_raises_a_version_but_never_adds_a_module(self):
        self.maven.library("g:lib:1.0")
        self.maven.library("g:lib:2.0")
        self.maven.library("g:rules:1.0", constraints=[dep("g:lib:2.0")])
        self.assertEqual(self.resolve("g:rules:1.0"), ["g:rules:1.0"])
        self.assertEqual(sorted(self.resolve("g:rules:1.0", "g:lib:1.0")), ["g:lib:2.0", "g:rules:1.0"])

    def test_a_constraint_seen_before_the_dependency_still_applies(self):
        self.maven.library("g:lib:1.0")
        self.maven.library("g:lib:2.0")
        self.maven.library("g:rules:1.0", constraints=[dep("g:lib:2.0")])
        self.maven.library("g:late:1.0", api=[dep("g:lib:1.0")])
        self.maven.library("g:middle:1.0", api=[dep("g:late:1.0")])
        self.assertIn("g:lib:2.0", self.resolve("g:rules:1.0", "g:middle:1.0"))

    def test_platform_dependency_contributes_constraints_and_no_artifact(self):
        self.maven.library("g:lib:1.0")
        self.maven.library("g:lib:2.0")
        self.maven.module(
            "g:bom:1.0",
            [
                {
                    "name": "apiElements",
                    "attributes": {"org.gradle.category": "platform", "org.gradle.usage": "java-api"},
                    "dependencyConstraints": [dep("g:lib:2.0")],
                }
            ],
        )
        bom = dep("g:bom:1.0", attributes={"org.gradle.category": "platform"})
        self.maven.library("g:user:1.0", api=[bom, dep("g:lib:1.0")])
        self.assertEqual(self.resolve("g:user:1.0"), ["g:user:1.0", "g:lib:2.0"])

    def test_excludes_on_a_dependency_and_on_the_whole_graph(self):
        self.maven.library("g:unwanted:1.0")
        self.maven.library("g:lib:1.0", api=[dep("g:unwanted:1.0")])
        self.maven.library("g:user:1.0", api=[dep("g:lib:1.0", excludes=[{"group": "g", "module": "unwanted"}])])
        self.assertEqual(self.resolve("g:user:1.0"), ["g:user:1.0", "g:lib:1.0"])
        self.assertEqual(self.resolve("g:lib:1.0", excludes=["g:unwanted"]), ["g:lib:1.0"])

    def test_strict_version_conflict_is_an_error(self):
        self.maven.library("g:lib:1.0")
        self.maven.library("g:lib:2.0")
        strict = {"group": "g", "module": "lib", "version": {"strictly": "1.0"}}
        self.maven.library("g:strict:1.0", api=[strict])
        with self.assertRaisesRegex(ResolveError, "strict version"):
            self.resolve("g:strict:1.0", "g:lib:2.0")

    def test_unsupported_metadata_is_an_error(self):
        self.maven.library("g:ranged:1.0", api=[dep("g:lib:[1.0,2.0)")])
        with self.assertRaisesRegex(ResolveError, "dynamic version"):
            self.resolve("g:ranged:1.0")

    def test_placeholder_klib_is_left_off_but_its_dependencies_stay(self):
        self.maven.library("g:lib:1.0")
        self.maven.library("g:empty:1.0", api=[dep("g:lib:1.0")], manifest=False)
        self.assertEqual(self.resolve("g:empty:1.0"), ["g:lib:1.0"])

    def test_pom_only_module_contributes_its_dependencies(self):
        self.maven.library("g:lib:1.0")
        self.maven.pom(
            "g:plain:1.0",
            "<dependencies><dependency><groupId>g</groupId><artifactId>lib</artifactId>"
            "<version>1.0</version></dependency></dependencies>",
        )
        self.assertEqual(self.resolve("g:plain:1.0"), ["g:lib:1.0"])

    def test_pom_with_a_parent_is_an_error(self):
        self.maven.pom("g:child:1.0", "<parent/>")
        with self.assertRaisesRegex(ResolveError, "parent"):
            self.resolve("g:child:1.0")

    def test_download_that_differs_from_the_published_sha256_is_an_error(self):
        self.maven.library("g:lib:1.0")
        self.maven.put("g:lib:1.0", "lib-1.0.klib", b"tampered")
        with self.assertRaisesRegex(ResolveError, "sha256"):
            self.resolve("g:lib:1.0")

    def test_path_traversal_in_metadata_is_an_error(self):
        unsafe = [
            ("g:lib", "1.0", "../../etc/passwd"),
            ("g:lib", "1.0", "a/b"),
            ("g:lib", "1.0", ".."),
            ("g:lib", ".ssh", "key"),
            (".etc:cron.d", "x", "y"),  # would be the absolute path /etc/cron.d/x/y
            ("g..h:lib", "1.0", "f"),
        ]
        for arguments in unsafe:
            with self.subTest(arguments), self.assertRaisesRegex(ResolveError, "unsafe path"):
                artifact_path(*arguments)

    def test_unsafe_dependency_in_downloaded_metadata_is_never_fetched(self):
        self.maven.library("g:lib:1.0", api=[{"group": ".tmp", "module": "x", "version": {"requires": "1.0"}}])
        with self.assertRaisesRegex(ResolveError, "unsafe path"):
            self.resolve("g:lib:1.0")

    def test_klib_published_without_a_sha256_is_an_error(self):
        self.maven.library("g:lib:1.0")
        path = self.maven.root / "g/lib/1.0/lib-1.0.module"
        metadata = json.loads(path.read_text())
        for variant in metadata["variants"]:
            del variant["files"][0]["sha256"]
        path.write_text(json.dumps(metadata))
        with self.assertRaisesRegex(ResolveError, "without a sha256"):
            self.resolve("g:lib:1.0")

    def test_corrupt_cached_klib_is_downloaded_again(self):
        self.maven.library("g:lib:1.0")
        self.resolve("g:lib:1.0")
        (self.dir / "cache/g/lib/1.0/lib-1.0.klib").write_bytes(b"corrupt")
        self.assertEqual(self.resolve("g:lib:1.0"), ["g:lib:1.0"])

    def test_a_missing_file_is_taken_from_the_next_repository(self):
        self.maven.library("g:lib:1.0")
        repository = Repository([(self.dir / "empty").as_uri(), self.url], self.dir / "cache")
        graph = Graph(repository, API, [resolve_lock.coordinate("g:lib:1.0")], [])
        self.assertEqual(len(graph.resolve().klibs()), 1)

    def test_rejects_and_requested_capabilities_are_errors(self):
        rejecting = {"group": "g", "module": "x", "version": {"requires": "1.0", "rejects": ["2.0"]}}
        for number, (bad, message) in enumerate(
            [(rejecting, "rejects"), (dep("g:x:1.0", requestedCapabilities=[{}]), "capabilities")]
        ):
            self.maven.library(f"g:bad{number}:1.0", api=[bad])
            with self.subTest(message), self.assertRaisesRegex(ResolveError, message):
                self.resolve(f"g:bad{number}:1.0")

    def test_pom_runtime_scope_only_reaches_the_runtime_classpath(self):
        self.maven.library("g:lib:1.0")
        entry = "<dependency><groupId>g</groupId><artifactId>{}</artifactId><version>1.0</version>{}</dependency>"
        self.maven.pom(
            "g:plain:1.0",
            "<dependencies>"
            + entry.format("lib", "<scope>runtime</scope>")
            + entry.format("absent", "<scope>test</scope>")
            + entry.format("absent", "<optional>true</optional>")
            + "</dependencies>",
        )
        self.assertEqual(self.resolve("g:plain:1.0"), [])
        self.assertEqual(self.resolve("g:plain:1.0", usage=RUNTIME), ["g:lib:1.0"])


class GraphEdgeCaseTest(ResolverTest):
    def libraries(self, *names):
        for name in names:
            self.maven.library(f"g:{name}")

    def test_evicting_the_source_of_a_constraint_releases_the_dependency_waiting_for_it(self):
        self.libraries("m6:1", "m6:3", "m5:3")
        self.maven.library("g:m3:3", api=[dep("g:m4:2")])
        self.maven.library("g:m4:2", api=[dep("g:m5:3"), dep("g:m6:1")])
        self.maven.library("g:m5:2", constraints=[dep("g:m6:3")])
        self.assertEqual(sorted(self.resolve("g:m3:3", "g:m5:2")), ["g:m3:3", "g:m4:2", "g:m5:3", "g:m6:1"])

    def test_a_resolution_below_a_required_version_is_never_returned(self):
        self.libraries("m6:1", "m6:2", "m6:3")
        self.maven.library("g:m0:2", api=[dep("g:m1:2")])
        self.maven.library("g:m1:2", api=[dep("g:m6:3")], constraints=[dep("g:m2:2")])
        self.maven.library("g:m2:1", constraints=[dep("g:m6:1")])
        self.maven.library("g:m2:2", api=[dep("g:m6:2")])
        try:
            self.assertIn("g:m6:3", self.resolve("g:m0:2", "g:m2:1"))
        except ResolveError as e:
            self.assertIn("below the required", str(e))

    def test_a_dependency_released_early_is_attached_once(self):
        self.libraries("x:1", "x:3", "s:2")
        self.maven.library("g:y:1", constraints=[dep("g:x:3")])
        self.maven.library("g:y:2")
        self.maven.library("g:mid:1", api=[dep("g:s:1")])
        self.maven.library("g:s:1", api=[dep("g:y:2"), dep("g:x:1")])
        for number, below in enumerate(["d2:1", "d3:1", "d4:1", "s:2"], start=1):
            self.maven.library(f"g:d{number}:1", api=[dep(f"g:{below}")])
        self.assertNotIn("g:x:1", self.resolve("g:y:1", "g:mid:1", "g:d1:1"))

    def test_a_cycle_orphaned_by_an_upgrade_is_an_error(self):
        self.libraries("lib:2.0")
        self.maven.library("g:c:1.0", api=[dep("g:d:1.0")])
        self.maven.library("g:d:1.0", api=[dep("g:c:1.0")])
        self.maven.library("g:lib:1.0", api=[dep("g:c:1.0")])
        self.maven.library("g:mid:1.0", api=[dep("g:later:1.0")])
        self.maven.library("g:later:1.0", api=[dep("g:lib:2.0")])
        try:
            self.assertNotIn("g:c:1.0", self.resolve("g:lib:1.0", "g:mid:1.0"))
        except ResolveError as e:
            self.assertIn("not reachable", str(e))

    def test_non_transitive_dependency(self):
        self.libraries("child:1.0")
        self.maven.library("g:lib:1.0", api=[dep("g:child:1.0")])
        self.maven.library("g:user:1.0", api=[dep("g:lib:1.0", excludes=[{"group": "*", "module": "*"}])])
        self.assertEqual(self.resolve("g:user:1.0"), ["g:user:1.0", "g:lib:1.0"])

    def test_excludes_from_two_paths_overlap_by_meaning_not_spelling(self):
        self.libraries("x:1.0", "y:1.0")
        self.maven.library("g:lib:1.0", api=[dep("g:x:1.0"), dep("g:y:1.0")])
        self.maven.library("g:a:1.0", api=[dep("g:lib:1.0", excludes=[{"group": "g", "module": "*"}])])
        self.maven.library("g:b:1.0", api=[dep("g:lib:1.0", excludes=[{"group": "g", "module": "x"}])])
        self.assertEqual(sorted(self.resolve("g:a:1.0", "g:b:1.0")), ["g:a:1.0", "g:b:1.0", "g:lib:1.0", "g:y:1.0"])

    def test_versionless_dependency_takes_the_version_of_a_later_constraint(self):
        self.libraries("lib:1.0")
        self.maven.library("g:rules:1.0", constraints=[dep("g:lib:1.0")])
        self.maven.library("g:user:1.0", api=[{"group": "g", "module": "lib"}, dep("g:rules:1.0")])
        self.assertIn("g:lib:1.0", self.resolve("g:user:1.0"))

    def test_versionless_dependency_that_nothing_versions_is_an_error(self):
        self.maven.library("g:user:1.0", api=[{"group": "g", "module": "lib"}])
        with self.assertRaisesRegex(ResolveError, "not resolved"):
            self.resolve("g:user:1.0")

    def test_unsupported_features_are_errors(self):
        self.libraries("lib:1.0")
        enforced = dep("g:lib:1.0", attributes={"org.gradle.category": "enforced-platform"})
        prefers = {"group": "g", "module": "lib", "version": {"requires": "1.0", "prefers": "2.0"}}
        platform = dep("g:lib:1.0", attributes={"org.gradle.category": "platform"})
        cases = [
            ("enforcedPlatform", [enforced]),
            ("prefers", [prefers]),
            ("both as a library", [dep("g:lib:1.0"), platform]),
        ]
        for number, (message, api) in enumerate(cases):
            self.maven.library(f"g:user{number}:1.0", api=api)
            with self.subTest(message), self.assertRaisesRegex(ResolveError, message):
                self.resolve(f"g:user{number}:1.0")

    def test_relocated_pom_is_an_error(self):
        self.maven.pom("g:moved:1.0", "<distributionManagement><relocation/></distributionManagement>")
        with self.assertRaisesRegex(ResolveError, "relocation"):
            self.resolve("g:moved:1.0")


class VersionTest(unittest.TestCase):
    def test_gradle_ordering(self):
        ascending = [
            "1.0-dev",
            "1.0-alpha",
            "1.0-beta",
            "1.0-rc",
            "1.0-SNAPSHOT",
            "1.0",
            "1.0.1",
            "1.2",
            "1.10",
        ]
        for lower, higher in zip(ascending, ascending[1:]):
            self.assertLess(compare_versions(lower, higher), 0, f"{lower} < {higher}")
            self.assertGreater(compare_versions(higher, lower), 0, f"{higher} > {lower}")
        # In a conflict the part before the qualifier decides first.
        self.assertGreater(conflict_order("1.0.1", "1.0-2"), 0)
        self.assertGreater(conflict_order("1.0.1", "1.0-1"), 0)
        self.assertGreater(conflict_order("0.7.1-0.6.x-compat", "0.7.1"), 0)
        # kotlinx-datetime's compatibility build outranks the plain release.
        self.assertGreater(compare_versions("0.7.1-0.6.x-compat", "0.7.1"), 0)


class LockTest(ResolverTest):
    def setUp(self):
        super().setUp()
        self.maven.library("g:skiko:1.0")
        self.maven.put("g:skiko-runtime:1.0", "skiko-runtime-1.0.jar", b"jar")
        self.maven.library("g:app:1.0", api=[dep("g:skiko:1.0")], npm={"ws": "8.0.0"})
        self.maven.library("g:app:2.0", api=[dep("g:skiko:1.0")])
        self.maven.library("g:test:1.0")
        self.deps = {
            "repositories": [self.url],
            "test_wasm": [],
            "api": ["g:app:1.0"],
            "wasm": [],
            "common": [],
            "common_test": ["g:test"],
            "test_constraints": ["g:test:1.0"],
            "excludes": [],
            "npm": {"mermaid": "1.0.0"},
            "skiko_runtime": {"version_of": "g:skiko", "artifact": "g:skiko-runtime"},
            "differs_from_module_bazel": {},
        }
        self.module_bazel = ""
        self.ios = {"ios": []}

    def run_tool(self, mode):
        (self.dir / "ios.deps.json").write_text(json.dumps(self.ios))
        (self.dir / "deps.json").write_text(json.dumps(self.deps))
        (self.dir / "MODULE.bazel").write_text(self.module_bazel)
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            code = resolve_lock.main(
                [mode, "--deps", str(self.dir / "deps.json"), "--lock", str(self.dir / "lock.json")]
                + ["--ios-deps", str(self.dir / "ios.deps.json"), "--ios-lock-dir", str(self.dir)]
                + ["--module-bazel", str(self.dir / "MODULE.bazel"), "--cache", str(self.dir / "cache")]
            )
        return code, output.getvalue()

    def test_lock_contents(self):
        self.assertEqual(self.run_tool("--write")[0], 0)
        lock = json.loads((self.dir / "lock.json").read_text())
        self.assertEqual(lock["compile"], ["g:app:1.0", "g:skiko:1.0"])
        self.assertEqual(sorted(lock["test_link"]), ["g:app:1.0", "g:skiko:1.0", "g:test:1.0"])
        self.assertEqual(len(lock["artifacts"]), 3)
        self.assertEqual(lock["npm"], {"mermaid": "1.0.0", "ws": "8.0.0"})
        self.assertEqual(lock["skiko_runtime"]["sha256"], hashlib.sha256(b"jar").hexdigest())

    def test_check_fails_after_a_version_change_until_the_lock_is_rewritten(self):
        self.run_tool("--write")
        self.assertEqual(self.run_tool("--check")[0], 0)
        self.deps["api"] = ["g:app:2.0"]
        before = (self.dir / "lock.json").read_text()
        code, output = self.run_tool("--check")
        self.assertEqual(code, 1)
        self.assertIn("out of date", output)
        self.assertEqual((self.dir / "lock.json").read_text(), before, "--check must not write")
        self.run_tool("--write")
        self.assertEqual(self.run_tool("--check")[0], 0)

    def test_ios_lock_adds_its_own_dependencies_and_is_checked(self):
        self.maven.library("g:driver:1.0")
        self.run_tool("--write")
        self.ios["ios"] = ["g:driver:1.0"]
        code, output = self.run_tool("--check")
        self.assertEqual(code, 1)
        for target in resolve_lock.IOS_TARGETS:
            self.assertIn(f"{target}.lock.json is out of date", output)
        self.run_tool("--write")
        for target in resolve_lock.IOS_TARGETS:
            artifacts = json.loads((self.dir / f"{target}.lock.json").read_text())["artifacts"]
            expected = [f"{n}-{target}-1.0" for n in ("app", "driver", "skiko")]
            self.assertEqual([a["name"] for a in artifacts], expected)

    def test_check_fails_when_resolution_fails(self):
        self.run_tool("--write")
        self.deps["api"] = ["g:missing:1.0"]
        code, output = self.run_tool("--check")
        self.assertEqual(code, 1)
        self.assertIn("error:", output)

    def test_conflicting_npm_versions_fail(self):
        self.deps["npm"] = {"ws": "9.0.0"}
        self.assertIn("npm package ws", self.run_tool("--write")[1])

    def test_android_and_desktop_pins_are_compared_too(self):
        for suffix in ("-android", "-desktop"):
            self.module_bazel = f'"g:app{suffix}:2.0"'
            with self.subTest(suffix):
                self.assertEqual(self.run_tool("--write")[0], 1)

    def test_version_that_disagrees_with_module_bazel_fails(self):
        self.run_tool("--write")
        self.module_bazel = '"g:app-jvm:2.0",  # "g:app:1.0" in a comment does not count\n'
        code, output = self.run_tool("--check")
        self.assertEqual(code, 1)
        self.assertIn("g:app: wasmjs.deps.json has 1.0, MODULE.bazel has ['2.0']", output)

    def test_ios_version_that_disagrees_with_module_bazel_fails(self):
        self.maven.library("g:driver:1.0")
        self.ios["ios"] = ["g:driver:1.0"]
        self.module_bazel = '"g:driver:2.0"'
        code, output = self.run_tool("--write")
        self.assertEqual(code, 1)
        self.assertIn("g:driver: ios.deps.json has 1.0", output)

    def test_one_of_two_pins_drifting_fails(self):
        self.module_bazel = '"g:app:1.0", "g:app-jvm:2.0"'
        self.assertEqual(self.run_tool("--write")[0], 1)

    def test_recorded_difference_passes_until_it_goes_stale(self):
        self.run_tool("--write")
        recorded = {"wasm": "1.0", "module_bazel": ["2.0"], "reason": "test"}
        self.deps["differs_from_module_bazel"] = {"g:app": recorded}
        self.module_bazel = '"g:app:2.0"'
        self.assertEqual(self.run_tool("--check")[0], 0)
        recorded["wasm"] = "0.9"  # recorded for another wasm version
        self.assertEqual(self.run_tool("--check")[0], 1)
        recorded["wasm"] = "1.0"
        self.module_bazel = '"g:app:3.0"'
        self.assertEqual(self.run_tool("--check")[0], 1)
        self.module_bazel = '"g:app:1.0"'
        self.assertIn("no longer differs", self.run_tool("--check")[1])


class FlakyServer:
    """Serves each queued (status, headers) once per path, then 200 with b"ok"; 200 when the queue is empty."""

    def __init__(self, script):
        self.script, self.hits = list(script), 0
        outer = self

        class Handler(http.server.BaseHTTPRequestHandler):
            def do_GET(self):
                outer.hits += 1
                status, headers = outer.script.pop(0) if outer.script else (200, {})
                self.send_response(status)
                for key, value in headers.items():
                    self.send_header(key, value)
                body = b"ok" if status == 200 else b""
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)

            def log_message(self, *args):
                pass

        self.server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.url = f"http://127.0.0.1:{self.server.server_port}"
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    def close(self):
        self.server.shutdown()
        self.server.server_close()


class DownloadRetryTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.addCleanup(self.dir.cleanup)
        self.servers = []
        self.sleeps = []

    def server(self, script):
        s = FlakyServer(script)
        self.servers.append(s)
        self.addCleanup(s.close)
        return s

    def repository(self, *servers, **kwargs):
        return Repository([s.url for s in servers], self.dir.name, sleep=self.sleeps.append, **kwargs)

    def test_429_with_retry_after_waits_then_succeeds(self):
        s = self.server([(429, {"Retry-After": "7"})])
        self.assertEqual(self.repository(s).fetch("a/b"), b"ok")
        self.assertEqual(s.hits, 2)
        self.assertEqual(self.sleeps, [7.0])

    def test_server_errors_back_off_exponentially_with_jitter(self):
        s = self.server([(503, {}), (500, {}), (429, {})])
        self.assertEqual(self.repository(s, base_delay=2.0).fetch("a/b"), b"ok")
        self.assertEqual(len(self.sleeps), 3)
        for attempt, slept in enumerate(self.sleeps):
            self.assertTrue(2.0 * 2**attempt * 0.5 <= slept <= 2.0 * 2**attempt, self.sleeps)

    def test_404_moves_to_the_next_repository_without_waiting(self):
        gone, there = self.server([(404, {})]), self.server([])
        self.assertEqual(self.repository(gone, there).fetch("a/b"), b"ok")
        self.assertEqual(self.sleeps, [])

    def test_404_repository_is_not_asked_again_while_another_is_rate_limited(self):
        gone, limited = self.server([(404, {})] * 5), self.server([(429, {})])
        self.assertEqual(self.repository(gone, limited).fetch("a/b"), b"ok")
        self.assertEqual(gone.hits, 1)
        self.assertEqual(limited.hits, 2)

    def test_all_repositories_exhausted_is_a_clear_error(self):
        a, b = self.server([(404, {})]), self.server([(429, {})] * 10)
        with self.assertRaisesRegex(ResolveError, "cannot download a/b") as caught:
            self.repository(a, b, attempts=3).fetch("a/b")
        self.assertIn("429", str(caught.exception))
        self.assertEqual(b.hits, 3)
        self.assertEqual(len(self.sleeps), 2)

    def test_404_everywhere_is_not_found_without_retrying(self):
        a, b = self.server([(404, {})]), self.server([(404, {})])
        with self.assertRaisesRegex(ResolveError, "none of the repositories"):
            self.repository(a, b).fetch("a/b")
        self.assertEqual(self.sleeps, [])

    def test_unreachable_repository_is_retried_then_reported(self):
        dead = FlakyServer([])
        url = dead.url
        dead.close()
        repository = Repository([url], self.dir.name, attempts=2, sleep=self.sleeps.append)
        with self.assertRaisesRegex(ResolveError, "cannot download"):
            repository.fetch("a/b")
        self.assertEqual(len(self.sleeps), 1)


if __name__ == "__main__":
    unittest.main()
