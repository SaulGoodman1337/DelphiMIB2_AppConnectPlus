#!/usr/bin/env python3
"""Read-only validation of the exact Delphi 08xx research firmware."""
import argparse
import hashlib
from pathlib import Path
import tarfile

ARCHIVE_SHA = '4241058e0d69dfdfaf1b0d7569b5cd42cf8db9c57037d3d6da6e3fbf91d6346c'
ROOT = 'extbin/apps.tmp/'
# member, original SHA-256, offset, expected bytes, candidate bytes
PATCHES = (
    ('bin/AndroidAuto', '797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0', 0x25008, '0220a0e3', '3c20a0e3'),
    ('bin/CarPlay', '7a80632c766769f1cb635d805aac3a7543d301f8bdf6d4e37c2ee71d608c54c0', 0x33628, '1e00000000000000', '3c00000000000000'),
)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def file_digest(path):
    h = hashlib.sha256()
    with path.open('rb') as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b''):
            h.update(chunk)
    return h.hexdigest()


def verify(path):
    if file_digest(path) != ARCHIVE_SHA:
        raise ValueError('Unsupported archive SHA-256; stop without changes.')
    print('Original archive SHA-256 verified.')
    with tarfile.open(path, 'r:gz') as archive:
        for member, sha, offset, old_hex, new_hex in PATCHES:
            entry = archive.getmember(ROOT + member)
            if not entry.isfile():
                raise ValueError(f'Not a regular file: {member}')
            with archive.extractfile(entry) as f:
                data = f.read()
            if digest(data) != sha:
                raise ValueError(f'Original SHA-256 mismatch: {member}')
            old, new = bytes.fromhex(old_hex), bytes.fromhex(new_hex)
            if len(old) != len(new) or data[offset:offset + len(old)] != old:
                raise ValueError(f'Unexpected bytes: {member}')
            candidate = data[:offset] + new + data[offset + len(old):]
            changed = [i for i, (a, b) in enumerate(zip(data, candidate)) if a != b]
            if len(candidate) != len(data) or changed != [offset]:
                raise ValueError(f'Unexpected difference: {member}')
            print(f'{member}: offset 0x{offset:x}, {old.hex()} -> {new.hex()}')
            print(f'  Original SHA-256:  {sha}')
            print(f'  Candidate SHA-256: {digest(candidate)} (in memory only)')
    print('Static byte checks passed; no output binaries, no firmware installation.')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('archive', type=Path, help='Original EXTBIN_APPS.bin')
    args = parser.parse_args()
    try:
        verify(args.archive)
    except (OSError, ValueError, KeyError, tarfile.TarError) as exc:
        parser.exit(1, f'ERROR: {exc}\n')


if __name__ == '__main__':
    main()
