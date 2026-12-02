#!/usr/bin/env python3
"""Read-only inspection of the original Delphi 08xx MCP container."""
import argparse
import hashlib
from pathlib import Path
import struct
import tarfile
import zlib

ARCHIVE_SHA = '4241058e0d69dfdfaf1b0d7569b5cd42cf8db9c57037d3d6da6e3fbf91d6346c'
MCP_SHA = '488588f4a7b6ff3570c5803aab0bccfffe3db2239bafe9f38dcb5226acb43ab5'
MEMBER = 'extbin/apps.tmp/bin/mcp.bin'
TABLE = 0x54
RECORD = struct.Struct('<5I')


def inspect(data):
    if hashlib.sha256(data).hexdigest() != MCP_SHA:
        raise ValueError('Unexpected MCP SHA-256; unsupported original.')
    if data[:4] != b'ELF\0' or struct.unpack_from('<I', data, 0x50)[0] != 7:
        raise ValueError('Unexpected container header.')
    print('MCP SHA-256 verified; custom ELF\\0 signature (not standard ELF).')
    print('Idx  File offset  Load address  File size   Mem size    CRC32')
    previous_end = TABLE + 7 * RECORD.size
    for i in range(7):
        offset, address, size, mem_size, crc = RECORD.unpack_from(data, TABLE + i * RECORD.size)
        if offset < previous_end or offset + size > len(data) or size > mem_size:
            raise ValueError(f'Invalid record {i}')
        if zlib.crc32(data[offset:offset + size]) != crc:
            raise ValueError(f'CRC mismatch in record {i}')
        previous_end = offset + size
        print(f'{i:3}  0x{offset:08x}   0x{address:08x}    0x{size:08x}  0x{mem_size:08x}  {crc:08x}')
    if previous_end != len(data):
        raise ValueError('Unexpected bytes after the last record.')
    # Confirm the Cortex-M Thumb reset vector and the ADR reference to the log.
    offset, address, size, _, _ = RECORD.unpack_from(data, TABLE + 2 * RECORD.size)
    reset = struct.unpack_from('<I', data, 0x13c)[0]
    if not reset & 1 or not address <= (reset & ~1) < address + size:
        raise ValueError('Unexpected reset vector.')
    print(f'Thumb reset vector: 0x{reset:08x}')
    insn = struct.unpack_from('<H', data, 0x1a8c96)[0]
    pc = (address + 0x1a8c96 - offset + 4) & ~3
    if insn & 0xf800 != 0xa000:
        raise ValueError('Unexpected ADR instruction.')
    target = pc + 4 * (insn & 0xff)
    target_offset = target - address + offset
    if target_offset != 0x1a8f84 or not data[target_offset:].startswith(b'[VP_Open] ChromaFormat: %d, displayDelay: %d, dpb: %d'):
        raise ValueError('Unexpected VP_Open log reference.')
    print(f'VP_Open format reference: VA 0x{target:08x}, file 0x{target_offset:x}')
    print('All checks passed. No firmware bytes modified or written.')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('archive', type=Path, help='Original EXTBIN_APPS.bin')
    args = parser.parse_args()
    try:
        digest = hashlib.sha256()
        with args.archive.open('rb') as src:
            for block in iter(lambda: src.read(1024 * 1024), b''):
                digest.update(block)
        if digest.hexdigest() != ARCHIVE_SHA:
            raise ValueError('Unexpected EXTBIN_APPS.bin SHA-256.')
        with tarfile.open(args.archive, 'r:gz') as archive:
            entry = archive.getmember(MEMBER)
            if not entry.isfile():
                raise ValueError('MCP archive member is not a regular file.')
            with archive.extractfile(entry) as src:
                inspect(src.read())
    except (OSError, ValueError, KeyError, tarfile.TarError, struct.error) as exc:
        parser.exit(1, f'ERROR: {exc}\n')


if __name__ == '__main__':
    main()
