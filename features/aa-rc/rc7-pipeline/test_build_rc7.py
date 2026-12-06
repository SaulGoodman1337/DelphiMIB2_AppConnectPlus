#!/usr/bin/env python3
"""Checks for build_rc7.py. Usage: test_build_rc7.py /path/to/OEM/AndroidAuto"""
import shutil, struct, subprocess, sys, tempfile, unittest
from pathlib import Path
import build_rc7 as b

OEM_PATH = None


class Rc7(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.oem = Path(OEM_PATH).read_bytes()
        cls.rc7 = b.build(cls.oem)
        cls.base = b.rc6.build(cls.oem)['AndroidAuto.RC6-OEM-Identity']

    def test_size_and_hash(self):
        self.assertEqual(len(self.rc7), b.SIZE)
        self.assertEqual(b.sha(self.base), b.RC3_4)

    def test_only_expected_regions_differ(self):
        allowed = set(range(b.FUNC_VA - b.VA_BASE, b.FUNC_END_VA - b.VA_BASE))
        for at, _, _ in b.REDIRECTS:
            allowed |= set(range(at - b.VA_BASE, at - b.VA_BASE + 4))
        ph = b.PHDR_OFF + b.RW_INDEX * b.PHDR_SIZE + 20
        allowed |= set(range(ph, ph + 4))
        diff = set(b.changes(self.base, self.rc7))
        self.assertTrue(diff <= allowed, sorted(diff - allowed)[:8])

    def test_redirects_and_header(self):
        _, syms = b.load_blob()
        for at, _, name in b.REDIRECTS:
            o = at - b.VA_BASE
            self.assertEqual(self.rc7[o:o + 4], b.bl(at, syms[name]))
        o = b.CALLER_VA - b.VA_BASE
        self.assertEqual(self.rc7[o:o + 4], b.bl(b.CALLER_VA, b.FUNC_VA))
        ph = b.PHDR_OFF + b.RW_INDEX * b.PHDR_SIZE
        self.assertEqual(struct.unpack_from('<8I', self.rc7, ph)[4:6], (b.RW_FILESZ, b.RW_MEMSZ_NEW))

    def test_rejects_wrong_input(self):
        bad = bytearray(self.oem); bad[0x26c00] ^= 1
        with self.assertRaises(ValueError):
            b.build(bytes(bad))
        with self.assertRaises(ValueError):
            b.build(self.oem[:-1])

    @unittest.skipUnless(shutil.which('clang') and shutil.which('ld.lld') and shutil.which('llvm-objcopy'), 'no clang')
    def test_blob_reproducible(self):
        with tempfile.TemporaryDirectory() as t:
            out = Path(t) / 'pipeline.bin'
            subprocess.run(['sh', str(b.HERE / 'build_blob.sh'), str(out)], check=True,
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            self.assertEqual(b.sha(out.read_bytes()), b.BLOB_SHA)
            self.assertEqual(out.with_suffix('.sym').read_text(), (b.HERE / 'pipeline.sym').read_text())


if __name__ == '__main__':
    OEM_PATH = sys.argv.pop(1)
    unittest.main()
