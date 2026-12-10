#!/usr/bin/env python3
"""Schluessel fuer den inkrementellen Buildroot-Bau auf eigenen Runnern.

Aufruf (in dongle/buildroot):  br-keys.py <buildroot-commit>  -> JSON auf stdout
  global : Hash ueber alles, was einen kompletten Neubau verlangt (Buildroot-Stand, br-patches,
           defconfigs, Board-Skripte, Liste der Overlay-Dateien, build-image.sh, ...)
  pkgs   : {paket: hash} fuer Dateien, die nur ein Paket betreffen (external/package/<p>,
           external/patches/<p>, external/board/*/patches/<p>; Kernel-Config -> linux)
Overlay-Inhalte gehen nicht ein (werden bei jedem Bau neu nach target/ kopiert), wohl aber die
Dateiliste: geloeschte Overlay-Dateien blieben sonst in target/ liegen.
"""
import hashlib, json, os, sys

IGNORE_NAMES = {'README.md'}
def h(): return hashlib.sha256()

def main():
    br_commit = sys.argv[1] if len(sys.argv) > 1 else ''
    g = h(); g.update(('buildroot ' + br_commit + '\n').encode())
    pk = {}
    roots = ['external', 'br-patches', 'build-image.sh']
    files = []
    for r in roots:
        if os.path.isfile(r): files.append(r); continue
        for d, dn, fn in os.walk(r):
            dn.sort()
            for f in sorted(fn): files.append(os.path.join(d, f))
    for p in files:
        parts = p.split('/')
        if parts[-1] in IGNORE_NAMES or '/tests/' in p: continue
        if parts[-1].startswith('gen_') and parts[-1].endswith('_defconfig'): continue
        if 'rootfs_overlay' in parts:
            g.update(('overlay ' + p + '\n').encode()); continue
        pkg = None
        if len(parts) > 3 and parts[:2] == ['external', 'package']: pkg = parts[2]
        elif len(parts) > 3 and parts[:2] == ['external', 'patches']: pkg = parts[2]
        elif len(parts) > 4 and parts[:2] == ['external', 'board'] and parts[3] == 'patches': pkg = parts[4]
        elif len(parts) == 4 and parts[:2] == ['external', 'board'] and (parts[3].startswith('kernel') and ('config' in parts[3] or 'fragment' in parts[3])): pkg = 'linux'
        data = ('LINK ' + os.readlink(p)).encode() if os.path.islink(p) else open(p, 'rb').read()
        if pkg:
            x = pk.setdefault(pkg, h()); x.update(p.encode() + b'\0' + data + b'\0')
        else:
            g.update(p.encode() + b'\0' + data + b'\0')
    print(json.dumps({'global': g.hexdigest(), 'pkgs': {k: v.hexdigest() for k, v in sorted(pk.items())}}, indent=1))

if __name__ == '__main__':
    main()
