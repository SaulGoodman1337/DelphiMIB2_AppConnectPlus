#!/usr/bin/env python3
"""Build local, non-flashable test executables from the exact original Delphi archive."""
import argparse
import hashlib
import json
from pathlib import Path
import tarfile

ARCHIVE_SHA = '4241058e0d69dfdfaf1b0d7569b5cd42cf8db9c57037d3d6da6e3fbf91d6346c'
ROOT = 'extbin/apps.tmp/bin/'
ORIGINALS = {
    'AndroidAuto': '797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0',
    'CarPlay': '7a80632c766769f1cb635d805aac3a7543d301f8bdf6d4e37c2ee71d608c54c0',
}


def sha(data):
    return hashlib.sha256(data).hexdigest()


def patch(data, changes):
    result = bytearray(data)
    expected = set()
    for offset, old_hex, new_hex in changes:
        old, new = bytes.fromhex(old_hex), bytes.fromhex(new_hex)
        if len(old) != len(new) or data[offset:offset+len(old)] != old:
            raise ValueError(f'Original bytes mismatch at {offset:#x}')
        expected.update(offset+i for i, (a, b) in enumerate(zip(old, new)) if a != b)
        result[offset:offset+len(old)] = new
    actual = {i for i, (a, b) in enumerate(zip(data, result)) if a != b}
    if len(result) != len(data) or actual != expected:
        raise ValueError('Unexpected binary differences')
    return bytes(result), sorted(actual)


def build(archive, output, aa_fps, cp_fps, credits):
    # Hold a single open descriptor for hashing and parsing; no file extraction to disk.
    candidates = {}
    with archive.open('rb') as src:
        h = hashlib.sha256()
        for block in iter(lambda: src.read(1024*1024), b''):
            h.update(block)
        if h.hexdigest() != ARCHIVE_SHA:
            raise ValueError('Unsupported archive SHA-256')
        src.seek(0)
        with tarfile.open(fileobj=src, mode='r:gz') as tar:
            for name, original_sha in ORIGINALS.items():
                entry = tar.getmember(ROOT + name)
                if not entry.isfile():
                    raise ValueError('Not a regular archive member: ' + name)
                with tar.extractfile(entry) as member:
                    data = member.read()
                if sha(data) != original_sha:
                    raise ValueError('Unsupported executable: ' + name)
                if name == 'AndroidAuto':
                    changes = [(0x25008, '0220a0e3', '3c20a0e3' if aa_fps == 60 else '0220a0e3'),
                               (0x24d94, '0410a0e3', f'{credits:02x}10a0e3')]
                else:
                    changes = [(0x33628, '1e00000000000000', '3c00000000000000' if cp_fps == 60 else '1e00000000000000')]
                new, diff = patch(data, changes)
                candidates[name] = (new, {'original_sha256': original_sha, 'candidate_sha256': sha(new), 'size': len(new), 'changed_offsets': [hex(i) for i in diff]})
    # New directory only; outputs are not executable, not an update package.
    output.mkdir(mode=0o700, parents=False, exist_ok=False)
    manifest = {'status': 'UNTESTED BENCH CANDIDATES - NOT FLASHABLE', 'archive_sha256': ARCHIVE_SHA,
                'android_auto_fps': aa_fps, 'carplay_fps': cp_fps, 'android_auto_credits': credits, 'files': {}}
    for name, (new, info) in candidates.items():
        filename = name + '.candidate'
        with (output / filename).open('xb') as f:
            f.write(new)
        (output / filename).chmod(0o600)
        manifest['files'][filename] = info
    (output / 'manifest.json').write_text(json.dumps(manifest, indent=2) + '\n', encoding='utf-8')
    print(json.dumps(manifest, indent=2))


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('archive', type=Path)
    p.add_argument('output', type=Path, help='New, nonexistent output directory')
    p.add_argument('--aa-fps', type=int, choices=(30, 60), default=60)
    p.add_argument('--cp-fps', type=int, choices=(30, 60), default=60)
    p.add_argument('--aa-credits', type=int, choices=(1, 2, 3, 4), default=4)
    a = p.parse_args()
    try:
        build(a.archive, a.output, a.aa_fps, a.cp_fps, a.aa_credits)
    except (OSError, ValueError, KeyError, tarfile.TarError) as e:
        p.exit(1, f'ERROR: {e}\n')


if __name__ == '__main__':
    main()
