#!/usr/bin/env python3
"""CP1-Video: build the CarPlay variant files from the exact OEM originals.

  libScreenStream.so.CP1  libScreenStream.so (OEM sha 8ade6d6f..) + cp.bin:
      third PT_LOAD (former PT_NOTE) at VA 0xd000 / file 0xc000 with the
      code blob, RW PT_LOAD p_memsz 0x400 -> 0x9d0 (state 0xca40..0xd000),
      four bl call sites redirected (see cp.c). Nothing else changes.
  libAirPlay.so.RX        libAirPlay.so (OEM sha ff1f00e4..): the two
      SetCurrentThreadPriority constants of the AirPlay audio receive thread
      (RTP jitter buffer, 0x1507c: 14 -> 22) and the timing thread
      (0x13de8: 15 -> 23) are raised above the screen thread (prio= in
      cp.cfg, e.g. 21), so a busy video thread cannot starve the audio.
      The screen thread constant (0x12d90: 13) stays, CP1 sets it at run time.
  CarPlay.CP60            bin/CarPlay (OEM sha 7a80632c..): maxFPS literal
      0x33628 (VLDR at 0x1334a8 -> CFObjectSetPropertyInt64 "maxFPS") 30 -> 60.

usage: build_cp1.py <dir with libScreenStream.so, libAirPlay.so, CarPlay> <outdir>
"""
import hashlib, json, struct, sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
SS_SHA = '8ade6d6f458c1e1fa99caa508b7fcfe6df0177f639d67a58f4293a5583c3c769'
AP_SHA = 'ff1f00e43394c451c8578e4f7e237d0a58ebe9916a8d7b3e25e6132ff8392791'
CP_SHA = '7a80632c766769f1cb635d805aac3a7543d301f8bdf6d4e37c2ee71d608c54c0'
SS_SIZE, AP_SIZE, CP_SIZE = 48955, 160384, 644087

BLOB_VA, BLOB_OFF, BLOB_MAX = 0xd000, 0xc000, 0x2000
RW_PHDR, NOTE_PHDR, PHOFF = 1, 3, 0x34
RW_MEMSZ_OLD, RW_MEMSZ_NEW = 0x400, 0x9d0
# (call site, expected OEM PLT target, new symbol)
CALLS = [
    (0x4710, 0x23fc, 'cp_buffers'),   # screen_create_window_buffers(win, 2)
    (0x5368, 0x1fe8, 'cp_copy'),      # memcpy in gfxDisplayFrame
    (0x53c8, 0x2378, 'cp_post'),      # screen_post_window in gfxDisplayFrame
    (0x413c, 0x230c, 'cp_decode'),    # VP_Decode in ScreenStreamProcessData
]
AP_PATCH = [(0x1507c, 0xe3a0000e, 0xe3a00016),   # audio rx thread 14 -> 22
            (0x13de8, 0xe3a0000f, 0xe3a00017)]   # timing thread 15 -> 23
AP_KEEP = (0x12d90, 0xe3a0000d)                  # screen thread 13 (unchanged)
CP_FPS = (0x33628, bytes([30, 0, 0, 0, 0, 0, 0, 0]), bytes([60, 0, 0, 0, 0, 0, 0, 0]))


def sha(b):
    return hashlib.sha256(b).hexdigest()


def bl(src, dst):
    off = (dst - (src + 8)) >> 2
    assert -(1 << 23) <= off < (1 << 23)
    return 0xeb000000 | (off & 0xffffff)


def bl_target(src, word):
    assert word >> 24 == 0xeb, hex(word)
    off = word & 0xffffff
    if off & 0x800000:
        off -= 1 << 24
    return src + 8 + (off << 2)


def u32(b, o):
    return struct.unpack_from('<I', b, o)[0]


def load(path, want_sha, want_size):
    b = Path(path).read_bytes()
    if len(b) != want_size or sha(b) != want_sha:
        raise SystemExit('%s: not the OEM original (size %d, sha %s)' % (path, len(b), sha(b)))
    return b


def build_ss(src, blob, syms):
    b = bytearray(src)
    assert len(blob) <= BLOB_MAX
    # program headers
    t, off, va, pa, fs, ms, fl, al = struct.unpack_from('<8I', b, PHOFF + 0x20 * NOTE_PHDR)
    assert (t, fs, ms) == (4, 0x18, 0x18), 'phdr 3 is not the OEM PT_NOTE'
    struct.pack_into('<8I', b, PHOFF + 0x20 * NOTE_PHDR, 1, BLOB_OFF, BLOB_VA, BLOB_VA, len(blob), len(blob), 5, 0x1000)
    t, off, va, pa, fs, ms, fl, al = struct.unpack_from('<8I', b, PHOFF + 0x20 * RW_PHDR)
    assert (t, va, ms, fl) == (1, 0xc630, RW_MEMSZ_OLD, 6), 'phdr 1 is not the OEM RW PT_LOAD'
    assert va + RW_MEMSZ_NEW == BLOB_VA
    struct.pack_into('<I', b, PHOFF + 0x20 * RW_PHDR + 0x14, RW_MEMSZ_NEW)
    for site, oem, name in CALLS:
        assert bl_target(site, u32(b, site)) == oem, 'call site %x changed' % site
        struct.pack_into('<I', b, site, bl(site, syms[name]))
    assert len(b) <= BLOB_OFF
    b += bytes(BLOB_OFF - len(b)) + blob
    return bytes(b)


def build_ap(src):
    b = bytearray(src)
    assert u32(b, AP_KEEP[0]) == AP_KEEP[1]
    for o, old, new in AP_PATCH:
        assert u32(b, o) == old, 'libAirPlay %x changed' % o
        struct.pack_into('<I', b, o, new)
    return bytes(b)


def build_cp(src):
    b = bytearray(src)
    o, old, new = CP_FPS
    assert b[o:o + 8] == old
    b[o:o + 8] = new
    return bytes(b)


def read_syms(path):
    return {l.split()[0]: int(l.split()[1], 16) for l in Path(path).read_text().split('\n') if l.strip()}


def main(argv):
    if len(argv) != 3:
        raise SystemExit(__doc__)
    src, out = Path(argv[1]), Path(argv[2])
    blob = (HERE / 'cp.bin').read_bytes()
    syms = read_syms(HERE / 'cp.sym')
    ss = build_ss(load(src / 'libScreenStream.so', SS_SHA, SS_SIZE), blob, syms)
    ap = build_ap(load(src / 'libAirPlay.so', AP_SHA, AP_SIZE))
    cp = build_cp(load(src / 'CarPlay', CP_SHA, CP_SIZE))
    out.mkdir(parents=True, exist_ok=True)
    files = {'libScreenStream.so.CP1': ss, 'libAirPlay.so.RX': ap, 'CarPlay.CP60': cp}
    for n, d in files.items():
        (out / n).write_bytes(d)
    man = {'variant': 'CP1-Video', 'firmware': 'MST2_EU_VW_P0879D',
           'inputs': {'libScreenStream.so': SS_SHA, 'libAirPlay.so': AP_SHA, 'CarPlay': CP_SHA},
           'outputs': {n: {'sha256': sha(d), 'size': len(d)} for n, d in files.items()},
           'blob': {'sha256': sha(blob), 'size': len(blob), 'va': hex(BLOB_VA)}}
    (out / 'manifest.json').write_text(json.dumps(man, indent=1) + '\n')
    print(json.dumps(man['outputs'], indent=1))


if __name__ == '__main__':
    main(sys.argv)
