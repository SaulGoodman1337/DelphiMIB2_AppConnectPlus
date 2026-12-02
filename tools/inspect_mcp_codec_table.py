#!/usr/bin/env python3
"""Read candidate MCP dispatch records; never infer codec support from pointers."""
import argparse
import struct
import hashlib
import tarfile
from pathlib import Path
from inspect_mcp import ARCHIVE_SHA, MCP_SHA, MEMBER, inspect

BASE = 0x85e0ea28
LOAD = 0x85c72b00
OFFSET = 0x278
SIZE = 0x1be742

def records(data, count):
    if not 2 <= count <= 16:
        raise ValueError("candidate count must be 2..16")
    if hashlib.sha256(data).hexdigest() != MCP_SHA:
        raise ValueError("unexpected MCP hash")
    start = BASE - LOAD + OFFSET
    if start < OFFSET or start + count * 16 > OFFSET + SIZE:
        raise ValueError("table window outside mapped record")
    rows = [struct.unpack_from("<4I", data, start + i * 16)
            for i in range(count)]
    if rows[1][0] != 0x85e0f263:
        raise ValueError("known H264 anchor mismatch")
    for i, row in enumerate(rows):
        for slot, ptr in enumerate(row):
            target = ptr & ~1
            kind = ("null" if ptr == 0 else
                    "mapped-thumb-candidate" if ptr & 1 and LOAD <= target < LOAD + SIZE else
                    "mapped-even-candidate" if LOAD <= target < LOAD + SIZE else "outside-record")
            yield i, slot, BASE + i * 16 + slot * 4, ptr, kind

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("archive", type=Path)
    p.add_argument("--candidate-count", type=int, default=2,
                   help="exploratory window, NOT proven table length")
    a = p.parse_args()
    with a.archive.open("rb") as f:
        h = hashlib.sha256()
        for block in iter(lambda: f.read(1024 * 1024), b""):
            h.update(block)
    if h.hexdigest() != ARCHIVE_SHA:
        p.error("unexpected archive hash")
    with tarfile.open(a.archive, "r:gz") as t:
        m = t.getmember(MEMBER)
        if not m.isfile():
            p.error("MCP member is not a regular file")
        with t.extractfile(m) as f:
            data = f.read()
    inspect(data)
    print("Candidate window only; table bounds and codec semantics unverified.")
    print("index slot address pointer classification")
    for i, s, va, ptr, kind in records(data, a.candidate_count):
        print(f"{i} {s} 0x{va:08x} 0x{ptr:08x} {kind}")

if __name__ == "__main__":
    main()
