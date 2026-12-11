"""
BUILD rules for InfoZip unzip 6.0 — built from source by Bazel.
This file is the build_file for the @unzip_src http_archive in MODULE.bazel.
"""

load("@rules_cc//cc:defs.bzl", "cc_binary")
load("@rules_shell//shell:sh_binary.bzl", "sh_binary")

# Core sources (OBJS1-3 in unix/Makefile and win32/Makefile).
_CORE_SRCS = [
    "unzip.c",
    "crc32.c",
    "crypt.c",
    "envargs.c",
    "explode.c",
    "extract.c",
    "fileio.c",
    "globals.c",
    "inflate.c",
    "list.c",
    "match.c",
    "process.c",
    "ttyio.c",
    "ubz2err.c",
    "unreduce.c",
    "unshrink.c",
    "zipinfo.c",
]

cc_binary(
    name = "unzip_unix",
    srcs = _CORE_SRCS + ["unix/unix.c"] + glob(["*.h", "unix/*.h"]),
    copts = [
        "-DUNIX",
        "-DUSE_ZLIB",
        "-DNO_LCHMOD",
        # GCC 14+ promotes several pointer-compatibility checks to hard errors.
        # Downgrade them to warnings before -w suppresses all warnings.
        "-Wno-error=incompatible-pointer-types",
        "-Wno-error=implicit-function-declaration",
        "-Wno-error=implicit-int",
        "-w",  # suppress all warnings from third-party C code
    ],
    linkopts = ["-lz"],
    target_compatible_with = select({
        "@platforms//os:windows": ["@platforms//:incompatible"],
        "//conditions:default": [],
    }),
    visibility = ["//visibility:private"],
)

# Built with MSVC, following win32/Makefile (built-in inflate, so no zlib). Never fall back to a host
# unzip: aar_import actions do not see the client PATH, and only some Git for Windows builds ship one.
cc_binary(
    name = "unzip_win",
    srcs = _CORE_SRCS + [
        "win32/nt.c",
        "win32/win32.c",
        "win32/win32i64.c",
    ] + glob(["*.h", "win32/*.h"]),
    copts = [
        "/J",  # unsigned char
        "/DWIN32",
        "/DNO_ASM",
        "/D_MBCS",
        "/DUNICODE_SUPPORT",
        "/w",
    ],
    includes = ["."],
    linkopts = [
        "advapi32.lib",
        "user32.lib",
    ],
    target_compatible_with = ["@platforms//os:windows"],
    visibility = ["//visibility:private"],
)

alias(
    name = "unzip",
    actual = select({
        "@platforms//os:windows": ":unzip_win",
        "//conditions:default": ":unzip_unix",
    }),
    visibility = ["//visibility:public"],
)
