#!/usr/bin/env python3
"""Downloads the factory partitions that CentumOS needs, straight from the update server of the phone.

    firmware.py list
    firmware.py get <folder> [partition ...]

The source is the full OxygenOS 11.0.3 package for the global OnePlus Nord N100 (BE2011). The three big system partitions
are left out because CentumOS replaces them, which saves 2 of 2.5 GB. Every piece and every finished partition is compared
with the checksums inside the package, and the list of checksums with the one below. Run it again to go on after a break.

Only needs Python, on any system.
"""
import base64
import bz2
import hashlib
import http.client
import lzma
import os
import struct
import sys
import time
import urllib.request

URL = "https://android.googleapis.com/packages/ota-api/package/f94a8e3848c8eb4f482b2c5f0cfc1361ff4ed805.zip"
PAYLOAD = 851  # where payload.bin starts, it is stored without compression
LIST_SIZE = 154178
LIST_HASH = "HpYzYkEJq+X0ACtvmWDx62KGN+lJgtdqm4tyP8PatAo="
REPLACED = {"system", "system_ext", "product"}
UNPACK = {0: bytes, 1: bz2.decompress, 8: lzma.decompress}


def open_at(start, size=None):
    end = "" if size is None else start + size - 1
    request = urllib.request.Request(URL, headers={"Range": f"bytes={start}-{end}"})
    answer = urllib.request.urlopen(request, timeout=60)
    if answer.status != 206:
        sys.exit(f"The server sent {answer.status} instead of a part of the file")
    return answer


def fields(data):
    """Reads one protocol buffer message: pairs of field number and value."""
    place = 0

    def number():
        nonlocal place
        value = shift = 0
        while True:
            byte = data[place]
            place += 1
            value |= (byte & 127) << shift
            shift += 7
            if byte < 128:
                return value

    while place < len(data):
        key = number()
        if key & 7 == 0:
            yield key >> 3, number()
        elif key & 7 == 2:
            size = number()
            yield key >> 3, data[place:place + size]
            place += size
        else:
            sys.exit("Unknown data in the list of partitions")


def read_list(raw):
    """Returns the partitions and the position where the data starts, counted from the start of payload.bin."""
    if base64.b64encode(hashlib.sha256(raw).digest()).decode() != LIST_HASH:
        sys.exit("The list of partitions has a wrong checksum")
    magic, version, size, signature = struct.unpack(">4sQQI", raw[:24])
    if magic != b"CrAU" or version != 2:
        sys.exit("Unknown package format")
    parts = {}
    for kind, value in fields(raw[24:24 + size]):
        if kind == 13:
            part = {"steps": []}
            for field, data in fields(value):
                if field == 1:
                    part["name"] = data.decode()
                elif field == 7:
                    info = dict(fields(data))
                    part["size"], part["sha256"] = info[1], info[2]
                elif field == 8:
                    part["steps"].append(read_step(data))
            parts[part["name"]] = part
    return parts, 24 + size + signature


def read_step(data):
    step = {"type": 0, "from": 0, "size": 0, "to": []}
    for field, value in fields(data):
        if field == 1:
            step["type"] = value
        elif field == 2:
            step["from"] = value
        elif field == 3:
            step["size"] = value
        elif field == 6:
            blocks = dict(fields(value))
            step["to"].append((blocks.get(1, 0) * 4096, blocks[2] * 4096))
        elif field == 8:
            step["sha256"] = value
    if step["type"] not in UNPACK:
        sys.exit(f"Unknown step type {step['type']}, this is not a full package")
    return step


def fetch(part, start, target):
    """Downloads one partition. Neighbouring pieces come through one connection."""
    stream, position, done = None, -1, 0
    total = sum(step["size"] for step in part["steps"])
    with open(target, "wb") as out:
        out.truncate(part["size"])
        for step in part["steps"]:
            for attempt in range(8):
                try:
                    if stream is None or position != step["from"]:
                        stream = open_at(PAYLOAD + start + step["from"])
                    data = stream.read(step["size"])
                    if hashlib.sha256(data).digest() == step["sha256"]:
                        break
                    reason = "a piece arrived damaged"
                except (OSError, http.client.HTTPException) as error:
                    reason = error
                stream = None
                print(f"\n  {reason}, trying again")
                time.sleep(2 ** attempt)
            else:
                sys.exit("Giving up. Run the command again to go on")
            position = step["from"] + step["size"]
            data = UNPACK[step["type"]](data)
            for place, size in step["to"]:
                out.seek(place)
                out.write(data[:size])
                data = data[size:]
            done += step["size"]
            print(f"\r{part['name']:12} {done >> 20:4} of {total >> 20} MiB", end="", flush=True)
    print()


def right(path, part):
    if not os.path.exists(path) or os.path.getsize(path) != part["size"]:
        return False
    whole = hashlib.sha256()
    with open(path, "rb") as file:
        while data := file.read(1 << 22):
            whole.update(data)
    return whole.digest() == part["sha256"]


def main():
    if len(sys.argv) < 2 or sys.argv[1] not in ("list", "get") or (sys.argv[1] == "get" and len(sys.argv) < 3):
        sys.exit(__doc__)
    parts, start = read_list(open_at(PAYLOAD, LIST_SIZE).read())
    names = sys.argv[3:] or [name for name in parts if name not in REPLACED]
    if unknown := [name for name in names if name not in parts]:
        sys.exit(f"No such partition: {', '.join(unknown)}")
    if sys.argv[1] == "list":
        for name in names:
            size = sum(step["size"] for step in parts[name]["steps"])
            print(f"{name:12} {parts[name]['size']:>11} bytes, {size:>10} to download")
        return
    folder = sys.argv[2]
    os.makedirs(folder, exist_ok=True)
    for name in names:
        target = os.path.join(folder, f"{name}.img")
        if right(target, parts[name]):
            print(f"{name:12} is already here")
            continue
        fetch(parts[name], start, target + ".part")
        if not right(target + ".part", parts[name]):
            sys.exit(f"{name} has a wrong checksum")
        os.replace(target + ".part", target)
    print("All partitions match the checksums of the package")


if __name__ == "__main__":
    main()
