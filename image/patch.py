#!/usr/bin/env python3
"""Turns two system images into a small patch and back.

    patch.py make  <base.img> <new.img> <patch> [name=file ...]
    patch.py apply <base.img> <patch> <new.img> [name=file ...]

The base image has Google apps inside and must not be published. The patch only holds blocks that the base image does not
have, so it can be. Everybody downloads the base image from its author and gets the same result, byte for byte.

"make" can name files that are in the new image, such as Centum=signed.apk. "apply" can then put a file of the same size
in their place. This is how the apps get their final signature on a computer that has the key.

Only needs Python, on any system.
"""
import hashlib
import json
import lzma
import os
import struct
import sys

BLOCK = 4096
CHUNK = 1024 * BLOCK
MAGIC = b"CENTUM1\n"
ZERO = bytes(BLOCK)


def chunks(path):
    with open(path, "rb") as file:
        while data := file.read(CHUNK):
            yield data


def pad(data):
    return data + bytes(-len(data) % BLOCK)


def changed_blocks(base, new):
    """Yields the number and the content of every block of the new image that differs from the base image."""
    with open(base, "rb") as old:
        for index, data in enumerate(chunks(new)):
            before = old.read(CHUNK)
            if data == before:
                continue
            for place in range(0, len(data), BLOCK):
                block = data[place:place + BLOCK]
                if block != before[place:place + BLOCK]:
                    yield (index * CHUNK + place) // BLOCK, block


def digest(data):
    return hashlib.blake2b(data, digest_size=16).digest()


def add(steps, target, source):
    """Source is a block of the base image, or None for zeros, or "new" for a block that comes with the patch."""
    if steps:
        start, count, first = steps[-1]
        follows = first + count == source if isinstance(first, int) and isinstance(source, int) else first == source
        if start + count == target and follows:
            steps[-1][1] += 1
            return
    steps.append([target, 1, source])


def make(base, new, patch, files):
    if os.path.getsize(new) % BLOCK or os.path.getsize(base) % BLOCK:
        sys.exit("The size of an image is not a multiple of 4096")
    known = {}
    for index, data in enumerate(chunks(base)):
        for place in range(0, len(data), BLOCK):
            known.setdefault(digest(data[place:place + BLOCK]), (index * CHUNK + place) // BLOCK)
    steps, fresh, places = [], [], {}
    for number, block in changed_blocks(base, new):
        places.setdefault(digest(block), []).append(number)
        if block == ZERO:
            add(steps, number, None)
        elif (source := known.get(digest(block))) is not None:
            add(steps, number, source)
        else:
            add(steps, number, "new")
            fresh.append(block)
    whole = hashlib.sha256()
    for data in chunks(new):
        whole.update(data)
    header = {
        "size": os.path.getsize(new),
        "sha256": whole.hexdigest(),
        "steps": steps,
        "files": {name: find(new, path, places) for name, path in files.items()},
    }
    text = json.dumps(header, separators=(",", ":")).encode()
    with open(patch, "wb") as file:
        file.write(MAGIC)
        with lzma.open(file, "wb", preset=6) as packed:
            packed.write(struct.pack("<I", len(text)) + text)
            for block in fresh:
                packed.write(block)
    print(f"{len(fresh) * BLOCK >> 20} MiB new, {os.path.getsize(patch) >> 20} MiB packed, {len(steps)} steps")


def find(image, path, places):
    """The position of a file in the image. It has to be there once and in one piece."""
    with open(path, "rb") as file:
        data = file.read()
    found = []
    with open(image, "rb") as file:
        for number in places.get(digest(pad(data[:BLOCK])), []):
            file.seek(number * BLOCK)
            if file.read(len(data)) == data:
                found.append(number * BLOCK)
    if len(found) != 1:
        sys.exit(f"{path} is in the image {len(found)} times in one piece, expected 1")
    return {"place": found[0], "size": len(data), "sha256": hashlib.sha256(data).hexdigest()}


def apply(base, patch, new, files):
    if os.path.exists(new):
        sys.exit(f"{new} already exists")
    with open(patch, "rb") as file:
        if file.read(len(MAGIC)) != MAGIC:
            sys.exit(f"{patch} is not a CentumOS patch")
        with lzma.open(file) as packed, open(base, "rb") as old, open(new, "wb") as out:
            header = json.loads(packed.read(struct.unpack("<I", packed.read(4))[0]))
            whole = hashlib.sha256()

            def put(data):
                whole.update(data)
                out.write(data)

            def copy(start, count):
                old.seek(start * BLOCK)
                left = count * BLOCK
                while left:
                    data = old.read(min(left, CHUNK))
                    if not data:
                        sys.exit("The base image is too short. Is it the right one?")
                    put(data)
                    left -= len(data)

            position = 0
            for start, count, source in header["steps"]:
                copy(position, start - position)
                if source is None or source == "new":
                    for _ in range(count):
                        put(packed.read(BLOCK) if source else ZERO)
                else:
                    copy(source, count)
                position = start + count
            copy(position, header["size"] // BLOCK - position)
    if whole.hexdigest() != header["sha256"]:
        os.remove(new)
        sys.exit("The result is wrong. Is this the right base image, unpacked?")
    print(f"{header['sha256']}  {new}")
    if files:
        replace(new, header["files"], files)


def replace(image, known, files):
    with open(image, "r+b") as out:
        ready = []
        for name, path in files.items():
            if name not in known:
                sys.exit(f"The patch has no file named {name}, only: {', '.join(known)}")
            place, size = known[name]["place"], known[name]["size"]
            with open(path, "rb") as file:
                data = file.read()
            out.seek(place)
            if hashlib.sha256(out.read(size)).hexdigest() != known[name]["sha256"]:
                sys.exit(f"{name} is not where the patch says")
            if len(data) != size:
                sys.exit(f"{path} has {len(data)} bytes, but {name} in the image has {size}")
            ready.append((name, place, data))
        for name, place, data in ready:
            out.seek(place)
            out.write(data)
            print(f"Replaced {name}")
    whole = hashlib.sha256()
    for data in chunks(image):
        whole.update(data)
    print(f"{whole.hexdigest()}  {image}")


def main():
    if len(sys.argv) < 5 or sys.argv[1] not in ("make", "apply") or not all("=" in item for item in sys.argv[5:]):
        sys.exit(__doc__)
    run = make if sys.argv[1] == "make" else apply
    run(*sys.argv[2:5], dict(item.split("=", 1) for item in sys.argv[5:]))


if __name__ == "__main__":
    main()
