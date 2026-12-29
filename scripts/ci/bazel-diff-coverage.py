#!/usr/bin/env python3
"""Incremental coverage over the lines changed vs a base ref, with the tests run by Bazel.

Picks the test targets that depend on the changed sources (bazel query rdeps), runs them with the JaCoCo
agent attached, builds a JaCoCo XML report over the Bazel-built main jars, then gates the changed lines
with diff-cover. CI runs the two test tiers (--tier) in parallel jobs and a third job gates their XML
(--gate); a change to a core file selects nearly every test, too slow to run back to back. Fails closed: changed code no test reaches counts as 0%, and failing
tests, a selected tier without execution data, or a changed file missing from the report fail the run.

Why not `bazel coverage`: rules_kotlin instruments each library jar at compile time, and kotlinc cannot
inline a function out of an instrumented jar (`Illegal LDC constant $jacocoData`, e.g. core's
PlatformLock.withLock inlined into //kmp/modules:persist). Attaching the agent leaves every compile
action, and its cache entry, untouched.

--baseline --tier T is the nightly's mode (coverage-run.sh): every test target of the tier, no diff, and
JaCoCo's own XML (jacoco-T.xml) instead of the repo-path rewrite diff-cover needs. --fetch-only stops
after loading and analysis, which downloads every external repository the tier needs, so CI can retry a
refused download without repeating tests.

Usage: scripts/ci/bazel-diff-coverage.py [--base origin/main] [--threshold 80] [--out DIR]
                                         [--android] [--baseline [--fetch-only]] [--tier jvm|android | --gate | --mutation]
Env:   BAZEL (default `bazel`), BAZEL_FLAGS (extra flags), BAZEL_ANDROID_FLAGS (after --config=android),
       JACOCO_HOME (jar cache)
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
import tempfile
import time
import urllib.request
import xml.etree.ElementTree as ET

JACOCO = "0.8.12"
JACOCO_JARS = {
    "agent": ("org.jacoco.agent", f"org.jacoco.agent-{JACOCO}-runtime.jar",
              "115e8e6e6593ca3a9892dfef695df4d487c706e59e71e64dc0ab95716ee02622"),
    "cli": ("org.jacoco.cli", f"org.jacoco.cli-{JACOCO}-nodeps.jar",
            "594c01125b84864a7fc5a9efab19b71b7de36b27346863f6d7cd0cd45400ceb0"),
}
# Google's mirror first: repo1 rate-limits (429) shared CI egress. Downloads are checked against a sha256.
MAVEN_REPOS = ["https://maven-central.storage-download.googleapis.com/maven2", "https://repo1.maven.org/maven2"]
PIT = "1.17.4"
PIT_JARS = {  # jar name -> (maven path, sha256)
    f"pitest-{PIT}.jar": (f"org/pitest/pitest/{PIT}", "97082da0ae5283f564b3f51652c39f4f1d235eb3b019384d11eb5d4fc0e4219e"),
    f"pitest-entry-{PIT}.jar": (f"org/pitest/pitest-entry/{PIT}", "809c1cf0b83c14e5c5cdb8d70c2c231db24499243263e18474436e30c23657eb"),
    f"pitest-command-line-{PIT}.jar": (f"org/pitest/pitest-command-line/{PIT}", "a1785b9ec46daf34685b63b9702c1b94f052fa90d74cc1a84f20944894e34ccc"),
    f"pitest-html-report-{PIT}.jar": (f"org/pitest/pitest-html-report/{PIT}", "50882b3610de9bfaf1e2de62c101e4b41db8ebdca6caa836b55d05f362aa1eb9"),
    "commons-text-1.12.0.jar": ("org/apache/commons/commons-text/1.12.0", "de023257ff166044a56bd1aa9124e843cd05dac5806cc705a9311f3556d5a15f"),
    "commons-lang3-3.14.0.jar": ("org/apache/commons/commons-lang3/3.14.0", "7b96bf3ee68949abb5bc465559ac270e0551596fa34523fddf890ec418dde13c"),
}
SRC_ROOTS = [f"kmp/src/{s}/kotlin" for s in ("commonMain", "jvmCommonMain", "jvmMain", "androidMain")]
MAIN_SRC = re.compile(r"^kmp/src/(commonMain|jvmCommonMain|jvmMain|androidMain)/kotlin/.+\.kt$")
# Source sets a Bazel test can depend on; iosTest etc. have no targets and would fail the rdeps query.
SRC_ANY = re.compile(r"^kmp/src/(commonMain|jvmCommonMain|jvmMain|androidMain|commonTest|businessTest|jvmTest"
                     r"|androidUnitTest)/kotlin/.+\.kt$")
# commonTest on Android: `manual` so the PR gate skips it, so the baseline has to name it.
ANDROID_MANUAL_TESTS = ["//kmp/src/androidUnitTest/kotlin:common_tests"]
STATS = "kmp/src/commonMain/kotlin/dev/stapler/stelekit/stats"
# Every target that compiles main sources, and where its class jars land. A pattern matching nothing is fatal.
JVM_BUILDS = ["//kmp/src/jvmMain/kotlin:jvm_main_lib", "//kmp/src/jvmMain/kotlin:mermaid_lib", f"//{STATS}:stats"]
JVM_JARS = ["bazel-bin/kmp/modules/*.jar", "bazel-bin/kmp/src/jvmMain/kotlin/jvm_main_lib.jar",
            "bazel-bin/kmp/src/jvmMain/kotlin/mermaid_lib.jar", f"bazel-bin/{STATS}/stats.jar"]
ANDROID_BUILDS = ["//kmp/src/androidMain/kotlin:android_main", f"//{STATS}:stats_android"]
ANDROID_JARS = ["bazel-bin/kmp/src/androidMain/kotlin/libandroid_main.jar", f"bazel-bin/{STATS}/stats_android.jar"]


def run(cmd, **kw):
    print("+", " ".join(shlex.quote(c) for c in cmd), file=sys.stderr, flush=True)
    return subprocess.run(cmd, text=True, **kw)


def out(cmd):
    r = subprocess.run(cmd, text=True, capture_output=True)
    if r.returncode != 0:
        # Fail closed: a failed git call must not look like "nothing changed".
        sys.exit(f"{' '.join(cmd)} failed ({r.returncode}): {r.stderr.strip()}")
    sep = "\0" if "-z" in cmd else "\n"
    return [l for l in r.stdout.split(sep) if l.strip()]


def changed_files(base):
    # -z: without it git quotes non-ASCII paths, which then match no source pattern and skip the gate.
    mb = out(["git", "merge-base", "HEAD", base])[0]
    return sorted(set(out(["git", "diff", "-z", "--name-only", "--diff-filter=ACMR", mb]) +
                      out(["git", "ls-files", "-z", "--others", "--exclude-standard"])))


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
    quoted = " ".join(f'"{l}"' for l in labels)
    tests = f'kind(".*_test", rdeps(//kmp/..., set({quoted})))'
    # `manual` tests need a device or a quiet machine; they would fail the gate for reasons unrelated to the change.
    q = f'{tests} except attr(tags, "\\bmanual\\b", {tests})'
    res = out([bazel, "query", "--keep_going", "--output=label", q])
    return sorted(t for t in res if is_android(t) == android and "detekt" not in t)


def all_test_targets(bazel, android):
    """Every JVM or Android unit test target of the app; `manual` ones (benchmarks, devices) only if listed above."""
    tests = 'kind("(kt_jvm|android_local)_test rule", //kmp/... + //androidApp/...)'
    res = out([bazel, "query", "--output=label", f'{tests} except attr(tags, "\\bmanual\\b", {tests})'])
    found = [t for t in res if is_android(t) == android] + (ANDROID_MANUAL_TESTS if android else [])
    if not found:
        sys.exit("FAIL: the query found no test target")
    return sorted(found)


def download(urls, rounds=3):
    for attempt in range(rounds):
        for url in urls:
            try:
                with urllib.request.urlopen(url, timeout=60) as r:
                    return r.read()
            except OSError as e:
                error = f"{url}: {e}"
                print(error, file=sys.stderr)
        if attempt < rounds - 1:
            time.sleep(10 * (attempt + 1))
    sys.exit(f"download failed: {error}")


def fetch_pinned(home, name, maven_dir, sha):
    dst = os.path.join(home, name)
    if not os.path.isfile(dst):
        os.makedirs(home, exist_ok=True)
        data = download([f"{repo}/{maven_dir}/{name}" for repo in MAVEN_REPOS])
        with open(dst, "wb") as f:
            f.write(data)
    if hashlib.sha256(open(dst, "rb").read()).hexdigest() != sha:
        sys.exit(f"{dst}: sha256 mismatch")
    return dst


def throwaway_home():
    """An empty user.home under TMPDIR for tests, so they cannot touch the real one (~/.stelekit)."""
    # Short prefix: tests put Unix sockets under user.home, and their paths are limited to ~108 bytes.
    return tempfile.TemporaryDirectory(prefix="slk-", ignore_cleanup_errors=True)


def fetch_jacoco(home):
    return {key: fetch_pinned(home, name, f"org/jacoco/{artifact}/{JACOCO}", sha)
            for key, (artifact, name, sha) in JACOCO_JARS.items()}


def run_tests(bazel, flags, targets, agent, exec_file, extra, android):
    # The agent writes outside the sandbox's private /tmp; Robolectric loads app classes through its own
    # classloader, so no-location classes must be recorded (same as the Gradle task).
    opts = f"destfile={exec_file},append=true,includes=dev.stapler.*"
    if android:
        opts += ",inclnolocationclasses=true,excludes=jdk.internal.*"
    # Tests create graphs under user.home (DesktopFileSystem rejects paths outside it), and the
    # linux-sandbox mounts the real one read-only.
    with throwaway_home() as home:
        cmd = [bazel, "test", *flags, *extra, "--build_tests_only", "--keep_going", "--nocache_test_results",
               "--flaky_test_attempts=3",
               f"--sandbox_writable_path={os.path.dirname(exec_file)}", f"--sandbox_writable_path={home}",
               f"--test_env=HOME={home}",
               f"--test_env=JAVA_TOOL_OPTIONS=-javaagent:{agent}={opts} -Duser.home={home}",
               "--test_output=errors", *targets]
        return run(cmd).returncode


def class_jars(bazel, flags, builds, extra, patterns):
    if run([bazel, "build", *flags, *extra, *builds]).returncode:
        sys.exit("building the classes to report on failed")
    skip = ("-kt.jar", ".abi.jar", "_tests.jar", "-src.jar")
    found = []
    for pat in patterns:
        jars = [j for j in sorted(glob.glob(pat)) if not j.endswith(skip)]
        if not jars:
            sys.exit(f"no class jar matches {pat}")
        found += jars
    return [x for j in found for x in ("--classfiles", j)]


def report_xml(cli, exec_files, classfiles, xml):
    cmd = ["java", "-jar", cli, "report", *exec_files, *classfiles,
           *[x for r in SRC_ROOTS for x in ("--sourcefiles", r)], "--xml", xml]
    if run(cmd).returncode:
        sys.exit("jacoco report failed")


def tier_applies(main_changed, android):
    """Whether the tier compiles any of the changed main sources."""
    skip = "kmp/src/jvmMain/" if android else "kmp/src/androidMain/"
    return any(not f.startswith(skip) for f in main_changed)


def tier_flags(android):
    if android:
        return ["--config=android", *shlex.split(os.environ.get("BAZEL_ANDROID_FLAGS", ""))]
    return ["--sandbox_add_mount_pair=/tmp/.X11-unix", "--test_env=DISPLAY", "--test_env=XAUTHORITY"]


def fetch_repositories(bazel, flags, android):
    """Analyses everything a baseline tier builds, without running an action. Returns Bazel's exit code."""
    targets = all_test_targets(bazel, android) + (ANDROID_BUILDS if android else JVM_BUILDS)
    return run([bazel, "build", "--nobuild", *flags, *tier_flags(android), *targets]).returncode


def measure(a, bazel, flags, jac, src_files, android):
    """Returns (JaCoCo XML, bazel test exit code). No selected tests still yields a report, at 0%."""
    targets = all_test_targets(bazel, android) if a.baseline else test_targets(bazel, src_files, android)
    tier = "android" if android else "jvm"
    print(f"{tier} test targets: {targets}", file=sys.stderr)
    exec_dir = os.path.abspath(os.path.join(a.out, "exec"))
    os.makedirs(exec_dir, exist_ok=True)
    exec_file = os.path.join(exec_dir, f"{tier}.exec")
    if os.path.exists(exec_file):
        os.remove(exec_file)
    cfg = tier_flags(android)
    rc, exec_files = 0, []
    if targets:
        rc = run_tests(bazel, flags, targets, jac["agent"], exec_file, cfg, android)
        if not os.path.isfile(exec_file) or not os.path.getsize(exec_file):
            sys.exit(f"FAIL: {tier} tests selected but no execution data (bazel test exit {rc})")
        exec_files = [exec_file]
    xml = os.path.join(a.out, f"jacoco-{tier}.xml")
    builds, pats = (ANDROID_BUILDS, ANDROID_JARS) if android else (JVM_BUILDS, JVM_JARS)
    report_xml(jac["cli"], exec_files, class_jars(bazel, flags, builds, cfg if android else [], pats), xml)
    if not a.baseline:
        use_repo_paths(xml, android, source_index())
    return xml, rc


# Comments and literals, so that a `fun` or brace inside them is not read as code.
NOT_CODE = re.compile("|".join([
    r"//[^\n]*", r"/\*.*?\*/", r'""".*?"""',
    r'"(?:\\.|[^"\\\n])*"', r"'(?:\\.|[^'\\\n])+'",
]), re.S)


def has_executable_code(source):
    """True if the Kotlin source has a function body or init block, so JaCoCo must list the file.

    Errs towards False: files with only property initializers are not detected.
    """
    code = NOT_CODE.sub(" ", source)
    if re.search(r"\binit\s*\{", code):
        return True
    for m in re.finditer(r"\bfun\b(?!\s+interface\b)[^({=\n]*(?:<[^\n]*?>[^({=\n]*)?\(", code):
        i, depth = m.end(), 1
        while i < len(code) and depth:
            depth += {"(": 1, ")": -1}.get(code[i], 0)
            i += 1
        while i < len(code):
            c = code[i]
            if depth == 0 and c in "{=":
                return True
            if depth == 0 and (c in "};" or (c == "\n" and not code[i:].lstrip().startswith(("{", "=", ":")))):
                break
            if c in "(<":
                depth += 1
            elif c == ")" or (c == ">" and code[i - 1] != "-"):
                depth -= 1
            i += 1
    return False


def package_path(source):
    m = re.search(r"^package\s+([\w.`]+)", source, re.M)
    return m.group(1).replace("`", "").replace(".", "/") if m else ""


def source_index():
    """(package path, file name), which is all JaCoCo records -> the main sources it can stand for."""
    index = {}
    for root in SRC_ROOTS:
        for path in glob.glob(f"{root}/**/*.kt", recursive=True):
            with open(path, encoding="utf-8") as f:
                index.setdefault((package_path(f.read()), os.path.basename(path)), []).append(path)
    return index


def use_repo_paths(xml, android, index):
    """Rewrites the report to name files relative to kmp/src, keeping only source sets the tier compiles.

    Otherwise diff-cover credits jvmMain/p/Foo.kt coverage to androidMain/p/Foo.kt, and vice versa.
    """
    other = "kmp/src/jvmMain/" if android else "kmp/src/androidMain/"
    report, packages = ET.Element("report", name="repo-paths"), {}
    for package in ET.parse(xml).getroot().iter("package"):
        for source in package.findall("sourcefile"):
            for path in index.get((package.get("name"), source.get("name")), []):
                if path.startswith(other):
                    continue
                directory = os.path.relpath(os.path.dirname(path), "kmp/src")
                if directory not in packages:
                    packages[directory] = ET.SubElement(report, "package", name=directory)
                packages[directory].append(source)
    ET.ElementTree(report).write(xml, encoding="utf-8", xml_declaration=True)


def jmh_sources(manifest="kmp/modules_manifest.bzl"):
    """JMH benchmarks, which no test target compiles: the module manifest's `jmh` entry."""
    if not os.path.isfile(manifest):
        return set()
    with open(manifest, encoding="utf-8") as f:
        m = re.search(r'"jmh":\s*\{.*?"srcs":\s*\[(.*?)\]', f.read(), re.S)
    return {f"kmp/src/{p}" for p in re.findall(r'"([^"]+)"', m.group(1))} if m else set()


def missing_from_reports(main_changed, reports):
    """Changed files with executable code that no report lists: diff-cover would silently skip them."""
    listed = {f"kmp/src/{p.get('name')}/{s.get('name')}"
              for xml in reports for p in ET.parse(xml).getroot().iter("package")
              for s in p.findall("sourcefile")}
    exempt = jmh_sources()
    missing = []
    for path in main_changed:
        with open(path, encoding="utf-8") as f:
            source = f.read()
        if path in exempt or not has_executable_code(source):
            continue
        if path not in listed:
            missing.append(path)
    return missing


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
    # PIT runs the tests unsandboxed, so it needs the throwaway home too.
    with throwaway_home() as test_home:
        cmd[cmd.index("--jvmArgs") + 1] += f",-Duser.home={test_home}"
        env = {k: v for k, v in os.environ.items() if not k.startswith("XDG_")}
        env["HOME"] = test_home
        # Report-only: PIT scores whole classes, so a one-line change is judged on mutants it never touched.
        return run(["timeout", os.environ.get("MUTATE_TIMEOUT", "25m")] + cmd, env=env).returncode


def diff_cover(a, reports):
    cmd = ["uvx", "--from", "diff-cover==10.6.0", "diff-cover", *reports,
           "--compare-branch", a.base, "--fail-under", a.threshold, "--include-untracked",
           "--include", "kmp/src/*Main/kotlin/**/*.kt", "--show-uncovered",
           "--format", f"markdown:{a.out}/diff-coverage.md,html:{a.out}/index.html",
           "--src-roots", "kmp/src"]
    # diff-cover runs its own git commands, which must not quote non-ASCII paths either.
    n = int(os.environ.get("GIT_CONFIG_COUNT", "0"))
    env = {**os.environ, "GIT_CONFIG_COUNT": str(n + 1),
           f"GIT_CONFIG_KEY_{n}": "core.quotepath", f"GIT_CONFIG_VALUE_{n}": "false"}
    return run(cmd, env=env).returncode


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default="origin/main")
    ap.add_argument("--threshold", default="80")
    ap.add_argument("--out", default="bazel-diff-coverage")
    ap.add_argument("--android", action="store_true", help="also run the Robolectric tests (--config=android)")
    mode = ap.add_mutually_exclusive_group()
    mode.add_argument("--tier", choices=["jvm", "android"], help="only run this tier's tests and write its XML")
    mode.add_argument("--gate", action="store_true", help="only gate the XML that both --tier runs left in --out")
    mode.add_argument("--mutation", action="store_true", help="only run PIT on the changed classes (report-only)")
    ap.add_argument("--baseline", action="store_true", help="with --tier: run every test, report whole-tree coverage")
    ap.add_argument("--fetch-only", action="store_true",
                    help="with --baseline: only download the external repositories the tier needs")
    a = ap.parse_args()
    if a.baseline and not a.tier:
        ap.error("--baseline needs --tier")
    if a.fetch_only and not a.baseline:
        ap.error("--fetch-only needs --baseline")
    bazel = os.environ.get("BAZEL", "bazel")
    flags = shlex.split(os.environ.get("BAZEL_FLAGS", ""))
    if a.fetch_only:
        return fetch_repositories(bazel, flags, a.tier == "android")
    os.makedirs(a.out, exist_ok=True)
    jacoco_home = os.environ.get("JACOCO_HOME", os.path.expanduser("~/.cache/stelekit/jacoco"))

    if a.baseline:
        _, rc = measure(a, bazel, flags, fetch_jacoco(jacoco_home), [], a.tier == "android")
        if rc:
            print(f"FAIL: bazel test exited {rc}", file=sys.stderr)
        return rc

    files = changed_files(a.base)
    main_changed = [f for f in files if MAIN_SRC.match(f)]
    print(f"changed main sources vs {a.base}: {len(main_changed)}", file=sys.stderr)
    if not main_changed:
        print("nothing to gate (no changed main sources)")
        return 0

    src_files = [f for f in files if SRC_ANY.match(f)]
    if a.mutation:
        targets = test_targets(bazel, src_files, False)
        # PIT takes its classpath from the built test launchers.
        if targets and run([bazel, "build", *flags, *targets]).returncode:
            sys.exit("building the tests for PIT failed")
        mrc = mutation(a, bazel, flags, files, targets)
        print(f"mutation: PIT exit {mrc} (report only, see {a.out}/pitest)", file=sys.stderr)
        return 0

    tiers = [a.tier] if a.tier else ["jvm", "android"] if a.android or a.gate else ["jvm"]
    tiers = [t for t in tiers if tier_applies(main_changed, t == "android")]
    reports, test_rc = [], 0
    if a.gate:
        reports = [os.path.join(a.out, f"jacoco-{t}.xml") for t in tiers]
        absent = [r for r in reports if not os.path.isfile(r)]
        if absent:
            print(f"FAIL: missing coverage report(s): {', '.join(absent)}", file=sys.stderr)
            return 1
    elif tiers:
        jac = fetch_jacoco(jacoco_home)
        for tier in tiers:
            xml, rc = measure(a, bazel, flags, jac, src_files, tier == "android")
            test_rc |= rc
            reports.append(xml)

    rc = 0
    if not a.tier:
        missing = missing_from_reports(main_changed, reports)
        for path in missing:
            has_android = a.android or a.gate or "/androidMain/" not in path
            print(f"FAIL: {path} has code but is in no coverage report"
                  + ("" if has_android else " (pass --android)"), file=sys.stderr)
        rc = diff_cover(a, reports) if reports else 0
        rc = rc or int(bool(missing))
    if test_rc:
        print(f"FAIL: bazel test exited {test_rc}", file=sys.stderr)
    return rc or int(bool(test_rc))


if __name__ == "__main__":
    sys.exit(main())
