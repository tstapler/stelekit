"""Bundles a linked Kotlin/Wasm program into web_dist.tar.gz with webpack run by Bun."""

# Loaded by the SQLite worker at runtime, so not part of webpack's graph.
_SQLITE_FILES = ["sqlite3-bundler-friendly.mjs", "sqlite3.wasm", "sqlite3-opfs-async-proxy.js"]

def _after(path, marker):
    return path[path.index(marker) + len(marker):]

def _impl(ctx):
    out = ctx.outputs.out
    binary = ctx.file.binary
    work = out.path + ".work"

    kotlin = [
        {"source": "%s/%s.%s" % (binary.path, ctx.attr.output_name, ext), "name": "%s.%s" % (ctx.attr.output_name, ext)}
        for ext in ["mjs", "import-object.mjs", "js-builtins.mjs"]
    ]
    # The optimized wasm when given, else the linker's own (test bundles skip wasm-opt).
    wasm = ctx.file.wasm.path if ctx.file.wasm else "%s/%s.wasm" % (binary.path, ctx.attr.output_name)
    kotlin.append({"source": wasm, "name": ctx.attr.output_name + ".wasm"})
    kotlin.extend([{"source": f.path, "name": f.basename} for f in ctx.files.skiko if f.extension in ["mjs", "wasm"]])

    # Each tree keeps its layout below the named directory.
    dist = []
    for target, marker, prefix in [
        (ctx.attr.static, "wasmJsMain/resources/", ""),
        (ctx.attr.demo_graph, "commonMain/resources/", ""),
        (ctx.attr.compose_resources, "commonMain/composeResources/", "composeResources/%s/" % ctx.attr.resource_package),
    ]:
        for t in target:
            for f in t[DefaultInfo].files.to_list():
                if marker == "commonMain/composeResources/" and not _after(f.path, marker).startswith(("font/", "font-", "files/", "drawable")):
                    fail("%s: Compose compiles this resource type (values/*.xml); only the Gradle build does that" % f.path)
                if f.basename != "BUILD.bazel" and marker in f.path:
                    dist.append({"source": f.path, "name": prefix + _after(f.path, marker)})

    # Later entries replace earlier ones, so a test bundle's runner page wins over the app's.
    dist.extend([{"source": f.path, "name": f.basename} for f in ctx.files.overrides])

    node_modules = ctx.files.node_modules
    root = node_modules[0].path
    root = root[:root.index("/node_modules/") + len("/node_modules")]

    manifest = ctx.actions.declare_file(ctx.label.name + ".manifest.json")
    ctx.actions.write(manifest, json.encode({
        "work": work,
        "out": out.path,
        "config": ctx.file.config.path,
        "nodeModules": root,
        "kotlin": kotlin,
        "entry": ctx.attr.output_name + ".mjs",
        "fromNodeModules": ["@sqlite.org/sqlite-wasm/sqlite-wasm/jswasm/" + name for name in _SQLITE_FILES] +
                           ctx.attr.from_node_modules,
        "dist": dist,
    }))

    ctx.actions.run(
        executable = ctx.executable._bun,
        arguments = [ctx.file._assemble.path, manifest.path],
        inputs = depset(
            [manifest, binary, ctx.file.config, ctx.file._assemble] + node_modules + ctx.files.wasm + ctx.files.overrides +
            ctx.files.skiko + ctx.files.static + ctx.files.demo_graph + ctx.files.compose_resources,
        ),
        outputs = [out],
        mnemonic = "WebBundle",
        progress_message = "WebBundle %{label}",
        use_default_shell_env = True,
    )
    return [DefaultInfo(files = depset([out]))]

kt_wasm_web_bundle = rule(
    implementation = _impl,
    attrs = {
        "binary": attr.label(mandatory = True, allow_single_file = True),
        "wasm": attr.label(allow_single_file = True),
        "overrides": attr.label_list(allow_files = True),
        "from_node_modules": attr.string_list(),
        "output_name": attr.string(mandatory = True),
        "skiko": attr.label(mandatory = True, allow_files = True),
        "static": attr.label_list(allow_files = True),
        "demo_graph": attr.label_list(allow_files = True),
        "compose_resources": attr.label_list(allow_files = True),
        "resource_package": attr.string(mandatory = True),
        "node_modules": attr.label(default = "@web_node_modules//:node_modules", allow_files = True),
        "config": attr.label(default = "//third_party/web_bundler:webpack.config.cjs", allow_single_file = True),
        "out": attr.output(mandatory = True),
        "_assemble": attr.label(default = "//third_party/web_bundler:assemble.mjs", allow_single_file = True),
        "_bun": attr.label(default = "//third_party/bun:bun", executable = True, cfg = "exec", allow_files = True),
    },
)
