"""Kotlin/Wasm compile, link and optimize actions (rules_kotlin has no wasm support).

The compiler runs as one plain action per step; see project_plans/rules-kotlin-wasm-kmp/plan.md.
"""

load("@rules_java//java/common:java_common.bzl", "java_common")

_COMPILER = "@com_github_jetbrains_kotlin_git//:lib/kotlin-compiler_jar"
_PLUGINS = [
    "@com_github_jetbrains_kotlin_git//:lib/compose-compiler-plugin_jar",
    "@com_github_jetbrains_kotlin_git//:lib/kotlinx-serialization-compiler-plugin_jar",
]

_KlibSourcesInfo = provider(doc = "The .kt files a klib was compiled from.", fields = ["files"])

_COMMON_ATTRS = {
    "libraries": attr.label_list(allow_files = [".klib"]),
    "friend": attr.label(allow_single_file = True, providers = [_KlibSourcesInfo], doc = "Klib whose internals are visible."),
    "module_name": attr.string(mandatory = True),
    "kotlinc_opts": attr.string_list(),
    "_compiler": attr.label(default = _COMPILER, allow_single_file = True),
    "_home": attr.label(default = "@com_github_jetbrains_kotlin_git//:home"),
    "_plugins": attr.label_list(default = _PLUGINS, allow_files = True),
    "_java": attr.label(
        default = "@bazel_tools//tools/jdk:current_java_runtime",
        providers = [java_common.JavaRuntimeInfo],
        cfg = "exec",
    ),
}

def _resources(_os, _inputs_size):
    return {"cpu": 4, "memory": 6000}

def _kotlinc(ctx, args, inputs, outputs, mnemonic):
    java = ctx.attr._java[java_common.JavaRuntimeInfo]
    jvm = ctx.actions.args()
    jvm.add_all(["-Xmx6g", "-Xss8m", "-cp"])
    jvm.add(ctx.file._compiler)
    jvm.add("org.jetbrains.kotlin.cli.js.K2JSCompiler")

    # Thousands of source paths do not fit on a command line; kotlinc reads @argfile.
    args.use_param_file("@%s", use_always = True)
    args.set_param_file_format("multiline")
    ctx.actions.run(
        executable = java.java_executable_exec_path,
        arguments = [jvm, args],
        inputs = depset(inputs + ctx.files._plugins, transitive = [java.files, ctx.attr._home[DefaultInfo].files]),
        outputs = outputs,
        mnemonic = mnemonic,
        resource_set = _resources,
        # The linker writes absolute source paths into the binary. A sandbox directory changes between
        # builds; the execution root does not.
        execution_requirements = {"no-sandbox": "1"},
        progress_message = "%s %%{label}" % mnemonic,
    )

def _libraries(ctx):
    # A friend module (the code under test) is also the first library.
    return ([ctx.file.friend] if ctx.attr.friend else []) + ctx.files.libraries

def _common_args(ctx, out_dir, extra_libraries = []):
    args = ctx.actions.args()
    args.add("-Xwasm")
    args.add("-Xwasm-target=wasm-js")
    args.add("-Xmulti-platform")
    args.add("-Xexpect-actual-classes")
    args.add("-Xir-module-name=" + ctx.attr.module_name)
    args.add("-ir-output-dir", out_dir.path)
    args.add_joined("-libraries", _libraries(ctx) + extra_libraries, join_with = ":", expand_directories = False)
    if ctx.attr.friend:
        args.add("-Xfriend-modules=" + ctx.file.friend.path)
    args.add_joined(ctx.files._plugins, join_with = ",", format_joined = "-Xplugin=%s")
    args.add_all(["-main", "call"])
    args.add_all(ctx.attr.kotlinc_opts)
    return args

def _klib_impl(ctx):
    out = ctx.actions.declare_directory(ctx.label.name + ".klib_dir")

    # expect/actual must compile in one invocation, each file tagged with its source set.
    sources = []
    tagged = []
    kind = "Test" if ctx.attr.test else "Main"
    for fragment, targets in [("common" + kind, ctx.attr.common_srcs), ("wasmJs" + kind, ctx.attr.srcs)]:
        files = sorted(
            [f for t in targets for f in t[DefaultInfo].files.to_list() if f.extension == "kt"],
            key = lambda f: f.path,
        )
        sources.extend(files)
        tagged.extend(["%s:%s" % (fragment, f.path) for f in files])

    args = _common_args(ctx, out)
    args.add("-Xir-produce-klib-dir")
    args.add("-ir-output-name", ctx.attr.module_name)
    args.add("-Xfragments=wasmJs{k},web{k},common{k}".format(k = kind))
    args.add("-Xfragment-refines=wasmJs{k}:web{k},web{k}:common{k}".format(k = kind))
    args.add_joined(tagged, join_with = ",", format_joined = "-Xfragment-sources=%s")
    args.add("-Xklib-relative-path-base=.")
    args.add_all(sources)
    _kotlinc(ctx, args, sources + _libraries(ctx), [out], "KotlinWasmKlib")
    return [DefaultInfo(files = depset([out])), _KlibSourcesInfo(files = depset(sources))]

kt_wasm_klib = rule(
    implementation = _klib_impl,
    attrs = dict(
        _COMMON_ATTRS,
        common_srcs = attr.label_list(allow_files = True),
        srcs = attr.label_list(allow_files = True),
        test = attr.bool(doc = "Compile commonTest/wasmJsTest source sets."),
    ),
)

def _binary_impl(ctx):
    out = ctx.actions.declare_directory(ctx.label.name)
    klib = ctx.file.klib
    sources = ctx.attr.klib[_KlibSourcesInfo].files
    if ctx.attr.friend:
        sources = depset(transitive = [sources, ctx.attr.friend[_KlibSourcesInfo].files])
    # Gradle lists a test module's own klib last among the libraries too.
    args = _common_args(ctx, out, extra_libraries = [klib] if ctx.attr.friend else [])
    args.add("-Xir-produce-js")
    if ctx.attr.dce:
        args.add("-Xir-dce")
    args.add("-Xinclude=" + klib.path)
    args.add("-ir-output-name", ctx.attr.output_name)

    # The sources are inputs so the source map can name them.
    _kotlinc(ctx, args, [klib] + _libraries(ctx) + sources.to_list(), [out], "KotlinWasmLink")
    return [DefaultInfo(files = depset([out]))]

kt_wasm_binary = rule(
    implementation = _binary_impl,
    attrs = dict(
        _COMMON_ATTRS,
        klib = attr.label(mandatory = True, allow_single_file = True, providers = [_KlibSourcesInfo]),
        output_name = attr.string(mandatory = True),
        dce = attr.bool(default = True),
    ),
)

# The flags the Kotlin Gradle plugin passes to Binaryen for a production build.
_WASM_OPT_FLAGS = [
    "--enable-gc",
    "--enable-reference-types",
    "--enable-exception-handling",
    "--enable-bulk-memory",
    "--enable-nontrapping-float-to-int",
    "--no-inline=kotlin.wasm.internal.throwValue",
    "--no-inline=kotlin.wasm.internal.getKotlinException",
    "--no-inline=kotlin.wasm.internal.jsToKotlinStringAdapter",
    "--inline-functions-with-loops",
    "--traps-never-happen",
    "--fast-math",
    "--closed-world",
    "--type-ssa",
    "-O3",
    "-O3",
    "--gufa",
    "-O3",
    "--type-merging",
    "-O3",
    "-Oz",
]

def _wasm_opt_impl(ctx):
    binary = ctx.file.binary
    out = ctx.outputs.out
    args = ctx.actions.args()
    args.add_all(_WASM_OPT_FLAGS)
    args.add("%s/%s.wasm" % (binary.path, ctx.attr.output_name))
    args.add("-o", out)
    ctx.actions.run(
        executable = ctx.executable._wasm_opt,
        arguments = [args],
        inputs = depset([binary], transitive = [ctx.attr._dist[DefaultInfo].files]),
        outputs = [out],
        mnemonic = "WasmOpt",
        progress_message = "WasmOpt %{label}",
    )
    return [DefaultInfo(files = depset([out]))]

kt_wasm_opt = rule(
    implementation = _wasm_opt_impl,
    attrs = {
        "binary": attr.label(mandatory = True, allow_single_file = True),
        "output_name": attr.string(mandatory = True),
        "out": attr.output(mandatory = True),
        "_wasm_opt": attr.label(default = "//third_party/binaryen:wasm_opt", executable = True, cfg = "exec", allow_files = True),
        "_dist": attr.label(default = "//third_party/binaryen:dist", cfg = "exec", allow_files = True),
    },
)
