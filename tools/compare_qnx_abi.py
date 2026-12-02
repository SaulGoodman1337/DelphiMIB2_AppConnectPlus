#!/usr/bin/env python3
"""Offline ABI comparison of OEM QNX ARM ELF files against an SDK sysroot.

Reads ELF files with readelf only; never executes target binaries, never
contacts a radio and never writes outside --json. For every OEM ELF it reports
header/loader/ARM attribute facts and checks which undefined dynamic symbols
are exported by the sysroot copy of each DT_NEEDED library.

Libraries that are not part of the SDK (OEM/Harman/Delphi libraries) are
reported as "not in sysroot" and their imports are not judged.
"""
import argparse
import json
import os
from pathlib import Path
import re
import shutil
import subprocess


def readelf(tool, *args):
    p = subprocess.run([tool, *args], stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                       text=True, errors='replace', env={**os.environ, 'LC_ALL': 'C'}, timeout=120)
    if p.returncode:
        raise ValueError(f'readelf {" ".join(args)} exited {p.returncode}:\n{p.stdout}')
    return p.stdout


def facts(tool, path):
    hdr = readelf(tool, '-hlWd', str(path))
    attrs = readelf(tool, '-A', str(path))
    comment = ''
    try:
        comment = readelf(tool, '-p', '.comment', str(path))
    except ValueError:
        pass
    def grab(pattern, text=hdr):
        m = re.search(pattern, text, re.M)
        return m.group(1).strip() if m else None
    return {
        'class': grab(r'Class:\s+(\S+)'),
        'data': grab(r'Data:\s+(.+)$'),
        'machine': grab(r'Machine:\s+(.+)$'),
        'flags': grab(r'Flags:\s+(.+)$'),
        'interpreter': grab(r'Requesting program interpreter: ([^\]]+)\]'),
        'soname': grab(r'\(SONAME\).*\[([^\]]+)\]'),
        'needed': re.findall(r'\(NEEDED\).*\[([^\]]+)\]', hdr),
        'arm_attributes': {k: v.strip() for k, v in re.findall(r'^\s*(Tag_\w+):\s*(.+)$', attrs, re.M)},
        'compilers': sorted(set(re.findall(r'(GCC: \(GNU\) [\w.]+)', comment))),
    }


SYM = re.compile(r'^\s*\d+:\s+[0-9a-f]+\s+\d+\s+(\w+)\s+(\w+)\s+\w+\s+(\S+)\s+(\S+)')


def dynsyms(tool, path):
    defined, undefined = set(), set()
    for line in readelf(tool, '--dyn-syms', '-W', str(path)).splitlines():
        m = SYM.match(line)
        if not m:
            continue
        typ, bind, ndx, name = m.groups()
        name = name.split('@')[0]
        if not name or typ == 'SECTION':
            continue
        if ndx == 'UND':
            if bind != 'WEAK':
                undefined.add(name)
        elif bind in ('GLOBAL', 'WEAK'):
            defined.add(name)
    return defined, undefined


def find_lib(roots, name):
    for root in roots:
        p = root / name
        if p.is_file():
            return p
    return None


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('elf', nargs='+', type=Path, help='OEM ELF files (local extracted copies)')
    ap.add_argument('--sysroot', type=Path, required=True,
                    help='QNX_TARGET/armle-v7 of the SDK under test')
    ap.add_argument('--readelf', default=shutil.which('ntoarmv7-readelf') or shutil.which('readelf'))
    ap.add_argument('--json', type=Path, help='write machine-readable report')
    a = ap.parse_args()
    if not a.readelf:
        ap.exit(1, 'ERROR: readelf not found\n')
    roots = [a.sysroot / d for d in ('lib', 'usr/lib', 'lib/dll', 'usr/lib/graphics', 'opt/lib')]
    cache, report = {}, {}
    for elf in a.elf:
        f = facts(a.readelf, elf)
        _, und = dynsyms(a.readelf, elf)
        providers = {}
        exported = set()
        for lib in f['needed']:
            p = find_lib(roots, lib)
            if not p:
                providers[lib] = None
                continue
            if p not in cache:
                cache[p] = dynsyms(a.readelf, p)[0]
            providers[lib] = str(p.relative_to(a.sysroot)).replace('\\', '/')
            exported |= cache[p]
        sdk_libs = [l for l, p in providers.items() if p]
        missing_sdk = [l for l, p in providers.items() if not p]
        # A symbol counts as resolved if any NEEDED SDK library exports it. Unresolved
        # symbols may legitimately come from OEM libraries that are not in the sysroot.
        unresolved = sorted(und - exported)
        f.update({'sdk_providers': providers, 'undefined_total': len(und),
                  'resolved_by_sdk': len(und & exported), 'unresolved': unresolved})
        report[elf.name] = f
        print(f'== {elf.name}')
        print(f"   {f['class']} {f['machine']} flags={f['flags']} interp={f['interpreter']}")
        print(f"   FP_arch={f['arm_attributes'].get('Tag_FP_arch') or f['arm_attributes'].get('Tag_VFP_arch')}"
              f" VFP_args={f['arm_attributes'].get('Tag_ABI_VFP_args', 'n/a (softfp/base)')}"
              f" compilers={', '.join(f['compilers']) or 'n/a'}")
        print(f"   NEEDED in SDK: {', '.join(sdk_libs) or '-'}")
        print(f"   NEEDED not in SDK: {', '.join(missing_sdk) or '-'}")
        print(f"   undefined={len(und)} resolved_by_sdk={len(und & exported)} other={len(unresolved)}")
    if a.json:
        a.json.write_text(json.dumps(report, indent=2, sort_keys=True))
    print('Static comparison only; runtime compatibility on the target is not established.')


if __name__ == '__main__':
    main()
