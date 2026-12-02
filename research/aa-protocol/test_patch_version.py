#!/usr/bin/env python3
"""Hosttest: python3 test_patch_version.py <OEM libautoreceiver.so.1>

Prueft: nur 2 Bytes geaendert, Disassembly der Versionsanfrage (Capstone),
dass die Funktion weiterhin 00 01 00 01 00 <minor> baut, falsche Eingaben werden abgelehnt.
"""
import sys
import unittest

import patch_version as pv

LIB = None


class T(unittest.TestCase):
    def setUp(self):
        self.oem = open(LIB, "rb").read()

    def test_only_two_bytes(self):
        for m in (6, 7):
            out = pv.patch(self.oem, m)
            diff = [i for i in range(len(out)) if out[i] != self.oem[i]]
            self.assertEqual(diff, [0x75004, 0x7503c, 0x7f7b4, 0x7f7b5, 0x7f7b8, 0x7f7b9, 0x7f7ba, 0x7f7bb])
            keep = pv.patch(self.oem, m, drop_unknown=False)
            self.assertEqual([i for i in range(len(keep)) if keep[i] != self.oem[i]], [0x75004, 0x7503c])
            self.assertEqual(out[0x75004], m)

    def test_disassembly_builds_request(self):
        import capstone
        out = pv.patch(self.oem, 7)
        md = capstone.Cs(capstone.CS_ARCH_ARM, capstone.CS_MODE_ARM)
        ins = list(md.disasm(out[0x74fc0:0x74fc0 + 0xac], 0x74fc0))
        # Emuliere die Byte-Stores in den 6-Byte-Puffer (r0/r4 = Puffer, r3 = Zeiger mit Writeback)
        buf = bytearray(6); regs = {}
        for i in ins:
            if i.address > 0x75008:
                break
            ops = i.op_str.replace(" ", "")
            if i.mnemonic == "mov" and "#" in ops:
                r, v = ops.split(",#"); regs[r] = int(v, 0)
            elif i.mnemonic == "mov" and ops == "r3,r0":
                regs["r3"] = 0
            elif i.mnemonic == "mov" and ops == "r4,r0":
                pass
            elif i.mnemonic == "strb":
                src, rest = ops.split(",", 1)
                base = rest.strip("[]!").split(",")
                off = int(base[1].lstrip("#"), 0) if len(base) > 1 else 0
                addr = (regs.get(base[0], 0) if base[0] == "r3" else 0) + off
                if rest.endswith("!"):
                    regs[base[0]] = addr
                buf[addr] = regs[src]
        self.assertEqual(bytes(buf), bytes([0, 1, 0, 1, 0, 7]))

    def test_drop_unknown_is_unconditional_return(self):
        import capstone
        out = pv.patch(self.oem, 7)
        md = capstone.Cs(capstone.CS_ARCH_ARM, capstone.CS_MODE_ARM)
        ins = list(md.disasm(out[0x7f7b0:0x7f7bc], 0x7f7b0))
        self.assertEqual([i.mnemonic for i in ins], ["bl", "add", "pop"])  # Log, dann Ruecksprung
        self.assertEqual(ins[1].op_str, "sp, sp, #0x14")
        self.assertEqual(ins[2].op_str, "{r4, r5, pc}")
        # Prolog: push {r4,r5,lr}; sub sp,#0x14 -> Epilog passt
        pro = list(md.disasm(out[0x7f780:0x7f788], 0x7f780))
        self.assertEqual((pro[0].op_str, pro[1].op_str), ("{r4, r5, lr}", "sp, sp, #0x14"))

    def test_major_61_request(self):
        """6.1: Puffer 00 01 00 06 00 01, nur die dokumentierten Bytes, Log-Major 6."""
        import capstone
        out = pv.patch(self.oem, 1, major=6)
        diff = sorted({i for i in range(len(out)) if out[i] != self.oem[i]})
        allowed = set(range(0x74ff0, 0x74ffc)) | {0x75004, 0x7503c, 0x75058} | set(range(0x7f7b4, 0x7f7bc))
        self.assertTrue(set(diff) <= allowed, [hex(i) for i in diff])
        md = capstone.Cs(capstone.CS_ARCH_ARM, capstone.CS_MODE_ARM)
        buf, regs = bytearray(6), {"r0": 0}
        for i in md.disasm(out[0x74fe0:0x7500c], 0x74fe0):
            ops = i.op_str.replace(" ", "")
            if i.mnemonic == "mov" and "#" in ops:
                r, v = ops.split(",#"); regs[r] = int(v, 0)
            elif i.mnemonic == "mov":
                d, sr = ops.split(","); regs[d] = regs[sr]
            elif i.mnemonic == "strb":
                src, rest = ops.split(",", 1)
                base = rest.strip("[]!").split(",")
                addr = regs[base[0]] + (int(base[1].lstrip("#"), 0) if len(base) > 1 else 0)
                if rest.endswith("!"):
                    regs[base[0]] = addr
                buf[addr] = regs[src]
            else:
                self.fail(f"unerwarteter Befehl {i.mnemonic} {i.op_str}")
        self.assertEqual(bytes(buf), bytes([0, 1, 0, 6, 0, 1]))
        self.assertEqual(out[0x75058], 6)
        self.assertEqual(out[0x7503c], 1)

    def test_rejects_wrong_input(self):
        with self.assertRaises(ValueError):
            pv.patch(self.oem[:-1] + bytes([self.oem[-1] ^ 1]), 7)
        with self.assertRaises(ValueError):
            pv.patch(self.oem, 3)
        with self.assertRaises(ValueError):
            pv.patch(pv.patch(self.oem, 7), 6)  # schon gepatcht -> Hash passt nicht

    def test_reproducible(self):
        self.assertEqual(pv.patch(self.oem, 7), pv.patch(self.oem, 7))


if __name__ == "__main__":
    LIB = sys.argv.pop(1)
    unittest.main(verbosity=2)
