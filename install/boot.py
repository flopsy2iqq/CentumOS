#!/usr/bin/env python3
"""Puts the CentumOS kernel into the factory boot image. The rest of the image, such as the ramdisk, stays as it is.

    boot.py show <boot.img>
    boot.py make <factory boot.img> <new boot.img> [kernel=<Image>] [dtb=<file.dtb>]
    boot.py dtbo <new dtbo.img> <file.dtbo ...>

Only for boot images with header version 2, the one of the OnePlus Nord N100. Only needs Python, on any system.
"""
import hashlib
import struct
import sys

HEADER = struct.Struct("<8s10I16s512s32s1024sIQIIQ")
NAMES = ("magic", "kernel_size", "kernel_addr", "ramdisk_size", "ramdisk_addr", "second_size", "second_addr", "tags_addr",
         "page_size", "header_version", "os_version", "name", "cmdline", "id", "extra_cmdline", "recovery_dtbo_size",
         "recovery_dtbo_offset", "header_size", "dtb_size", "dtb_addr")
PARTS = ("kernel", "ramdisk", "second", "recovery_dtbo", "dtb")
FDT = b"\xd0\x0d\xfe\xed"
LIMIT = 100663296  # size of the boot partition


def up(size, page):
    return -(-size // page) * page


def pad(data, page):
    return data + bytes(up(len(data), page) - len(data))


def read(path):
    with open(path, "rb") as file:
        data = file.read()
    if data[:8] != b"ANDROID!":
        sys.exit(f"{path} is not a boot image")
    head = dict(zip(NAMES, HEADER.unpack_from(data)))
    if head["header_version"] != 2 or head["header_size"] != HEADER.size:
        sys.exit(f"{path} has header version {head['header_version']}, expected 2")
    parts, place = {}, head["page_size"]
    for name in PARTS:
        size = head[f"{name}_size"]
        parts[name] = data[place:place + size]
        if len(parts[name]) != size:
            sys.exit(f"{path} is cut off")
        place += up(size, head["page_size"])
    return head, parts


def build(head, parts):
    page, check = head["page_size"], hashlib.sha1()
    for name in PARTS:
        head[f"{name}_size"] = len(parts[name])
        check.update(parts[name] + struct.pack("<I", len(parts[name])))
    head["id"] = check.digest()
    before = page + sum(up(len(parts[name]), page) for name in PARTS[:3])
    head["recovery_dtbo_offset"] = before if parts["recovery_dtbo"] else 0
    pieces = [HEADER.pack(*(head[name] for name in NAMES))] + [parts[name] for name in PARTS]
    return b"".join(pad(piece, page) for piece in pieces)


def save(path, data):
    with open(path, "wb") as file:
        file.write(data)
    print(f"{hashlib.sha256(data).hexdigest()}  {path}")


def trees(data):
    """Splits device trees that follow each other."""
    found, place = [], 0
    while data[place:place + 4] == FDT:
        size = struct.unpack_from(">I", data, place + 4)[0]
        found.append(data[place:place + size])
        place += size
    return found


def properties(tree):
    """The properties of the root of a device tree, such as the ids that the bootloader compares."""
    place, strings = struct.unpack_from(">II", tree, 8)
    depth, found = 0, {}
    while True:
        token = struct.unpack_from(">I", tree, place)[0]
        place += 4
        if token == 1:
            depth += 1
            if depth > 1:
                return found
            place = up(tree.index(b"\0", place) + 1, 4)
        elif token == 3:
            size, name = struct.unpack_from(">II", tree, place)
            name = tree[strings + name:tree.index(b"\0", strings + name)].decode()
            found[name] = tree[place + 8:place + 8 + size]
            place += 8 + up(size, 4)
        elif token != 4:
            return found


def describe(tree):
    found = properties(tree)
    model = found.get("model", b"no model").rstrip(b"\0").decode()
    ids = [f"{name} {struct.unpack(f'>{len(found[name]) // 4}I', found[name])}" for name in found if name.endswith("-id")]
    return f"{len(tree)} bytes, {model}, {', '.join(ids) or 'no ids'}"


def show(path):
    head, parts = read(path)
    for name in PARTS:
        print(f"{name:14} {len(parts[name]):>10} bytes")
    release = parts["kernel"].find(b"Linux version ")
    if release >= 0:
        print("linux         ", parts["kernel"][release:release + 90].split(b"(")[0].decode())
    print("cmdline       ", (head["cmdline"].rstrip(b"\0") + head["extra_cmdline"].rstrip(b"\0")).decode())
    patch = head["os_version"] & 0x7FF
    print(f"android        {head['os_version'] >> 25}, patches of {2000 + (patch >> 4)}-{patch & 15:02}")
    for tree in trees(parts["dtb"]):
        print("device tree   ", describe(tree))


def make(old, new, files):
    head, parts = read(old)
    for name, path in files.items():
        if name not in ("kernel", "dtb"):
            sys.exit(__doc__)
        with open(path, "rb") as file:
            parts[name] = file.read()
    if parts["kernel"][56:60] != b"ARMd" and parts["kernel"][:2] != b"\x1f\x8b":
        sys.exit("The kernel is not an arm64 image")
    if parts["dtb"][:4] != FDT:
        sys.exit("The dtb is not a device tree")
    data = build(head, parts)
    if len(data) > LIMIT:
        sys.exit(f"The image has {len(data)} bytes, the partition only {LIMIT}")
    save(new, data)


def dtbo(new, files):
    entries, body, first = b"", b"", 32 + 32 * len(files)
    for path in files:
        with open(path, "rb") as file:
            tree = file.read()
        if tree[:4] != FDT:
            sys.exit(f"{path} is not a device tree")
        print("overlay       ", describe(tree))
        entries += struct.pack(">8I", len(tree), first + len(body), 0, 0, 0, 0, 0, 0)
        body += tree
    save(new, struct.pack(">8I", 0xD7B7AB1E, first + len(body), 32, 32, len(files), 32, 4096, 0) + entries + body)


def main():
    args = sys.argv[1:]
    if len(args) == 2 and args[0] == "show":
        show(args[1])
    elif len(args) >= 3 and args[0] == "make" and all("=" in item for item in args[3:]):
        make(args[1], args[2], dict(item.split("=", 1) for item in args[3:]))
    elif len(args) >= 3 and args[0] == "dtbo":
        dtbo(args[1], args[2:])
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main()
