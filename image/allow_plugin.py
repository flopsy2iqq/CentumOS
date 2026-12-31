#!/usr/bin/env python3
"""Lets SystemUI accept the Centum add-on from the system image.

SystemUI only loads plugins that hold com.android.systemui.permission.PLUGIN, and only apps signed with the key of the
image author can hold it. This changes the protection of that permission from "signature" to "signature|privileged", so
an app inside the system image can hold it too. Apps installed by the user still cannot.

Only the manifest changes, by one byte. The code, the signing block and the position of every other file stay the same.
Android reads the certificate of apps in the system image but does not check their content against it.

Usage: allow_plugin.py <SystemUI.apk> <output.apk>
"""
import struct
import sys
import zlib

PERMISSION = "com.android.systemui.permission.PLUGIN"
PROTECTION_LEVEL = 0x01010009
NAME = 0x01010003
NAME_IN_APK = b"AndroidManifest.xml"
SIGNATURE, PRIVILEGED = 0x2, 0x10


def patch_manifest(data):
    """Changes the protection level inside the binary XML and returns the new bytes."""
    data = bytearray(data)
    strings, resources = [], []
    changed = 0
    at = struct.unpack_from("<H", data, 2)[0]
    while at < len(data):
        kind, header, size = struct.unpack_from("<HHI", data, at)
        if kind == 0x0001:
            strings = read_strings(data, at, header)
        elif kind == 0x0180:
            resources = list(struct.unpack_from(f"<{(size - header) // 4}I", data, at + header))
        elif kind == 0x0102:
            body = at + header
            tag = struct.unpack_from("<I", data, body + 4)[0]
            start, each, count = struct.unpack_from("<HHH", data, body + 8)
            attributes = {}
            for i in range(count):
                place = body + start + i * each
                name, _raw, _s, _r, _t, value = struct.unpack_from("<IIHBBI", data, place + 4)
                if name < len(resources):
                    attributes[resources[name]] = (place + 16, value)
            if strings[tag] == "permission" and NAME in attributes and strings[attributes[NAME][1]] == PERMISSION:
                place, value = attributes[PROTECTION_LEVEL]
                if value != SIGNATURE:
                    raise SystemExit(f"Unexpected protection level {value:#x}")
                struct.pack_into("<I", data, place, SIGNATURE | PRIVILEGED)
                changed += 1
        at += size
    if changed != 1:
        raise SystemExit(f"The permission was found {changed} times instead of once")
    return bytes(data)


def read_strings(data, at, header):
    count, _styles, flags, start, _ = struct.unpack_from("<IIIII", data, at + 8)
    result = []
    for offset in struct.unpack_from(f"<{count}I", data, at + header):
        place = at + start + offset
        if flags & 0x100:
            place += 2 if data[place] & 0x80 else 1
            length = data[place]
            place += 1
            if length & 0x80:
                length = (length & 0x7F) << 8 | data[place]
                place += 1
            result.append(data[place:place + length].decode("utf-8", "replace"))
        else:
            length = struct.unpack_from("<H", data, place)[0]
            result.append(data[place + 2:place + 2 + 2 * length].decode("utf-16-le", "replace"))
    return result


def signing_block(apk, directory):
    """Start of the signing block in front of the central directory, or the directory itself without one."""
    if apk[directory - 16:directory] != b"APK Sig Block 42":
        return directory
    return directory - struct.unpack_from("<Q", apk, directory - 24)[0] - 8


def patch_apk(apk):
    end = apk.rindex(b"PK\x05\x06")
    entries, size, directory = struct.unpack_from("<HII", apk, end + 10)
    index = bytearray(apk[directory:directory + size])
    at = 0
    for _ in range(entries):
        name_length, extra_length, note_length = struct.unpack_from("<HHH", index, at + 28)
        if index[at + 46:at + 46 + name_length] == NAME_IN_APK:
            break
        at += 46 + name_length + extra_length + note_length
    else:
        raise SystemExit("No manifest")
    method = struct.unpack_from("<H", index, at + 10)[0]
    packed_size = struct.unpack_from("<I", index, at + 20)[0]
    local = struct.unpack_from("<I", index, at + 42)[0]
    local_name, local_extra = struct.unpack_from("<HH", apk, local + 26)
    body = local + 30 + local_name + local_extra
    old = apk[body:body + packed_size]
    data = patch_manifest(zlib.decompress(old, -15) if method == 8 else old)

    # Stored without compression behind the last file. The old one stays as unused bytes.
    place = signing_block(apk, directory)
    padding = -(place + 30 + len(NAME_IN_APK)) % 4
    check = zlib.crc32(data)
    entry = struct.pack("<IHHHHHIIIHH", 0x04034B50, 10, 0, 0, 0, 0x21, check, len(data), len(data), len(NAME_IN_APK), padding)
    entry += NAME_IN_APK + bytes(padding) + data
    entry += bytes(-(place + len(entry)) % 4096)
    struct.pack_into("<HHHHIII", index, at + 8, 0, 0, 0, 0x21, check, len(data), len(data))
    struct.pack_into("<I", index, at + 42, place)
    tail = bytearray(apk[end:])
    struct.pack_into("<I", tail, 16, directory + len(entry))
    return apk[:place] + entry + apk[place:directory] + bytes(index) + apk[directory + size:end] + bytes(tail)


if __name__ == "__main__":
    with open(sys.argv[1], "rb") as source:
        result = patch_apk(source.read())
    with open(sys.argv[2], "wb") as target:
        target.write(result)
