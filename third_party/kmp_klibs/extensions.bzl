"""Downloads the wasmJs klibs recorded in wasmjs.lock.json as @kmp_wasm//:compile, //:link,
//:test_compile and //:test_link.

wasmjs.deps.json lists the direct dependencies. After changing it, regenerate the lock:
scripts/ci/check-klib-lock.sh --write
"""

load("@bazel_tools//tools/build_defs/repo:http.bzl", "http_archive", "http_file")

# Mirror first: Central answers 429 to shared CI addresses.
_REPOSITORIES = [
    "https://maven-central.storage-download.googleapis.com/maven2",
    "https://maven.google.com",
    "https://repo1.maven.org/maven2",
]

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

def _kmp_klibs_impl(module_ctx):
    lock = json.decode(module_ctx.read(Label("//third_party/kmp_klibs:wasmjs.lock.json")))
    files = {}
    for artifact in lock["artifacts"]:
        name = _repo_name(artifact["gav"])
        http_file(
            name = name,
            urls = [repository + "/" + artifact["path"] for repository in _REPOSITORIES],
            sha256 = artifact["sha256"],
            downloaded_file_path = artifact["path"].split("/")[-1],
        )
        files[artifact["gav"]] = "@%s//file" % name
    skiko = lock["skiko_runtime"]
    http_archive(
        name = "skiko_wasm_runtime",
        urls = [repository + "/" + skiko["path"] for repository in _REPOSITORIES],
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
