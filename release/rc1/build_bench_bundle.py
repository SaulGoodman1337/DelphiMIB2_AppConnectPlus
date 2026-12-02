#!/usr/bin/env python3
"""Local-only Delphi 08xx FPS test kit. No installation or firmware repack."""
import argparse
import hashlib
import json
from pathlib import Path
import tarfile
import zipfile

ARCHIVE = '4241058e0d69dfdfaf1b0d7569b5cd42cf8db9c57037d3d6da6e3fbf91d6346c'
SPECS = {
    'AndroidAuto': (482967, 0x25008, '0220a0e3', '3c20a0e3', '797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0', '2bbc06adbca20ff93bc74cce41b1fcf9e396631ab55c943e06f30170d65c8f80'),
    'CarPlay': (644087, 0x33628, '1e00000000000000', '3c00000000000000', '7a80632c766769f1cb635d805aac3a7543d301f8bdf6d4e37c2ee71d608c54c0', '2ba26dccf93c3caa768431aed52f980184ff2dff78ed26d704c4a946a6366a6e'),
}

def sha(data):
    return hashlib.sha256(data).hexdigest()

def filespec(name):
    return 'rollback/'+name+'.original', 'test-60fps/'+name+'.candidate'

def validate(name, original, candidate):
    size, offset, old, new, h0, h1 = SPECS[name]
    old, new = bytes.fromhex(old), bytes.fromhex(new)
    if len(original) != size or len(candidate) != size or sha(original) != h0 or sha(candidate) != h1:
        raise ValueError(f'{name}: size/hash mismatch')
    if original[offset:offset+len(old)] != old or candidate[offset:offset+len(new)] != new:
        raise ValueError(f'{name}: unexpected instruction/literal')
    if candidate[:offset] != original[:offset] or candidate[offset+1:] != original[offset+1:]:
        raise ValueError(f'{name}: unexpected changes outside target byte')
    restored = candidate[:offset]+old[:1]+candidate[offset+1:]
    if restored != original:
        raise ValueError(f'{name}: rollback simulation failed')
    return {'size':size,'changed_offset':hex(offset),'original_sha256':h0,'candidate_sha256':h1,'reverse_simulation':'PASS'}

def build(archive, output, docs):
    payload = {}
    report = {}
    with archive.open('rb') as f:
        h = hashlib.sha256()
        for b in iter(lambda:f.read(1024*1024),b''): h.update(b)
        if h.hexdigest() != ARCHIVE: raise ValueError('Unsupported original archive')
        f.seek(0)
        with tarfile.open(fileobj=f,mode='r:gz') as t:
            for name, spec in SPECS.items():
                member = t.getmember('extbin/apps.tmp/bin/'+name)
                if not member.isfile() or member.size != spec[0]: raise ValueError('Unexpected archive member')
                with t.extractfile(member) as src: original = src.read()
                offset = spec[1]
                candidate = original[:offset]+b'\x3c'+original[offset+1:]
                report[name] = validate(name,original,candidate)
                report[name]['archive_mode'] = oct(member.mode)
                report[name]['archive_uid'] = member.uid
                report[name]['archive_gid'] = member.gid
                p0,p1 = filespec(name); payload[p0]=original; payload[p1]=candidate
    payload['manifest.json'] = (json.dumps({'status':'UNTESTED BENCH FILES; NOT FLASHABLE','source_sha256':ARCHIVE,'aa_credits':4,'files':report},indent=2)+'\n').encode()
    for name in ('README-DE.md','preflight.sh'):
        payload[name]=(docs/name).read_bytes()
    payload['build_bench_bundle.py']=Path(__file__).read_bytes()
    with zipfile.ZipFile(output,'x',compression=zipfile.ZIP_DEFLATED) as z:
        for p,data in payload.items():
            info=zipfile.ZipInfo(p); info.create_system=3; info.external_attr=0o100600<<16; info.compress_type=zipfile.ZIP_DEFLATED
            z.writestr(info,data)
    verify(output)

def verify(path):
    with zipfile.ZipFile(path) as z:
        if z.testzip() is not None: raise ValueError('ZIP CRC failure')
        if len(set(z.namelist()))!=len(z.namelist()): raise ValueError('Duplicate ZIP entry')
        for name in SPECS:
            p0,p1=filespec(name)
            print(name, json.dumps(validate(name,z.read(p0),z.read(p1))))
    print('PASS: both candidates and byte-exact rollback files; not a device test.')

def main():
    p=argparse.ArgumentParser(description=__doc__); sub=p.add_subparsers(dest='mode',required=True)
    b=sub.add_parser('build'); b.add_argument('archive',type=Path); b.add_argument('output',type=Path); b.add_argument('--docs',type=Path,default=Path(__file__).resolve().parent)
    v=sub.add_parser('verify'); v.add_argument('bundle',type=Path)
    a=p.parse_args()
    try:
        if a.mode=='build': build(a.archive,a.output,a.docs)
        else: verify(a.bundle)
    except (OSError,ValueError,KeyError,tarfile.TarError,zipfile.BadZipFile) as e: p.exit(1,f'ERROR: {e}\n')
if __name__=='__main__': main()
