#!/usr/bin/env python3
"""Checks for build_rc9.py. Usage: test_build_rc9.py /path/to/OEM/AndroidAuto"""
import shutil, struct, subprocess, sys, tempfile, unittest
from pathlib import Path
import build_rc9 as b

OEM_PATH = None


class Rc9(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.oem = Path(OEM_PATH).read_bytes()
        cls.rc9 = b.build(cls.oem)
        cls.base = b.rc7.rc6.build(cls.oem)['AndroidAuto.RC6-OEM-Identity']

    def test_layout(self):
        blob, _ = b.load_blob()
        self.assertEqual(len(self.rc9), b.CODE_OFF + len(blob))
        self.assertEqual(self.rc9[b.CODE_OFF:], blob)
        self.assertEqual(self.rc9[b.SIZE:b.CODE_OFF], bytes(b.CODE_OFF - b.SIZE))

    def test_only_expected_bytes_differ(self):
        allowed = set(range(b.rc7.FUNC_VA - b.VA_BASE, b.rc7.FUNC_END_VA - b.VA_BASE))
        for at, _, _ in b.CALLS:
            allowed |= set(range(at - b.VA_BASE, at - b.VA_BASE + 4))
        rw = b.rc7.PHDR_OFF + b.rc7.RW_INDEX * 32 + 20
        note = b.rc7.PHDR_OFF + b.NOTE_INDEX * 32
        allowed |= set(range(rw, rw + 4)) | set(range(note, note + 32))
        diff = {i for i in range(b.SIZE) if self.base[i] != self.rc9[i]}
        self.assertTrue(diff <= allowed, sorted(hex(x) for x in diff - allowed)[:8])

    def test_headers_and_calls(self):
        blob, syms = b.load_blob()
        ph = struct.unpack_from('<8I', self.rc9, b.rc7.PHDR_OFF + b.NOTE_INDEX * 32)
        self.assertEqual(ph, (1, b.CODE_OFF, b.CODE_VA, b.CODE_VA, len(blob), len(blob), 5, 0x1000))
        loads = [struct.unpack_from('<8I', self.rc9, b.rc7.PHDR_OFF + i * 32) for i in range(6)]
        vaddrs = [p[2] for p in loads if p[0] == 1]
        self.assertEqual(vaddrs, sorted(vaddrs))
        for at, _, name in b.CALLS:
            o = at - b.VA_BASE
            self.assertEqual(self.rc9[o:o + 4], b.blx(at, syms[name]))
        lo, hi = b.rc7.FUNC_VA - b.VA_BASE, b.rc7.FUNC_END_VA - b.VA_BASE
        self.assertEqual(self.rc9[lo:hi], b.rc7.UDF * ((hi - lo) // 4))

    def test_rejects_wrong_input(self):
        bad = bytearray(self.oem); bad[0x26c00] ^= 1
        with self.assertRaises(ValueError):
            b.build(bytes(bad))

    @unittest.skipUnless(shutil.which('clang') and shutil.which('ld.lld') and shutil.which('llvm-objcopy'), 'no clang')
    def test_blob_reproducible(self):
        with tempfile.TemporaryDirectory() as t:
            subprocess.run(['sh', str(b.HERE / 'build_blob.sh'), t], check=True,
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            self.assertEqual(b.sha((Path(t) / 'aa.bin').read_bytes()), b.BLOB_SHA)
            self.assertEqual((Path(t) / 'aa.sym').read_text(), (b.HERE / 'aa.sym').read_text())

    def test_emulation(self):
        try:
            import unicorn  # noqa: F401
        except ImportError:
            self.skipTest('no unicorn')
        with tempfile.TemporaryDirectory() as t:
            f = Path(t) / 'AndroidAuto.RC9a-Profiler'
            f.write_bytes(self.rc9)
            for script in (b.HERE / 'emu_rc9.py', b.HERE.parent / 'rc8-config' / 'emu_rc8.py'):
                r = subprocess.run([sys.executable, str(script), str(f)], capture_output=True, text=True)
                self.assertEqual(r.returncode, 0, script.name + r.stdout + r.stderr)


if __name__ == '__main__':
    OEM_PATH = sys.argv.pop(1)
    unittest.main()
