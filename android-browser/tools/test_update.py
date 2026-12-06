import gzip
import unittest
import json
import tempfile
from pathlib import Path
from unittest.mock import patch

from make_update import apply_patch, int32, make_patch, sha
import prepare_release

class PatchTest(unittest.TestCase):
    def test_roundtrip(self):
        base = bytes(range(256))*4096
        for target in [base, b'changed'+base[128:]+b'end', b'unrelated content', b'']:
            p = make_patch(base,target)
            self.assertEqual(sha(apply_patch(base,p,len(target))),sha(target))
    def test_smaller(self):
        base = bytes(range(256))*4096
        target = base[:1000]+b'new'+base[1003:]
        self.assertLess(len(make_patch(base,target)),len(target)*0.9)
    def test_bad_patch_rejected(self):
        for operations in [int32(0), int32(4), int32(3) + int32(-1),
                           int32(-3) + b"ab", int32(-3) + b"abc" + b"x"]:
            with self.subTest(operations=operations), self.assertRaises(ValueError):
                apply_patch(b"abc", gzip.compress(b"CRP1" + int32(3) + operations), 3)


class CandidateTest(unittest.TestCase):
    def prepare(self, output, base_signer):
        target = output / "target.apk"
        source = bytes(range(256)) * 64
        target.write_bytes(source + b"candidate")
        version = "1.0.1-12345678"
        base_version = "1.0.0-12345678"
        manifest = {
            "schema": 1,
            "versionCode": 1,
            "versionName": base_version,
            "apk": {"name": "Golkent.apk", "size": len(source), "sha256": sha(source)},
        }
        release = {"tag_name": "v1.0.0"}
        asset_bytes = [json.dumps(manifest).encode(), source]
        with patch("sys.argv", ["prepare_release.py", str(target), str(output),
                                str(output / "candidate"), version, "2"]), \
                patch.object(prepare_release, "apk_identity",
                             side_effect=[(2, version, "signer"), (1, base_version, base_signer)]), \
                patch.object(prepare_release, "history", return_value=[release]), \
                patch.object(prepare_release, "release_asset", side_effect=asset_bytes):
            prepare_release.main()
        return source, target.read_bytes()

    def test_candidate_contains_verified_patch(self):
        with tempfile.TemporaryDirectory() as temp:
            output = Path(temp)
            source, target = self.prepare(output, "signer")
            assets = output / "candidate" / "assets"
            manifest = json.loads((assets / "update.json").read_text())
            self.assertEqual(manifest["apk"]["sha256"], sha(target))
            delta, = manifest["patches"]
            self.assertEqual(delta["fromSha256"], sha(source))
            self.assertEqual(apply_patch(source, (assets / delta["name"]).read_bytes(), len(target)), target)

    def test_candidate_rejects_other_signer(self):
        with tempfile.TemporaryDirectory() as temp, self.assertRaisesRegex(ValueError, "certificate mismatch"):
            self.prepare(Path(temp), "other")


if __name__ == '__main__':
    unittest.main()
