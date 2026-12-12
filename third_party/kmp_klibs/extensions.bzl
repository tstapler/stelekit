"""Downloads the wasmJs klibs recorded in wasmjs.lock.json as @kmp_wasm//:compile, //:link,
//:test_compile and //:test_link, and each iOS target's klibs as the kt_native_import targets
listed in @kmp_ios_sim//:deps.bzl, @kmp_ios_device//:deps.bzl and @kmp_ios_x64//:deps.bzl.

wasmjs.deps.json and ios.deps.json list the direct dependencies. After changing
one, regenerate the locks:
scripts/ci/check-klib-lock.sh --write
"""

load("@bazel_tools//tools/build_defs/repo:http.bzl", "http_archive", "http_file")

def _repo_name(gav):
    return "kmp_klib_" + gav.replace(":", "_").replace(".", "_").replace("-", "_")

def _hub_impl(ctx):
    lines = ['package(default_visibility = ["//visibility:public"])', ""]
    for scope, labels in [
        ("compile", ctx.attr.compile),
        ("link", ctx.attr.link),
        ("test_compile", ctx.attr.test_compile),
        ("test_link", ctx.attr.test_link),
    ]:
        # filegroup keeps this order, which is the order the compiler sees.
        lines.append('filegroup(name = "%s", srcs = %s)' % (scope, repr([str(l) for l in labels])))
    ctx.file("BUILD.bazel", "\n".join(lines) + "\n")

_hub = repository_rule(
    implementation = _hub_impl,
    attrs = {name: attr.label_list() for name in ["compile", "link", "test_compile", "test_link"]},
)

def _native_hub_impl(ctx):
    lines = ['load("%s", "kt_native_import")' % ctx.attr.defs, 'package(default_visibility = ["//visibility:public"])', ""]
    for name, klib in zip(ctx.attr.names, ctx.attr.klibs):
        lines.append('kt_native_import(name = "%s", klib = "%s", tags = ["manual"])' % (name, klib))
    ctx.file("BUILD.bazel", "\n".join(lines) + "\n")
    ctx.file("deps.bzl", "KLIBS = [%s]\nTEST_KLIBS = [%s]\n" % (
        ", ".join(['Label("//:%s")' % n for n in ctx.attr.klib_names]),
        ", ".join(['Label("//:%s")' % n for n in ctx.attr.test_klib_names]),
    ))

_native_hub = repository_rule(
    implementation = _native_hub_impl,
    attrs = {
        "defs": attr.string(mandatory = True),
        "names": attr.string_list(),
        "klibs": attr.label_list(),
        "klib_names": attr.string_list(),
        "test_klib_names": attr.string_list(),
    },
)

def _ios_klibs(module_ctx, repositories, hub, target):
    lock = json.decode(module_ctx.read(Label("//third_party/kmp_klibs:%s.lock.json" % target)))
    main = [a["name"] for a in lock["artifacts"]]

    # The test closure may resolve a different version of a main klib, so it is a list of its own.
    test = [a["name"] for a in lock.get("test_artifacts", lock["artifacts"])]
    names = []
    klibs = []
    for artifact in lock["artifacts"] + lock.get("test_artifacts", []):
        if artifact["name"] in names:
            continue

        # Artifact names carry the target, so the three hubs cannot collide.
        name = "ios_" + _repo_name(artifact["name"])
        http_file(
            name = name,
            urls = [repository + "/" + artifact["path"] for repository in repositories],
            sha256 = artifact["sha256"],
            downloaded_file_path = artifact["name"] + ".klib",
        )
        names.append(artifact["name"])
        klibs.append("@%s//file" % name)
    _native_hub(
        name = hub,
        defs = str(Label("@rules_kotlin_native//kotlin_native:kt_native_import.bzl")),
        names = names,
        klibs = klibs,
        klib_names = main,
        test_klib_names = test,
    )

def _kmp_klibs_impl(module_ctx):
    lock = json.decode(module_ctx.read(Label("//third_party/kmp_klibs:wasmjs.lock.json")))
    repositories = json.decode(module_ctx.read(Label("//third_party/kmp_klibs:wasmjs.deps.json")))["repositories"]
    for hub, target in [("kmp_ios_sim", "ios_simulator_arm64"), ("kmp_ios_device", "ios_arm64"), ("kmp_ios_x64", "ios_x64")]:
        _ios_klibs(module_ctx, repositories, hub, target)
    files = {}
    for artifact in lock["artifacts"]:
        name = _repo_name(artifact["gav"])
        http_file(
            name = name,
            urls = [repository + "/" + artifact["path"] for repository in repositories],
            sha256 = artifact["sha256"],
            downloaded_file_path = artifact["path"].split("/")[-1],
        )
        files[artifact["gav"]] = "@%s//file" % name
    skiko = lock["skiko_runtime"]
    http_archive(
        name = "skiko_wasm_runtime",
        urls = [repository + "/" + skiko["path"] for repository in repositories],
        sha256 = skiko["sha256"],
        type = "zip",
        build_file_content = 'filegroup(name = "files", srcs = glob(["*.mjs", "*.wasm"]), visibility = ["//visibility:public"])',
    )

    # webpack must bundle the npm packages the klibs ask for; the rest of package.json is the bundler itself.
    declared = json.decode(module_ctx.read(Label("//third_party/web_bundler:package.json")))["dependencies"]
    app = {n: v for n, v in declared.items() if n not in ["mocha", "source-map-loader", "webpack", "webpack-cli"]}
    if app != lock["npm"]:
        fail("third_party/web_bundler/package.json app packages %s differ from wasmjs.lock.json's %s" % (app, lock["npm"]))

    _hub(
        name = "kmp_wasm",
        compile = [files[gav] for gav in lock["compile"]],
        link = [files[gav] for gav in lock["link"]],
        test_compile = [files[gav] for gav in lock["test_compile"]],
        test_link = [files[gav] for gav in lock["test_link"]],
    )

    # Keeps the klib list out of MODULE.bazel.lock; the committed JSON is the lock.
    return module_ctx.extension_metadata(reproducible = True)

kmp_klibs = module_extension(implementation = _kmp_klibs_impl)
