"""Verify APK identity and create candidate assets from compatible GitHub Releases."""
import argparse
import json
import re
import subprocess
import sys
from pathlib import Path
from urllib.request import urlopen

from make_update import LIMIT, read_apk, sha

REPO = "topgun1111/golkent-android"
PACKAGE = "tr.golkent.portal"
VERSION = re.compile(r"(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)")


def fetch(url, limit):
    with urlopen(url, timeout=30) as response:
        data = response.read(limit + 1)
    if not 0 < len(data) <= limit:
        raise ValueError("Invalid release asset size")
    return data


def apk_identity(build_tools, path):
    aapt = subprocess.check_output([build_tools / "aapt", "dump", "badging", path], text=True)
    identity = re.search(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'",
                         aapt, re.MULTILINE)
    certs = subprocess.check_output(
        [build_tools / "apksigner", "verify", "--print-certs", path], text=True)
    digests = re.findall(r"^Signer #[0-9]+ certificate SHA-256 digest: ([a-f0-9]{64})$",
                         certs, re.MULTILINE)
    if not identity or identity[1] != PACKAGE or len(digests) != 1:
        raise ValueError("Unexpected APK package or signing certificate count")
    return int(identity[2]), identity[3], digests[0]


def release_asset(release, name, limit):
    tag = release["tag_name"]
    url = f"https://github.com/{REPO}/releases/download/{tag}/{name}"
    matches = [asset for asset in release["assets"] if asset["browser_download_url"] == url]
    if len(matches) != 1 or not 0 < matches[0]["size"] <= limit:
        raise ValueError(f"Missing or oversized {tag} asset: {name}")
    data = fetch(url, limit)
    if len(data) != matches[0]["size"]:
        raise ValueError(f"Unexpected size for {tag} asset: {name}")
    return data


def history(tag):
    releases = []
    for page in range(1, 11):
        items = json.loads(fetch(
            f"https://api.github.com/repos/{REPO}/releases?per_page=100&page={page}", 8 * 1024 * 1024))
        for release in items:
            name = release["tag_name"]
            if name == tag:
                raise ValueError("Target tag already has a GitHub Release")
            if (not release["draft"] and not release["prerelease"]
                    and name.startswith("v") and VERSION.fullmatch(name[1:])):
                releases.append(release)
        if len(items) < 100:
            return sorted(releases, key=lambda r: tuple(map(int, r["tag_name"][1:].split("."))), reverse=True)
    raise ValueError("Release history exceeded the pagination limit")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("build_tools", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("version", help="Semantic version with eight-character commit suffix")
    parser.add_argument("code", type=int)
    args = parser.parse_args()
    version, separator, commit = args.version.partition("-")
    if not VERSION.fullmatch(version) or not separator or not re.fullmatch("[a-f0-9]{8}", commit):
        raise ValueError("Invalid candidate version")
    read_apk(args.apk)
    code, name, signer = apk_identity(args.build_tools, args.apk)
    if code != args.code or code < 1 or name != args.version:
        raise ValueError("Candidate version does not match the build configuration")

    previous = history("v" + version)
    if previous and tuple(map(int, previous[0]["tag_name"][1:].split("."))) >= tuple(map(int, version.split("."))):
        raise ValueError("Candidate tag must be newer than existing stable releases")
    base_folder = args.output / "verified-bases"
    base_folder.mkdir(parents=True)
    bases = []
    newer_than = code
    for release in previous[:5]:
        tag = release["tag_name"]
        manifest = json.loads(release_asset(release, "update.json", 128 * 1024))
        base_code = manifest["versionCode"]
        base_name = manifest["versionName"]
        if (manifest["schema"] != 1 or type(base_code) is not int or not 0 < base_code < newer_than
                or not re.fullmatch(re.escape(tag[1:]) + "-[a-f0-9]{8}", base_name)):
            raise ValueError(f"Invalid or non-increasing release history at {tag}")
        data = release_asset(release, "Golkent.apk", LIMIT)
        expected = {"name": "Golkent.apk", "size": len(data), "sha256": sha(data)}
        if expected != manifest["apk"]:
            raise ValueError(f"Manifest does not match the APK for {tag}")
        path = base_folder / f"{base_code}.apk"
        path.write_bytes(data)
        if apk_identity(args.build_tools, path) != (base_code, base_name, signer):
            raise ValueError(f"APK identity or certificate mismatch for {tag}")
        bases.append(f"{base_code}:{path}")
        newer_than = base_code

    subprocess.run([sys.executable, Path(__file__).with_name("make_update.py"),
                    args.apk, args.output / "assets", args.version, str(code), *bases], check=True)
    print(f"Candidate {args.version}: verified signer {signer}, {len(bases)} prior APKs checked")


if __name__ == "__main__":
    main()
