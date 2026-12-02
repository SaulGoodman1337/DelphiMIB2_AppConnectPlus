#!/usr/bin/env python3
"""VIP1.bin/VIP2.bin (Delphi MIB2, VIP_20191212_SOP4.1) statisch zerlegen.

Liest nur, veraendert nichts. Erzeugt:
  <out>/vip.elf        ELF32/ARM aus den Sektionen (fuer Ghidra: ARM:LE:32:Cortex)
  <out>/sections.txt   Sektionstabelle
  <out>/tables.txt     statische Tabellen (HiSIP-AIDs, Diag-FIDs, UDS-Dienste,
                       diag-Befehlsbaum, Thread-Tabelle, CAN-TP-RX-Tabelle)

Die Tabellenadressen gelten fuer genau diesen Build
(SHA-256 VIP1.bin e1892b72...1716). Bei anderem Build abbrechen.

Aufruf: python3 -I vip_unpack.py VIP1.bin out/
"""
import hashlib
import os
import struct
import sys

KNOWN = {
    "e1892b727050e11ae838a655f068e1bd9f4271fd6982d339611ab62fc0071716": "VIP1",
    "472a705499404ca38f9863d02b3b7c70f14cf195511db4ae95e75eda964f9ab9": "VIP2",
}


def parse(img):
    """Header ab 0x200: u32 0x100, u32 9, u32 6 (Anzahl), u32 2; dann je 0x54 Byte:
    u32 typ, char name[64], u32 off(rel. 0x200), u32 addr, u32 filesz, u32 memsz."""
    _, _, n, _ = struct.unpack_from("<4I", img, 0x200)
    secs = []
    p = 0x20C
    for _ in range(n):
        typ = struct.unpack_from("<I", img, p)[0]
        name = img[p + 4:p + 0x44].split(b"\0")[0].decode("ascii", "replace")
        off, addr, fs, ms = struct.unpack_from("<4I", img, p + 0x44)
        secs.append((typ, name, 0x200 + off, addr, fs, ms))
        p += 0x54
    return secs


def build_elf(img, secs, entry):
    segs = [(a, img[o:o + fs], ms) for (_, _, o, a, fs, ms) in secs if fs or ms]
    phoff = 52
    off = (phoff + 32 * len(segs) + 15) & ~15
    ph = b""
    body = b""
    cur = off
    for a, b, m in segs:
        ph += struct.pack("<8I", 1, cur if b else 0, a, a, len(b), m, 7, 4)
        body += b
        cur += len(b)
    eh = b"\x7fELF\x01\x01\x01" + b"\0" * 9 + struct.pack(
        "<HHIIIIIHHHHHH", 2, 40, 1, entry, phoff, 0, 0x05000000, 52, 32, len(segs), 40, 0, 0)
    out = eh + ph
    return out + b"\0" * (off - len(out)) + body


class Mem:
    def __init__(self, img, secs):
        self.m = [(a, img[o:o + fs]) for (_, _, o, a, fs, _) in secs if fs]

    def rd(self, a, n):
        for b, d in self.m:
            if b <= a < b + len(d):
                return d[a - b:a - b + n]
        return None

    def u32(self, a):
        x = self.rd(a, 4)
        return struct.unpack("<I", x)[0] if x and len(x) == 4 else None

    def s(self, a, maxl=300):
        if not a:
            return None
        x = self.rd(a, maxl)
        if not x:
            return None
        x = x.split(b"\0")[0]
        try:
            t = x.decode("ascii")
        except UnicodeDecodeError:
            return None
        return t if all(32 <= ord(c) < 127 or c in "\r\n\t" for c in t) else None


def tables(m, w):
    w("== HiSIP AID-Tabelle (0x80429b90, 19 x {u8 aid, char* name}) ==")
    for i in range(19):
        e = 0x80429B90 + 8 * i
        w("  AID 0x%02X %s" % (m.rd(e, 1)[0], (m.s(m.u32(e + 4)) or "").strip()))
    w("\n== Diagnose-FIDs (AID 0x06) ==")
    for name, a, n, st, fo in [("VIP->AP", 0x8042ACC8, 6, 8, 6), ("VIP->HKP", 0x8042AFA8, 5, 8, 6),
                                ("AP->VIP", 0x8042A6E8, 7, 12, 8), ("HKP->VIP", 0x8042A8D4, 6, 12, 8)]:
        w("  " + name)
        for i in range(n):
            e = a + st * i
            w("    FID 0x%02X %s" % (m.rd(e + fo, 1)[0], m.s(m.u32(e))))
    w("\n== UDS-Diensttabelle (0x801e066c, 28 x 12 Byte) ==")
    for i in range(28):
        e = 0x801E066C + 12 * i
        b = m.rd(e, 12)
        h = m.u32(e + 4)
        w("  SID 0x%02X handler=%s sessionmask=0x%04X" % (
            b[0], ("0x%08X" % h) if h else "-", struct.unpack("<H", b[10:12])[0]))
    w("\n== 'diag'-Befehlsbaum (0x801cd260, 108 x 16 Byte) ==")
    depth = 0
    for i in range(108):
        e = 0x801CD260 + 16 * i
        hlp, fn, nm = m.u32(e), m.u32(e + 4), m.u32(e + 8)
        typ = m.rd(e + 12, 1)[0]
        if typ == 1:
            depth -= 1
            continue
        if typ == 3:
            continue
        w("  %s%s%s" % ("  " * depth, m.s(nm) or "?",
                        ("  -- " + (m.s(hlp) or "").replace("\n", " ")[:110]) if hlp else ""))
        if typ == 0:
            depth += 1
    w("\n== Thread-Tabelle (0x801d724c, 24 x 28 Byte: name, id, prio, stack) ==")
    for i in range(24):
        e = 0x801D724C + 28 * i
        w("  %-14s id=%2d prio=%2d stack=0x%X" % (m.s(m.u32(e)), m.u32(e + 4), m.u32(e + 8), m.u32(e + 12)))
    w("\n== CAN-TP/Diag-RX-Tabelle (0x801e1688, 25 x 12 Byte: can_id, cfg*, flags) ==")
    for i in range(25):
        e = 0x801E1688 + 12 * i
        cid = m.u32(e)
        w("  CAN-ID 0x%X (%s) flags=0x%04X" % (cid, "29 bit" if cid > 0x7FF else "11 bit", m.u32(e + 8)))


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    img = open(sys.argv[1], "rb").read()
    h = hashlib.sha256(img).hexdigest()
    os.makedirs(sys.argv[2], exist_ok=True)
    secs = parse(img)
    with open(os.path.join(sys.argv[2], "sections.txt"), "w") as f:
        f.write("sha256 %s (%s)\nbuild %s\n" % (h, KNOWN.get(h, "UNBEKANNT"), img[0x3A:0x4D].decode("ascii", "replace")))
        for s in secs:
            f.write("typ=%d %-20s file=0x%06X addr=0x%08X filesz=0x%06X memsz=0x%06X\n" % s)
    vec = [s for s in secs if s[3] == 0x400][0]
    sp, reset = struct.unpack_from("<2I", img, vec[2])
    open(os.path.join(sys.argv[2], "vip.elf"), "wb").write(build_elf(img, secs, reset))
    if h not in KNOWN:
        print("Unbekannter Build: nur ELF erzeugt, Tabellenadressen nicht pruefbar.")
        return
    m = Mem(img, secs)
    lines = ["Vektortabelle @0x400: SP=0x%08X Reset=0x%08X" % (sp, reset), ""]
    tables(m, lines.append)
    open(os.path.join(sys.argv[2], "tables.txt"), "w").write("\n".join(lines) + "\n")
    print("ok:", sys.argv[2])


if __name__ == "__main__":
    main()
