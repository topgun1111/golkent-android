import gzip
import unittest

from make_update import apply_patch, int32, make_patch, sha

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


if __name__ == '__main__':
    unittest.main()
