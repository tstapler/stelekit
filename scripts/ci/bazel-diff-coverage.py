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
                                         [--android] [--all-tests]
Env:   BAZEL (default `bazel`), BAZEL_FLAGS (extra flags), JACOCO_HOME (jar cache)
"""
import argparse
import glob
import hashlib
import os
import re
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
    return sorted(t for t in res if is_android(t) == android)


def fetch_jacoco(home):
    paths = {}
    for key, (artifact, name, sha) in JACOCO_JARS.items():
        dst = os.path.join(home, name)
        if not os.path.isfile(dst):
            os.makedirs(home, exist_ok=True)
            url = f"https://repo1.maven.org/maven2/org/jacoco/{artifact}/{JACOCO}/{name}"
            with urllib.request.urlopen(url, timeout=60) as r, open(dst, "wb") as f:
                f.write(r.read())
        if hashlib.sha256(open(dst, "rb").read()).hexdigest() != sha:
            sys.exit(f"{dst}: sha256 mismatch")
        paths[key] = dst
    return paths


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


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default="origin/main")
    ap.add_argument("--threshold", default="80")
    ap.add_argument("--out", default="bazel-diff-coverage")
    ap.add_argument("--android", action="store_true", help="also run the Robolectric tests (--config=android)")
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
    if test_rc:
        print(f"note: bazel test exited {test_rc} (failing tests); the test jobs own that", file=sys.stderr)
    return rc


if __name__ == "__main__":
    sys.exit(main())
