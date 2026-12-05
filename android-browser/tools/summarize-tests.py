import pathlib
import xml.etree.ElementTree as ET
import os

files = list(pathlib.Path("android-browser/app/build/outputs/androidTest-results").rglob("TEST-*.xml"))
tests = failures = errors = skipped = 0
for path in files:
    root = ET.parse(path).getroot()
    tests += int(root.get("tests", "0"))
    failures += int(root.get("failures", "0"))
    errors += int(root.get("errors", "0"))
    skipped += int(root.get("skipped", "0"))
with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as out:
    out.write(f"## Android emulator tests\n\nTests: {tests} | Failures: {failures} | Errors: {errors} | Skipped: {skipped}\n")
if not files:
    print("No emulator test XML was produced.")
