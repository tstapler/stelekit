"""Tests for bazel-diff-coverage.py: every way the gate used to pass when it should fail. No Bazel, JVM or network."""
import importlib.util
import os
import re
import subprocess
import tempfile
import unittest
from argparse import Namespace
from pathlib import Path
from unittest import mock

HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent
spec = importlib.util.spec_from_file_location("cov", HERE / "bazel-diff-coverage.py")
cov = importlib.util.module_from_spec(spec)
spec.loader.exec_module(cov)

SRC = "kmp/src/commonMain/kotlin/p/Foo.kt"
CODE = "package p\n\nfun foo(): Int = 1\n"
LISTED = '<report><package name="commonMain/kotlin/p"><sourcefile name="Foo.kt"/></package></report>'


class InTempDir(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        old = os.getcwd()
        os.chdir(tmp.name)
        self.addCleanup(os.chdir, old)

    def write(self, path, text=CODE):
        Path(path).parent.mkdir(parents=True, exist_ok=True)
        Path(path).write_text(text, encoding="utf-8")


class ChangedFilesTest(InTempDir):
    def git(self, *args):
        subprocess.run(["git", "-c", "user.name=t", "-c", "user.email=t@example.invalid", *args],
                       check=True, capture_output=True)

    def test_non_ascii_names_are_not_quoted(self):
        self.git("init", "-q")
        self.git("config", "core.quotepath", "true")
        self.git("commit", "-qm", "base", "--allow-empty")
        self.git("branch", "base")
        committed = "kmp/src/commonMain/kotlin/p/Größe.kt"
        untracked = "kmp/src/jvmMain/kotlin/p/Café Bar.kt"
        self.write(committed)
        self.git("add", committed)
        self.git("commit", "-qm", "change")
        self.write(untracked)
        files = cov.changed_files("base")
        self.assertEqual(sorted([committed, untracked]), files)
        self.assertTrue(all(cov.MAIN_SRC.match(f) for f in files))

    def test_diff_cover_git_does_not_quote_either(self):
        with mock.patch.object(cov, "run") as run:
            cov.diff_cover(Namespace(base="b", threshold="80", out="o"), ["r.xml"])
        env = run.call_args.kwargs["env"]
        got = subprocess.run(["git", "config", "core.quotepath"], env=env, text=True, capture_output=True)
        self.assertEqual("false", got.stdout.strip())


class MeasureTest(InTempDir):
    def measure(self, targets, test_run=None):
        a = Namespace(baseline=False, out="o")
        with mock.patch.object(cov, "test_targets", return_value=targets), \
                mock.patch.object(cov, "run_tests", side_effect=test_run) as tests, \
                mock.patch.object(cov, "class_jars", return_value=["--classfiles", "x.jar"]), \
                mock.patch.object(cov, "report_xml") as report, \
                mock.patch.object(cov, "use_repo_paths"):
            result = cov.measure(a, "bazel", [], {"agent": "a", "cli": "c"}, [SRC], False)
        return result, tests, report

    def test_failure_before_any_jvm_starts_is_fatal(self):
        with self.assertRaises(SystemExit) as e:
            self.measure(["//t"], lambda *args: 1)
        self.assertIn("no execution data", str(e.exception.code))

    def test_empty_execution_data_is_fatal_even_if_bazel_passed(self):
        def empty(bazel, flags, targets, agent, exec_file, extra, android):
            Path(exec_file).touch()
            return 0
        with self.assertRaises(SystemExit):
            self.measure(["//t"], empty)

    def test_no_selected_test_still_reports_the_classes_as_uncovered(self):
        (xml, rc), tests, report = self.measure([])
        tests.assert_not_called()
        self.assertEqual([], report.call_args.args[1])
        self.assertEqual(0, rc)
        self.assertTrue(xml)


class SelectionTest(InTempDir):
    def test_manual_tests_are_not_selected(self):
        self.write("kmp/BUILD.bazel", "")
        with mock.patch.object(cov, "out", return_value=[]) as query:
            cov.test_targets("bazel", ["kmp/A.kt"], False)
        self.assertIn(r'except attr(tags, "\bmanual\b",', query.call_args.args[0][-1])


class BaselineTest(InTempDir):
    """The nightly: every test target, whole-tree report, no dependence on a diff."""

    def targets(self, android):
        listed = ["//kmp/modules:core_tests", "//kmp/src/androidUnitTest/kotlin:android_unit_tests",
                  "//androidApp:android_app_unit_tests"]
        with mock.patch.object(cov, "out", return_value=listed) as query:
            return cov.all_test_targets("bazel", android), query.call_args.args[0][-1]

    def test_tiers_split_the_targets_and_android_adds_the_manual_common_tests(self):
        jvm, query = self.targets(False)
        self.assertEqual(["//kmp/modules:core_tests"], jvm)
        self.assertIn(r'except attr(tags, "\bmanual\b",', query)
        android, _ = self.targets(True)
        self.assertEqual(sorted(["//androidApp:android_app_unit_tests",
                                 "//kmp/src/androidUnitTest/kotlin:android_unit_tests",
                                 *cov.ANDROID_MANUAL_TESTS]), android)

    def test_an_empty_query_is_fatal(self):
        with mock.patch.object(cov, "out", return_value=[]), self.assertRaises(SystemExit):
            cov.all_test_targets("bazel", False)

    def test_manual_targets_named_for_the_baseline_exist(self):
        for target in cov.ANDROID_MANUAL_TESTS:
            package, name = target[2:].split(":")
            self.assertIn(f'name = "{name}"', (REPO / package / "BUILD.bazel").read_text())

    def test_baseline_measures_without_a_diff_and_keeps_jacocos_package_names(self):
        def tests(bazel, flags, targets, agent, exec_file, extra, android):
            Path(exec_file).write_bytes(b"x")
            return 3

        with mock.patch.object(cov, "changed_files") as diff, \
                mock.patch.object(cov, "fetch_jacoco", return_value={"agent": "a", "cli": "c"}), \
                mock.patch.object(cov, "all_test_targets", return_value=["//t"]), \
                mock.patch.object(cov, "run_tests", side_effect=tests), \
                mock.patch.object(cov, "class_jars", return_value=[]), \
                mock.patch.object(cov, "report_xml") as report, \
                mock.patch.object(cov, "use_repo_paths") as rewrite, \
                mock.patch("sys.argv", ["cov", "--baseline", "--tier", "jvm", "--out", "o"]):
            self.assertEqual(3, cov.main())
        diff.assert_not_called()
        rewrite.assert_not_called()
        self.assertEqual(os.path.join("o", "jacoco-jvm.xml"), report.call_args.args[3])

    def fetch_only(self, tier, returncode=0):
        with mock.patch.object(cov, "all_test_targets", return_value=["//t"]), \
                mock.patch.object(cov, "fetch_jacoco") as jacoco, \
                mock.patch.object(cov, "run", return_value=Namespace(returncode=returncode)) as run, \
                mock.patch.dict(os.environ, {"BAZEL": "bazel", "BAZEL_FLAGS": "--config=c",
                                             "BAZEL_ANDROID_FLAGS": "--jobs=4"}), \
                mock.patch("sys.argv", ["cov", "--baseline", "--fetch-only", "--tier", tier, "--out", "o"]):
            rc = cov.main()
        jacoco.assert_not_called()
        run.assert_called_once()
        return rc, run.call_args.args[0]

    def test_fetch_only_analyses_all_the_tier_builds_and_runs_nothing(self):
        for tier, builds in (("jvm", cov.JVM_BUILDS), ("android", cov.ANDROID_BUILDS)):
            rc, cmd = self.fetch_only(tier)
            self.assertEqual(0, rc)
            self.assertEqual(["bazel", "build", "--nobuild", "--config=c"], cmd[:4])
            self.assertEqual(["//t", *builds], cmd[-1 - len(builds):])
            self.assertEqual(tier == "android", "--config=android" in cmd)
            self.assertEqual(tier == "android", "--jobs=4" in cmd)
        self.assertFalse(os.path.exists("o"))

    def test_fetch_only_reports_a_refused_download(self):
        self.assertEqual(1, self.fetch_only("android", returncode=1)[0])

    def test_fetch_only_is_rejected_without_baseline(self):
        with mock.patch("sys.argv", ["cov", "--fetch-only", "--tier", "jvm"]), \
                mock.patch("sys.stderr"), self.assertRaises(SystemExit):
            cov.main()


class RunTestsTest(InTempDir):
    def test_tests_get_a_throwaway_home_and_never_the_real_one(self):
        seen = {}

        def fake(cmd, **kw):
            home = re.search(r"-Duser\.home=(\S+)", " ".join(cmd)).group(1)
            seen.update(home=home, existed=os.path.isdir(home), cmd=cmd)
            return Namespace(returncode=0)

        with mock.patch.object(cov, "run", side_effect=fake):
            cov.run_tests("bazel", [], ["//t"], "agent.jar", os.path.abspath("x.exec"), [], False)
        home, real = seen["home"], os.path.expanduser("~")
        self.assertNotEqual(real, home)
        self.assertEqual(tempfile.gettempdir(), os.path.dirname(home))
        self.assertTrue(seen["existed"])
        self.assertIn(f"--sandbox_writable_path={home}", seen["cmd"])
        self.assertIn(f"--test_env=HOME={home}", seen["cmd"])
        self.assertNotIn(f"--sandbox_writable_path={real}", seen["cmd"])
        self.assertFalse(os.path.exists(home))


class MutationHomeTest(InTempDir):
    def test_pit_runs_with_a_throwaway_home(self):
        self.write(SRC)
        with mock.patch.object(cov, "relevant_tests", return_value={"p.FooTest": "t.kt"}), \
                mock.patch.object(cov, "fetch_pinned", return_value="pit.jar"), \
                mock.patch.dict(os.environ, {"XDG_DATA_HOME": "/real/data"}), \
                mock.patch.object(cov, "run", return_value=Namespace(returncode=0)) as run:
            cov.mutation(Namespace(out="o"), "bazel", [], [SRC], [])
        cmd, env = run.call_args.args[0], run.call_args.kwargs["env"]
        home = env["HOME"]
        self.assertNotEqual(os.path.expanduser("~"), home)
        self.assertIn(f"-Duser.home={home}", cmd[cmd.index("--jvmArgs") + 1].split(","))
        self.assertNotIn("XDG_DATA_HOME", env)


class MainTest(InTempDir):
    def main(self, test_rc=0, diff_rc=0, report=LISTED, changed=(SRC,)):
        self.write(SRC)
        self.write("r.xml", report)
        with mock.patch.object(cov, "changed_files", return_value=list(changed)), \
                mock.patch.object(cov, "fetch_jacoco", return_value={}), \
                mock.patch.object(cov, "measure", return_value=("r.xml", test_rc)), \
                mock.patch.object(cov, "diff_cover", return_value=diff_rc) as diff, \
                mock.patch("sys.argv", ["cov", "--out", "o"]):
            return cov.main(), diff

    def test_passes_when_tests_pass_and_lines_are_covered(self):
        self.assertEqual(0, self.main()[0])

    def test_failing_tests_fail_the_gate(self):
        self.assertNotEqual(0, self.main(test_rc=3)[0])

    def test_low_coverage_fails_the_gate(self):
        self.assertNotEqual(0, self.main(diff_rc=1)[0])

    def test_changed_code_missing_from_the_report_fails(self):
        self.assertNotEqual(0, self.main(report="<report/>")[0])

    def test_no_changed_main_source_has_nothing_to_gate(self):
        rc, diff = self.main(changed=("README.md",))
        self.assertEqual(0, rc)
        diff.assert_not_called()


class SplitTest(InTempDir):
    """CI's shape: one --tier run per job, then --gate over the XML files."""

    def main(self, *args, test_rc=0):
        self.write(SRC)
        with mock.patch.object(cov, "changed_files", return_value=[SRC]), \
                mock.patch.object(cov, "fetch_jacoco", return_value={}), \
                mock.patch.object(cov, "measure", return_value=("r.xml", test_rc)) as measure, \
                mock.patch.object(cov, "diff_cover", return_value=0) as diff, \
                mock.patch("sys.argv", ["cov", "--out", "o", *args]):
            return cov.main(), measure, diff

    def test_a_tier_run_measures_only_its_tier_and_does_not_gate(self):
        rc, measure, diff = self.main("--tier", "android")
        self.assertEqual(0, rc)
        self.assertEqual([True], [c.args[-1] for c in measure.call_args_list])
        diff.assert_not_called()

    def test_failing_tests_fail_the_tier_run(self):
        self.assertNotEqual(0, self.main("--tier", "jvm", test_rc=3)[0])

    def test_gate_fails_when_a_tier_report_is_missing(self):
        self.write("o/jacoco-jvm.xml", LISTED)
        rc, _, diff = self.main("--gate")
        self.assertNotEqual(0, rc)
        diff.assert_not_called()

    def test_gate_hands_both_reports_to_diff_cover_without_running_tests(self):
        self.write("o/jacoco-jvm.xml", LISTED)
        self.write("o/jacoco-android.xml", LISTED)
        rc, measure, diff = self.main("--gate")
        self.assertEqual(0, rc)
        measure.assert_not_called()
        self.assertEqual(["o/jacoco-jvm.xml", "o/jacoco-android.xml"], diff.call_args.args[1])


class DownloadTest(unittest.TestCase):
    def test_falls_back_to_the_next_repository(self):
        ok = mock.MagicMock()
        ok.__enter__.return_value.read.return_value = b"jar"
        with mock.patch.object(cov.urllib.request, "urlopen", side_effect=[OSError("429"), ok]):
            self.assertEqual(b"jar", cov.download(["a", "b"]))

    def test_gives_up_after_the_last_round(self):
        with mock.patch.object(cov.urllib.request, "urlopen", side_effect=OSError("429")), \
                mock.patch.object(cov.time, "sleep"):
            with self.assertRaises(SystemExit):
                cov.download(["a"])


class RepoPathsTest(InTempDir):
    JVM = "kmp/src/jvmMain/kotlin/p/Foo.kt"
    ANDROID = "kmp/src/androidMain/kotlin/p/Foo.kt"

    def listed(self, android):
        for path in (self.JVM, self.ANDROID):
            self.write(path)
        self.write("r.xml", '<report><package name="p"><sourcefile name="Foo.kt">'
                            '<line nr="3" mi="0" ci="1"/></sourcefile></package></report>')
        cov.use_repo_paths("r.xml", android, cov.source_index())
        return [p for p in (self.JVM, self.ANDROID) if not cov.missing_from_reports([p], ["r.xml"])]

    def test_jvm_coverage_is_not_credited_to_the_android_file_of_the_same_name(self):
        self.assertEqual([self.JVM], self.listed(android=False))

    def test_android_coverage_is_not_credited_to_the_jvm_file_of_the_same_name(self):
        self.assertEqual([self.ANDROID], self.listed(android=True))


class SourcePatternTest(unittest.TestCase):
    def test_source_sets_without_bazel_targets_are_not_queried(self):
        self.assertIsNone(cov.SRC_ANY.match("kmp/src/iosTest/kotlin/p/A.kt"))
        self.assertIsNotNone(cov.SRC_ANY.match("kmp/src/businessTest/kotlin/p/A.kt"))


class ClassJarsTest(InTempDir):
    def test_pattern_matching_no_jar_is_fatal(self):
        with mock.patch.object(cov, "run", return_value=Namespace(returncode=0)):
            with self.assertRaises(SystemExit):
                cov.class_jars("bazel", [], [], [], ["bazel-bin/gone.jar"])

    def test_every_prebuilt_module_is_built_and_reported(self):
        bzl = (REPO / "kmp/modules.bzl").read_text()
        block = re.search(r"KMP_PREBUILT_MODULES = \{(.*?)\}", bzl, re.S).group(1)
        labels = re.findall(r':\s*"(//[^"]+)"', block)
        self.assertTrue(labels)
        for label in labels:
            pkg, _, name = label[2:].partition(":")
            name = name or pkg.rsplit("/", 1)[-1]
            self.assertIn(f"//{pkg}:{name}", cov.JVM_BUILDS)
            self.assertIn(f"bazel-bin/{pkg}/{name}.jar", cov.JVM_JARS)
        self.assertTrue(any(b.endswith(":stats_android") for b in cov.ANDROID_BUILDS))
        self.assertTrue(any(j.endswith("/stats_android.jar") for j in cov.ANDROID_JARS))


class ExecutableCodeTest(unittest.TestCase):
    def test_bodies_are_code(self):
        for src in ("fun a() { }", "fun a() = 1", "private suspend fun <T : Any> List<T>.a(\n  x: Int = 2,\n): Int {\n}",
                    "fun a(f: () -> Unit): (Int) -> String = TODO()", "class A {\n  init { println() }\n}",
                    "interface I {\n  fun a()\n  fun b() = 2\n}"):
            self.assertTrue(cov.has_executable_code(src), src)

    def test_declarations_are_not_code(self):
        for src in ("interface I {\n  fun a()\n  fun b(x: Int = 1): String\n}", "expect fun a(): Int",
                    "fun interface F {\n  fun run()\n}", "typealias A = Int", "// fun a() { }\n/* fun b() = 1 */",
                    'const val S = "fun a() { }"'):
            self.assertFalse(cov.has_executable_code(src), src)

    def test_jmh_sources_are_read_from_the_manifest(self):
        found = cov.jmh_sources(str(REPO / "kmp/modules_manifest.bzl"))
        self.assertTrue(found)
        for path in found:
            self.assertTrue((REPO / path).is_file(), path)


if __name__ == "__main__":
    unittest.main()
