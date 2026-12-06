#!/usr/bin/env python3
"""Build direct-to-latest APK patches and the release update manifest."""
import argparse
import gzip
import io
import hashlib
import struct
from pathlib import Path
import json

BLOCK = 128
LIMIT = 50 * 1024 * 1024


def sha(data):
    return hashlib.sha256(data).hexdigest()


def int32(value):
    return struct.pack(">i", value)


def make_patch(source, target):
    blocks = {}
    for offset in range(0, len(source) - BLOCK + 1, BLOCK):
        blocks.setdefault(source[offset:offset + BLOCK], offset)

    recipe = bytearray(b"CRP1" + int32(len(target)))
    cursor = 0
    literal_start = 0
    while cursor + BLOCK <= len(target):
        offset = blocks.get(target[cursor:cursor + BLOCK])
        if offset is None:
            cursor += 1
            continue
        if literal_start < cursor:
            recipe.extend(int32(literal_start - cursor))
            recipe.extend(target[literal_start:cursor])
        length = BLOCK
        limit = min(len(source) - offset, len(target) - cursor)
        while length + 1024 <= limit and source[offset + length:offset + length + 1024] == target[cursor + length:cursor + length + 1024]:
            length += 1024
        while length < limit and source[offset + length] == target[cursor + length]:
            length += 1
        recipe.extend(int32(length) + int32(offset))
        cursor += length
        literal_start = cursor
    if literal_start < len(target):
        recipe.extend(int32(literal_start - len(target)))
        recipe.extend(target[literal_start:])
    return gzip.compress(recipe, mtime=0)


def apply_patch(source, patch, expected_size):
    with gzip.GzipFile(fileobj=io.BytesIO(patch), mode="rb") as recipe:
        def integer():
            data = recipe.read(4)
            if len(data) != 4:
                raise ValueError("Incomplete patch operation")
            return struct.unpack(">i", data)[0]

        if recipe.read(4) != b"CRP1" or integer() != expected_size:
            raise ValueError("Patch header mismatch")
        output = bytearray()
        while len(output) < expected_size:
            length = integer()
            if length == 0 or abs(length) > expected_size - len(output):
                raise ValueError("Invalid patch operation")
            if length > 0:
                offset = integer()
                if offset < 0 or offset + length > len(source):
                    raise ValueError("Invalid patch source range")
                output.extend(source[offset:offset + length])
            else:
                literal = recipe.read(-length)
                if len(literal) != -length:
                    raise ValueError("Truncated literal")
                output.extend(literal)
        if recipe.read(1):
            raise ValueError("Trailing patch data")
        return bytes(output)


def asset(name, data):
    return {"name": name, "size": len(data), "sha256": sha(data)}


def read_apk(path):
    if not 0 < path.stat().st_size <= LIMIT:
        raise ValueError(f"Unsupported APK size for {path.name}")
    return path.read_bytes()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("target", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("version_name")
    parser.add_argument("version_code", type=int)
    parser.add_argument("bases", nargs="*", help="CODE:PATH for each older release")
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    target = read_apk(args.target)
    apk = asset("Golkent.apk", target)
    (args.output / apk["name"]).write_bytes(target)
    patches = []
    seen = set()
    for base in args.bases:
        code, path = base.split(":", 1)
        code = int(code)
        if not 0 < code < args.version_code:
            raise ValueError(f"Base code {code} must be older than target code {args.version_code}")
        if code in seen:
            raise ValueError(f"Duplicate base code {code}")
        seen.add(code)
        source = read_apk(Path(path))
        patch = make_patch(source, target)
        if len(patch) >= len(target) * 0.90:
            continue
        if apply_patch(source, patch, len(target)) != target:
            raise ValueError(f"Patch verification failed for base code {code}")
        name = f"Golkent-{code}-to-{args.version_code}.crp"
        (args.output / name).write_bytes(patch)
        patches.append({**asset(name, patch), "fromVersionCode": code, "fromSha256": sha(source)})
    manifest = {"schema": 1, "versionCode": args.version_code, "versionName": args.version_name,
                "apk": apk, "patches": patches}
    (args.output / "update.json").write_text(json.dumps(manifest, indent=2) + "\n")


if __name__ == "__main__":
    main()
