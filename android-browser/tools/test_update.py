import gzip, struct, tempfile, unittest
from pathlib import Path
from make_update import make_patch, sha

def apply(source, patch):
    recipe = gzip.decompress(patch)
    assert recipe[:4] == b'CRP1'
    size = struct.unpack_from('>i', recipe, 4)[0]
    pos = 8
    out = bytearray()
    while len(out) < size:
        n = struct.unpack_from('>i', recipe, pos)[0]; pos += 4
        assert n != 0
        if n > 0:
            offset = struct.unpack_from('>i', recipe, pos)[0]; pos += 4
            out.extend(source[offset:offset+n])
        else:
            out.extend(recipe[pos:pos-n]); pos -= n
    assert len(out) == size and pos == len(recipe)
    return bytes(out)

class PatchTest(unittest.TestCase):
    def test_roundtrip(self):
        base = bytes(range(256))*4096
        for target in [base, b'changed'+base[128:]+b'end', b'unrelated content', b'']:
            p = make_patch(base,target)
            self.assertEqual(sha(apply(base,p)),sha(target))
    def test_smaller(self):
        base = bytes(range(256))*4096
        target = base[:1000]+b'new'+base[1003:]
        self.assertLess(len(make_patch(base,target)),len(target)*0.9)
if __name__ == '__main__':
    unittest.main()
