#!/usr/bin/env python3
"""Fails unless an APK is core-library desugared and every j$ reference in its dex files resolves.

A backport library built for another min API than the code calling it has different signatures, which
surfaces only as NoSuchMethodError on a device.
"""
import re
import struct
import sys
import zipfile


def uleb(data, offset):
    result = shift = 0
    while True:
        byte = data[offset]
        offset += 1
        result |= (byte & 0x7F) << shift
        shift += 7
        if byte < 128:
            return result, offset


# kibitzer:ignore long-function,deep-nesting -- one reader that follows the dex file layout
def parse(data):
    """Returns (method refs, field refs, classes) of one dex file."""

    def u32(offset):
        return struct.unpack_from("<I", data, offset)[0]

    def type_list(offset):
        return [types[struct.unpack_from("<H", data, offset + 4 + 2 * i)[0]] for i in range(u32(offset))]

    n_str, str_off, n_type, type_off, n_proto, proto_off, n_field, field_off, n_method, method_off, n_class, class_off = (
        u32(0x38 + 4 * i) for i in range(12)
    )
    strings = []
    for i in range(n_str):
        _, start = uleb(data, u32(str_off + 4 * i))
        strings.append(data[start : data.index(b"\0", start)].decode("utf-8", "replace"))
    types = [strings[u32(type_off + 4 * i)] for i in range(n_type)]
    protos = []
    for i in range(n_proto):
        _, returns, params = struct.unpack_from("<III", data, proto_off + 12 * i)
        protos.append("(" + "".join(type_list(params) if params else []) + ")" + types[returns])
    methods = []
    for i in range(n_method):
        owner, proto, name = struct.unpack_from("<HHI", data, method_off + 8 * i)
        methods.append((types[owner], strings[name], protos[proto]))
    fields = []
    for i in range(n_field):
        owner, kind, name = struct.unpack_from("<HHI", data, field_off + 8 * i)
        fields.append((types[owner], strings[name], types[kind]))

    classes = {}
    for i in range(n_class):
        cls, _, parent, interfaces, _, _, body, _ = struct.unpack_from("<8I", data, class_off + 32 * i)
        parents = [types[parent]] if parent != 0xFFFFFFFF else []
        if interfaces:
            parents += type_list(interfaces)
        members = set()
        if body:
            offset = body
            counts = []
            for _ in range(4):
                count, offset = uleb(data, offset)
                counts.append(count)
            # static fields, instance fields (idx, flags), direct methods, virtual methods (idx, flags, code)
            for count, table, extra in zip(counts, (fields, fields, methods, methods), (1, 1, 2, 2)):
                index = 0
                for _ in range(count):
                    delta, offset = uleb(data, offset)
                    index += delta
                    for _ in range(extra):
                        _, offset = uleb(data, offset)
                    members.add(table[index][1:])
        classes[types[cls]] = (parents, members)
    return methods, fields, classes


# Supertypes that declare nothing beyond java.lang.Object's methods.
MARKERS = {"Ljava/lang/Object;", "Ljava/io/Serializable;", "Ljava/lang/Cloneable;"}
OBJECT_METHODS = {
    ("clone", "()Ljava/lang/Object;"),
    ("equals", "(Ljava/lang/Object;)Z"),
    ("getClass", "()Ljava/lang/Class;"),
    ("hashCode", "()I"),
    ("notify", "()V"),
    ("notifyAll", "()V"),
    ("toString", "()Ljava/lang/String;"),
    ("wait", "()V"),
    ("wait", "(J)V"),
    ("wait", "(JI)V"),
}


def resolves(classes, owner, member):
    if owner not in classes:
        return False
    if member[0] == "<init>":  # constructors are not inherited
        return member in classes[owner][1]
    if member in OBJECT_METHODS:
        return True
    seen, pending = set(), [owner]
    while pending:
        cls = pending.pop()
        if cls in seen:
            continue
        seen.add(cls)
        if cls not in classes:
            # A platform supertype may declare it. A missing backport class cannot.
            if cls not in MARKERS and not cls.startswith("Lj$/"):
                return True
            continue
        parents, members = classes[cls]
        if member in members:
            return True
        pending += parents
    return False


def main(apk):
    classes, refs, rewritten = {}, set(), False
    with zipfile.ZipFile(apk) as archive:
        for name in archive.namelist():
            if re.fullmatch(r"classes\d*\.dex", name):
                methods, fields, defined = parse(archive.read(name))
                classes.update(defined)
                found = {ref for ref in methods + fields if ref[0].startswith("Lj$/")}
                refs |= found
                # The backport library's own dex does not show that app code was rewritten to use it.
                rewritten |= bool(found) and not any(cls.startswith("Lj$/") for cls in defined)
    if not rewritten:
        sys.exit(f"ERROR: {apk} has no core library desugaring (.bazelrc --desugar_java8_libs)")
    broken = sorted(ref for ref in refs if not resolves(classes, ref[0], ref[1:]))
    if broken:
        sys.exit(
            f"ERROR: {apk} references backported members that do not exist:\n"
            + "\n".join(f"  {owner}->{name} {sig}" for owner, name, sig in broken)
        )


if __name__ == "__main__":
    main(sys.argv[1])
