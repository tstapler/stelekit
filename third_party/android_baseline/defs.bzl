"""Collects the baseline-prof.txt inside every AAR dependency, as Gradle does; aar_import drops them."""

_AarsInfo = provider("AAR files in a dependency closure.", fields = ["aars"])

def _aars_aspect_impl(_target, ctx):
    direct = ctx.rule.files.aar if ctx.rule.kind == "aar_import" else []
    transitive = []
    for attr in ["deps", "exports", "runtime_deps", "actual"]:
        value = getattr(ctx.rule.attr, attr, [])
        for dep in value if type(value) == "list" else [value]:
            if dep and _AarsInfo in dep:
                transitive.append(dep[_AarsInfo].aars)
    return [_AarsInfo(aars = depset(direct, transitive = transitive))]

_aars_aspect = aspect(implementation = _aars_aspect_impl, attr_aspects = ["deps", "exports", "runtime_deps", "actual"])

def _impl(ctx):
    aars = depset(transitive = [d[_AarsInfo].aars for d in ctx.attr.deps])
    out = ctx.actions.declare_file(ctx.label.name + ".txt")
    args = ctx.actions.args()
    args.add(out)
    args.add_all(aars)
    ctx.actions.run_shell(
        # An unreadable AAR fails the action; one without a profile is skipped.
        command = 'set -euo pipefail; out=$1; shift; : > "$out"; for aar in "$@"; do names=$(unzip -Z1 "$aar"); if grep -qx baseline-prof.txt <<<"$names"; then unzip -p "$aar" baseline-prof.txt >> "$out"; echo >> "$out"; fi; done; test -s "$out"',
        arguments = [args],
        inputs = aars,
        outputs = [out],
        mnemonic = "AarBaselineProfiles",
    )
    return [DefaultInfo(files = depset([out]))]

aar_baseline_profiles = rule(
    implementation = _impl,
    attrs = {"deps": attr.label_list(aspects = [_aars_aspect])},
)
