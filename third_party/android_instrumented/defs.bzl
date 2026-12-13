"""android_instrumented_test: run an instrumentation APK on the connected device.

Stand-in for android_instrumentation_test, which rules_android 0.7.3 lacks and Bazel 9 removed.
Needs adb on PATH and one device (set ANDROID_SERIAL for several), so it is manual, local and exclusive,
and "external" so a result is never cached. Run with --config=android-device (see .bazelrc);
--test_env=INSTRUMENT_CLASS=<class> limits the run.
"""

load("@rules_shell//shell:sh_test.bzl", "sh_test")

def android_instrumented_test(name, app, test_apk, app_package, test_package, tags = [], **kwargs):
    # The signed APK is an implicit output of android_binary, outside its default outputs.
    app_apk = app + ".apk"
    test_apk_file = test_apk + ".apk"
    sh_test(
        name = name,
        srcs = ["//third_party/android_instrumented:run_instrumented.py"],
        args = [
            "$(rootpath %s)" % app_apk,
            "$(rootpath %s)" % test_apk_file,
            app_package,
            test_package,
        ],
        data = [app_apk] if app == test_apk else [app_apk, test_apk_file],
        tags = ["manual", "local", "exclusive", "external", "no-sandbox", "no-remote", "requires-network"] + tags,
        timeout = kwargs.pop("timeout", "long"),
        **kwargs
    )
