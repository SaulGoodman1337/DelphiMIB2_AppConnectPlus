#!/usr/bin/env python3
"""Stage the QNX SDP 6.5.0 win32 host toolchain and armle-v7 sysroot from the
owner's InstallShield payload (qnx_win32_setup.jar) into a scratch directory.

Preflight only: this is NOT a licensed installation. qcc still refuses to run
without the owner's license key; the official installer remains the reference.
Read-only on the jar; writes only below --dest. Every file is verified against
the MD5 that names it in the payload. Nothing is executed.

The jar stores each file zlib-compressed as <bean>/md5/<md5-of-content>; the
bean's 'index' (zlib chunks) maps md5 -> 2-byte length -> relative path.
"""
import argparse
import hashlib
import os
from pathlib import Path
import re
import struct
import zipfile
import zlib

DEFAULT = r'^(x86/(usr|etc|lib)|qnx6/(usr|armle-v7|etc))/'


def inflate_chunks(data):
    out, i = bytearray(), 0
    while True:
        j = data.find(b'\x78\x9c', i)
        if j < 0:
            return bytes(out)
        d = zlib.decompressobj()
        try:
            out += d.decompress(data[j:])
            i = len(data) - len(d.unused_data)
        except zlib.error:
            i = j + 2


def manifest(raw, hashes):
    rows = []
    for h in hashes:
        b, i = bytes.fromhex(h), 0
        while (j := raw.find(b, i)) >= 0:
            n = struct.unpack('>H', raw[j + 16:j + 18])[0]
            p = raw[j + 18:j + 18 + n]
            if 0 < n < 400 and all(33 <= c < 127 or c == 32 for c in p):
                rows.append((p.decode('ascii'), h))
            i = j + 1
    return sorted(set(rows))


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('jar', type=Path, help='qnx_win32_setup.jar copied from the SDP 6.5.0 DVD')
    ap.add_argument('--dest', type=Path, required=True)
    ap.add_argument('--include', default=DEFAULT, help='regex of relative paths to stage')
    ap.add_argument('--manifest', type=Path, help='write md5<TAB>path manifest')
    a = ap.parse_args()
    pat = re.compile(a.include)
    with zipfile.ZipFile(a.jar) as z:
        names = z.namelist()
        bean = next(n.split('/')[0] for n in names if n.endswith('/index') and '/md5/' not in n)
        store = {n.rsplit('/', 1)[1]: n for n in names if n.startswith(bean + '/md5/')}
        rows = manifest(inflate_chunks(z.read(f'{bean}/index')), store)
        if a.manifest:
            a.manifest.write_text(''.join(f'{h}\t{p}\n' for p, h in rows))
        dirs = {'/'.join(p.split('/')[:k]) for p, _ in rows for k in range(1, p.count('/') + 1)}
        staged = bad = 0
        for p, h in rows:
            if not pat.match(p) or p in dirs:
                continue
            try:
                data = z.read(store[h])
            except (zipfile.BadZipFile, zlib.error) as e:
                print(f'UNREADABLE {p}: {e}')
                bad += 1
                continue
            if hashlib.md5(data).hexdigest() != h:
                try:
                    data = zlib.decompress(data)
                except zlib.error:
                    pass
            if hashlib.md5(data).hexdigest() != h:
                print(f'MD5 MISMATCH {p}')
                bad += 1
                continue
            tgt = a.dest.joinpath(*p.split('/'))
            tgt.parent.mkdir(parents=True, exist_ok=True)
            tgt.write_bytes(data)
            staged += 1
    print(f'payload entries={len(rows)} staged={staged} errors={bad}')
    print(f'Set QNX_HOST={a.dest / "x86"} QNX_TARGET={a.dest / "qnx6"}; add QNX_HOST/usr/bin to PATH.')
    return 1 if bad else 0


if __name__ == '__main__':
    raise SystemExit(main())
