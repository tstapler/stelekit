#!/usr/bin/env python3
"""Incremental coverage over the lines changed vs a base ref, with the tests run by Bazel.

Bazel counterpart of Gradle's `:kmp:diffCoverage` (kmp/build.gradle.kts): picks the test targets that
depend on the changed sources (bazel query rdeps), runs them with the JaCoCo agent attached, builds a
JaCoCo XML report over the Bazel-built module jars, then gates the changed lines with the same
diff-cover version and threshold.

Why not `bazel coverage`: rules_kotlin instruments each library jar at compile time, and kotlinc cannot
inline a function out of an instrumented jar (`Illegal LDC constant $jacocoData`, e.g. core's
PlatformLock.withLock inlined into //kmp/modules:persist). Attaching the agent leaves every compile
action, and its cache entry, untouched.

Usage: scripts/ci/bazel-diff-coverage.py [--base origin/main] [--threshold 80] [--out DIR]
                                         [--android] [--all-tests] [--mutation]
Env:   BAZEL (default `bazel`), BAZEL_FLAGS (extra flags), JACOCO_HOME (jar cache)
"""
import argparse
import glob
import hashlib
import os
import re
import shutil
import shlex
import subprocess
import sys
import urllib.request

JACOCO = "0.8.12"  # same as Gradle's jacoco toolVersion
JACOCO_JARS = {
    "agent": ("org.jacoco.agent", f"org.jacoco.agent-{JACOCO}-runtime.jar",
              "115e8e6e6593ca3a9892dfef695df4d487c706e59e71e64dc0ab95716ee02622"),
    "cli": ("org.jacoco.cli", f"org.jacoco.cli-{JACOCO}-nodeps.jar",
            "594c01125b84864a7fc5a9efab19b71b7de36b27346863f6d7cd0cd45400ceb0"),
}
PIT = "1.17.4"
PIT_JARS = {  # jar name -> (maven path, sha256); the same set the Gradle `pitest` configuration resolves
    f"pitest-{PIT}.jar": (f"org/pitest/pitest/{PIT}", "97082da0ae5283f564b3f51652c39f4f1d235eb3b019384d11eb5d4fc0e4219e"),
    f"pitest-entry-{PIT}.jar": (f"org/pitest/pitest-entry/{PIT}", "809c1cf0b83c14e5c5cdb8d70c2c231db24499243263e18474436e30c23657eb"),
    f"pitest-command-line-{PIT}.jar": (f"org/pitest/pitest-command-line/{PIT}", "a1785b9ec46daf34685b63b9702c1b94f052fa90d74cc1a84f20944894e34ccc"),
    f"pitest-html-report-{PIT}.jar": (f"org/pitest/pitest-html-report/{PIT}", "50882b3610de9bfaf1e2de62c101e4b41db8ebdca6caa836b55d05f362aa1eb9"),
    "commons-text-1.12.0.jar": ("org/apache/commons/commons-text/1.12.0", "de023257ff166044a56bd1aa9124e843cd05dac5806cc705a9311f3556d5a15f"),
    "commons-lang3-3.14.0.jar": ("org/apache/commons/commons-lang3/3.14.0", "7b96bf3ee68949abb5bc465559ac270e0551596fa34523fddf890ec418dde13c"),
}
SRC_ROOTS = [f"kmp/src/{s}/kotlin" for s in ("commonMain", "jvmCommonMain", "jvmMain", "androidMain")]
MAIN_SRC = re.compile(r"^kmp/src/(commonMain|jvmCommonMain|jvmMain|androidMain)/kotlin/.+\.kt$")
SRC_ANY = re.compile(r"^kmp/src/[A-Za-z]+/kotlin/.+\.kt$")


def run(cmd, **kw):
    print("+", " ".join(shlex.quote(c) for c in cmd), file=sys.stderr, flush=True)
    return subprocess.run(cmd, text=True, **kw)


def out(cmd):
    r = subprocess.run(cmd, text=True, capture_output=True)
    if r.returncode != 0:
        # Fail closed: a failed git call must not look like "nothing changed".
        sys.exit(f"{' '.join(cmd)} failed ({r.returncode}): {r.stderr.strip()}")
    return [l for l in r.stdout.splitlines() if l.strip()]


def changed_files(base):
    mb = out(["git", "merge-base", "HEAD", base])[0]
    return sorted(set(out(["git", "diff", "--name-only", "--diff-filter=ACMR", mb]) +
                      out(["git", "ls-files", "--others", "--exclude-standard"])))


def label(path):
    d = os.path.dirname(path)
    while d and not os.path.exists(os.path.join(d, "BUILD.bazel")):
        d = os.path.dirname(d)
    return f"//{d}:{os.path.relpath(path, d)}" if d else None


def is_android(target):
    return "androidUnitTest" in target or "androidApp" in target


def test_targets(bazel, files, android):
    labels = [l for l in map(label, files) if l]
    if not labels:
        return []
    q = f'kind(".*_test", rdeps(//kmp/..., set({" ".join(labels)})))'
    res = out([bazel, "query", "--keep_going", "--output=label", q])
    return sorted(t for t in res if is_android(t) == android and "detekt" not in t)


def fetch_pinned(home, name, maven_dir, sha):
    dst = os.path.join(home, name)
    if not os.path.isfile(dst):
        os.makedirs(home, exist_ok=True)
        with urllib.request.urlopen(f"https://repo1.maven.org/maven2/{maven_dir}/{name}", timeout=60) as r, \
                open(dst, "wb") as f:
            f.write(r.read())
    if hashlib.sha256(open(dst, "rb").read()).hexdigest() != sha:
        sys.exit(f"{dst}: sha256 mismatch")
    return dst


def fetch_jacoco(home):
    return {key: fetch_pinned(home, name, f"org/jacoco/{artifact}/{JACOCO}", sha)
            for key, (artifact, name, sha) in JACOCO_JARS.items()}


def run_tests(bazel, flags, targets, agent, exec_file, extra, android):
    # The agent writes outside the sandbox's private /tmp; Robolectric loads app classes through its own
    # classloader, so no-location classes must be recorded (same as the Gradle task).
    opts = f"destfile={exec_file},append=true,includes=dev.stapler.*"
    if android:
        opts += ",inclnolocationclasses=true,excludes=jdk.internal.*"
    cmd = [bazel, "test", *flags, *extra, "--build_tests_only", "--keep_going", "--nocache_test_results",
           f"--sandbox_writable_path={os.path.dirname(exec_file)}",
           f"--test_env=JAVA_TOOL_OPTIONS=-javaagent:{agent}={opts}", "--test_output=errors", *targets]
    return run(cmd).returncode


def class_jars(bazel, flags, builds, extra, patterns):
    if run([bazel, "build", *flags, *extra, *builds]).returncode:
        sys.exit("building the classes to report on failed")
    skip = ("-kt.jar", ".abi.jar", "_tests.jar", "-src.jar")
    found = [j for pat in patterns for j in sorted(glob.glob(pat)) if not j.endswith(skip)]
    return [x for j in found for x in ("--classfiles", j)]


def report_xml(cli, exec_file, classfiles, xml):
    cmd = ["java", "-jar", cli, "report", exec_file, *classfiles,
           *[x for r in SRC_ROOTS for x in ("--sourcefiles", r)], "--xml", xml]
    if run(cmd).returncode:
        sys.exit("jacoco report failed")


def measure(a, bazel, flags, jac, src_files, android):
    if a.all_tests:
        targets = (["//kmp/src/androidUnitTest/kotlin:android_unit_tests"] if android
                   else ["//kmp:jvm_tests", "//kmp:business_tests"])
    else:
        targets = test_targets(bazel, src_files, android)
    tier = "android" if android else "jvm"
    print(f"{tier} test targets: {targets}", file=sys.stderr)
    if not targets:
        return None, 0
    exec_dir = os.path.abspath(os.path.join(a.out, "exec"))
    os.makedirs(exec_dir, exist_ok=True)
    exec_file = os.path.join(exec_dir, f"{tier}.exec")
    if os.path.exists(exec_file):
        os.remove(exec_file)
    cfg = ["--config=android"] if android else [
        "--sandbox_add_mount_pair=/tmp/.X11-unix", "--test_env=DISPLAY", "--test_env=XAUTHORITY"]
    rc = run_tests(bazel, flags, targets, jac["agent"], exec_file, cfg, android)
    if not os.path.isfile(exec_file):
        print(f"no {tier} execution data (bazel test exit {rc})", file=sys.stderr)
        return None, rc
    if android:
        builds = ["//kmp/src/androidMain/kotlin:android_main"]
        pats = ["bazel-bin/kmp/src/androidMain/kotlin/libandroid_main.jar"]
        build_cfg = cfg
    else:
        builds = ["//kmp/src/jvmMain/kotlin:jvm_main_lib"]
        pats = ["bazel-bin/kmp/modules/*.jar", "bazel-bin/kmp/src/jvmMain/kotlin/jvm_main_lib.jar"]
        build_cfg = []
    xml = os.path.join(a.out, f"jacoco-{tier}.xml")
    report_xml(jac["cli"], exec_file, class_jars(bazel, flags, builds, build_cfg, pats), xml)
    return xml, rc


def package_of(path):
    with open(path) as f:
        for line in f:
            if line.startswith("package "):
                return line[8:].strip()
    return None


def relevant_tests(main_classes, changed_tests):
    """Test classes tied to the changed code, same rule as Gradle's TestRelevance (name, package, `<Stem>*Test`)."""
    stems = {c.rsplit(".", 1)[-1] for c in main_classes}
    pkgs = {c.rsplit(".", 1)[0] for c in main_classes}
    word = re.compile(r"\b(" + "|".join(map(re.escape, stems)) + r")\b") if stems else None
    found = {}
    for path in glob.glob("kmp/src/*Test/kotlin/**/*.kt", recursive=True):
        if "/androidUnitTest/" in path:
            continue
        pkg, name = package_of(path), os.path.basename(path)[:-3]
        if not pkg or not name.endswith("Test"):
            continue
        if path in changed_tests or pkg in pkgs or any(name.startswith(x) for x in stems) \
                or (word and word.search(open(path).read())):
            found[f"{pkg}.{name}"] = path
    return found


def test_classpath(target):
    """Runtime classpath entries from a Bazel test launcher script (kt_jvm_test has no _deploy.jar)."""
    pkg, name = target[2:].split(":")
    launcher = os.path.join("bazel-bin", pkg, name)
    root = os.path.abspath(f"{launcher}.runfiles/_main")
    if not os.path.isfile(launcher):
        return []
    with open(launcher) as f:
        line = next((l for l in f if l.startswith("  CLASSPATH=${RUNPATH}")), None)
    if line is None:
        return []
    entries = line.strip()[len("CLASSPATH="):].split(":")
    return [os.path.realpath(e.replace("${RUNPATH}", root + "/")) for e in entries]


def mutation(a, bazel, flags, files, jvm_targets):
    main_jvm = [f for f in files if MAIN_SRC.match(f) and "/androidMain/" not in f]
    classes = [f"{package_of(f)}.{os.path.basename(f)[:-3]}" for f in main_jvm if package_of(f)]
    changed_tests = {f for f in files if re.match(r"^kmp/src/(commonTest|businessTest|jvmTest)/kotlin/.+\.kt$", f)}
    tests = relevant_tests(classes, changed_tests)
    # Only classes some JVM test relates to: PIT scores the rest 0% on a pool that never runs them.
    targets = [c for c in classes if relevant_tests([c], set())]
    cap = int(os.environ.get("MUTATE_MAX_CLASSES", "40"))
    if not targets or not tests or len(targets) > cap:
        print(f"mutation: skipped ({len(targets)} target classes, {len(tests)} tests, cap {cap})")
        return 0
    home = os.environ.get("JACOCO_HOME", os.path.expanduser("~/.cache/stelekit/jacoco"))
    pit = [fetch_pinned(home, n, d, sha) for n, (d, sha) in PIT_JARS.items()]
    cp = list(dict.fromkeys(e for t in jvm_targets for e in test_classpath(t) if os.path.exists(e)))
    classes_dir = os.path.abspath(os.path.join(a.out, "pit-classes"))
    shutil.rmtree(classes_dir, ignore_errors=True)
    os.makedirs(classes_dir)
    # PIT only mutates and scans test classes in directories, not jars.
    for jar in cp:
        if "/bin/kmp/" in jar and jar.endswith(".jar"):
            subprocess.run(["unzip", "-qo", jar, "-d", classes_dir], check=False)
    report = os.path.abspath(os.path.join(a.out, "pitest"))
    props = {"stelekit.sq.file": "kmp/src/commonMain/sqldelight/dev/stapler/stelekit/db/SteleDatabase.sq",
             "stelekit.appkt.file": "kmp/src/commonMain/kotlin/dev/stapler/stelekit/ui/App.kt",
             "stelekit.ui.dir": "kmp/src/commonMain/kotlin/dev/stapler/stelekit/ui"}
    jvm_args = ",".join(["-Xmx2g"] + [f"-D{k}={os.path.abspath(v)}" for k, v in props.items()])
    cmd = ["java", "-cp", ":".join(pit), "org.pitest.mutationtest.commandline.MutationCoverageReport",
           "--reportDir", report, "--targetClasses", ",".join(f"{c}*" for c in targets),
           "--excludedClasses", "*Test,*Test$*,*TestFixtures*,*.testsupport.*,*ComposableSingletons*",
           "--targetTests", ",".join(f"{c}*" for c in tests),
           "--sourceDirs", ",".join(os.path.abspath(r) for r in SRC_ROOTS if os.path.isdir(r)),
           "--classPath", ",".join([classes_dir] + cp), "--mutableCodePaths", classes_dir,
           "--outputFormats", "HTML,XML", "--timestampedReports", "false", "--threads", "4",
           "--timeoutConst", "2000", "--timeoutFactor", "1.25", "--maxMutationsPerClass",
           os.environ.get("MUTATE_MAX_PER_CLASS", "50"), "--mutationThreshold", "0",
           "--failWhenNoMutations", "false", "--jvmArgs", jvm_args]
    # Report-only: PIT scores whole classes, so a one-line change is judged on mutants it never touched.
    return run(["timeout", os.environ.get("MUTATE_TIMEOUT", "25m")] + cmd).returncode


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default="origin/main")
    ap.add_argument("--threshold", default="80")
    ap.add_argument("--out", default="bazel-diff-coverage")
    ap.add_argument("--android", action="store_true", help="also run the Robolectric tests (--config=android)")
    ap.add_argument("--mutation", action="store_true", help="then run PIT on the changed classes (report-only)")
    ap.add_argument("--all-tests", action="store_true", help="skip selection, run the whole suites")
    a = ap.parse_args()
    bazel = os.environ.get("BAZEL", "bazel")
    flags = shlex.split(os.environ.get("BAZEL_FLAGS", ""))
    os.makedirs(a.out, exist_ok=True)

    files = changed_files(a.base)
    main_changed = [f for f in files if MAIN_SRC.match(f)]
    print(f"changed main sources vs {a.base}: {len(main_changed)}", file=sys.stderr)
    if not main_changed:
        print("nothing to gate (no changed main sources)")
        return 0

    jac = fetch_jacoco(os.environ.get("JACOCO_HOME", os.path.expanduser("~/.cache/stelekit/jacoco")))
    src_files = [f for f in files if SRC_ANY.match(f)]
    reports, test_rc = [], 0
    for android in ([False, True] if a.android else [False]):
        xml, rc = measure(a, bazel, flags, jac, src_files, android)
        test_rc |= rc
        if xml:
            reports.append(xml)
    if not reports:
        print("no test target depends on the changed sources: nothing measured, nothing to gate")
        return 0

    cmd = ["uvx", "--from", "diff-cover==10.6.0", "diff-cover", *reports,
           "--compare-branch", a.base, "--fail-under", a.threshold, "--include-untracked",
           "--include", "kmp/src/*Main/kotlin/**/*.kt", "--show-uncovered",
           "--format", f"markdown:{a.out}/diff-coverage.md,html:{a.out}/index.html",
           "--src-roots", *SRC_ROOTS]
    rc = run(cmd).returncode
    if a.mutation:
        mrc = mutation(a, bazel, flags, files, test_targets(bazel, src_files, False))
        print(f"mutation: PIT exit {mrc} (report only, see {a.out}/pitest)", file=sys.stderr)
    if test_rc:
        print(f"note: bazel test exited {test_rc} (failing tests); the test jobs own that", file=sys.stderr)
    return rc


if __name__ == "__main__":
    sys.exit(main())
