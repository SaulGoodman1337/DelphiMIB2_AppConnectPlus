#!/usr/bin/env python3
"""Import the verified original atlas into a local clone, without git writes."""
import argparse
import hashlib
from pathlib import Path
import zipfile

EXPECTED = '9a838bfe734b7a99f1d99ffe2073ec2cd218004fc7c939ce039bbd0966f304c2'

def sha(data):
    return hashlib.sha256(data).hexdigest()

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('archive', type=Path)
    p.add_argument('repo', type=Path)
    args = p.parse_args()
    if sha(args.archive.read_bytes()) != EXPECTED:
        p.error('Unexpected atlas archive SHA-256')
    dest = args.repo / 'research/androidauto-oem'
    with zipfile.ZipFile(args.archive) as z:
        if z.testzip() is not None:
            p.error('ZIP integrity failure')
        manifest = z.read('aa_oem_analysis/SHA256SUMS.txt')
        payload = {'SHA256SUMS.txt': manifest}
        for row in manifest.decode('ascii').splitlines():
            digest, name = row.split(maxsplit=1)
            if Path(name).name != name or name in payload:
                p.error('Invalid manifest name')
            data = z.read('aa_oem_analysis/' + name)
            if sha(data) != digest:
                p.error('Hash mismatch: ' + name)
            payload[name] = data
    dest.mkdir(parents=True, exist_ok=True)
    for name, data in payload.items():
        path = dest / name
        if path.is_symlink():
            p.error('Refusing symlink: ' + str(path))
        if path.exists() and path.read_bytes() != data:
            p.error('Existing file differs: ' + str(path))
    for name, data in payload.items():
        path = dest / name
        if not path.exists():
            path.write_bytes(data)
    print(f'PASS: {len(payload)} verified files in {dest}. No git commit performed.')

if __name__ == '__main__':
    main()
