import json, os, subprocess, glob, shutil, sys
def sh(*a): return subprocess.run(a, capture_output=True, text=True).stdout
flags = ["--config=ci", "--config=ios-sim"]
workspace = os.getcwd()
root = sh("bazel", "info", *flags, "execution_root").strip()
for shim in ["FoundationModelsShim"]:
    os.chdir(workspace)
    q = json.loads(sh("bazel", "aquery", *flags, "--output=jsonproto", "--include_param_files",
                      f'mnemonic("KotlinNativeCInterop", //kmp/ios:{shim}_cinterop)'))
    a = q["actions"][0]
    args = a["arguments"]
    env = dict(os.environ, **{e["key"]: e.get("value", "") for e in a.get("environmentVariables", [])})
    print("ARGS", args)
    os.chdir(root)
    maps = [x.split("=", 1)[1] for x in args if x.startswith("-fmodule-map-file=")]
    for m in maps:
        print("== modulemap", m); print(open(m).read())
    header = glob.glob(f"bazel-out/*fastbuild*/bin/kmp/ios/**/{shim}-Swift.h", recursive=True)
    print("headers", header)
    if header:
        print(open(header[0]).read()[-5000:])
    deffile = args[args.index("-def") + 1]
    base = []
    i = 0
    while i < len(args):
        if args[i] == "-compiler-option" and (args[i+1].startswith("-fmodule") ):
            i += 2; continue
        base.append(args[i]); i += 1
    def opt(*xs): return [y for x in xs for y in ("-compiler-option", x)]
    def run(name, argv):
        out = f"/tmp/{shim}-{name}.klib"
        argv = list(argv); argv[argv.index("-output") + 1] = out
        p = subprocess.run(argv, capture_output=True, text=True, env=env)
        print(f"##### {shim} {name}: exit {p.returncode} built={os.path.exists(out)}")
        print((p.stdout + p.stderr)[-3000:])
    run("as-is-verbose", [args[0], "--jvm_flag=-XX:-OmitStackTraceInFastThrow"] + args[1:] + ["-verbose"])
    run("modulemap-no-fmodules", base + opt(*[f"-fmodule-map-file={m}" for m in maps]))
    # A framework layout, which is what Gradle's -F cinterop sees.
    fw = f"/tmp/fw-{shim}/{shim}.framework"
    os.makedirs(fw + "/Headers", exist_ok=True); os.makedirs(fw + "/Modules", exist_ok=True)
    shutil.copy(header[0], f"{fw}/Headers/{shim}-Swift.h")
    open(fw + "/Modules/module.modulemap", "w").write(
        f'framework module {shim} {{\n  header "{shim}-Swift.h"\n  export *\n}}\n')
    run("framework", base + opt(f"-F/tmp/fw-{shim}"))
    run("framework-fmodules", base + opt(f"-F/tmp/fw-{shim}", "-fmodules"))
    d = f"/tmp/{shim}.def"
    pkg = {"PingShim": "shim.ping", "FoundationModelsShim": "shim.foundationmodels"}[shim]
    open(d, "w").write(f"language = Objective-C\nheaders = {os.path.abspath(header[0])}\npackage = {pkg}\n")
    h = list(base); h[h.index("-def") + 1] = d
    run("headers-fmodules", h + opt("-fmodules"))
    run("headers", h)
