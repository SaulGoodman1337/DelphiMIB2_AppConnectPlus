#!/usr/bin/env python3
"""Reproduce the exact RC3/RC4 bench reference files from the verified OEM AA backup.
Offline only. No target execution, device connection or installation.
"""
import argparse
import hashlib
from pathlib import Path

SHA = {
    "original/AndroidAuto": "797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0",
    "reference/AndroidAuto.RC3": "99942554085533605d15986f304a67619178cbf635bc86d8269837b68b7cd6e0",
    "patched/AndroidAuto.RC4-Bench-Identity": "50173987dcb4412b4b999958fa860f04d162e468bc54a6210602d26818254a61",
    "patched/AndroidAuto.RC3-4Credits": "b80670b5bb241611a44b5189298bd4ba4ba2d49d66b789e277ab26b46817c9bc",
}

def verify(path, data):
    if len(data) != 482967 or hashlib.sha256(data).hexdigest() != SHA[path]:
        raise ValueError("Unexpected binary: " + path)

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("oem", type=Path)
    p.add_argument("output", type=Path, help="new, nonexistent output directory")
    args = p.parse_args()
    o = args.oem.read_bytes()
    verify("original/AndroidAuto", o)
    r = bytearray(o)
    for off, old, new in [(0x24d94, 4, 1), (0x24df8, 160, 110), (0x25008, 2, 60)]:
        if r[off] != old:
            raise ValueError("Unexpected original byte")
        r[off] = new
    identity = bytearray(r)
    old = b"MIB Standard2 ZR Nav\x00\x00\x00\x00"
    new = b"Desktop Headunit\x00\x00\x00\x00\x00\x00\x00\x00"
    if identity[0x70b08:0x70b20] != old or len(old) != len(new):
        raise ValueError("Unexpected identity field")
    identity[0x70b08:0x70b20] = new
    credits = bytearray(r)
    credits[0x24d94] = 4
    payloads = dict(zip(SHA, [o, r, identity, credits]))
    for path, data in payloads.items():
        verify(path, data)
    args.output.mkdir(mode=0o700, exist_ok=False)
    for path, data in payloads.items():
        dst = args.output / path
        dst.parent.mkdir(exist_ok=True)
        dst.write_bytes(data)
        dst.chmod(0o600)
        print(path, SHA[path])

if __name__ == "__main__":
    main()
