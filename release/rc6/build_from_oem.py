#!/usr/bin/env python3
"""Offline Delphi 08xx RC6 bench base. No installation or target execution."""
import argparse, hashlib, json
from pathlib import Path
OEM = '797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0'
RC3 = '99942554085533605d15986f304a67619178cbf635bc86d8269837b68b7cd6e0'
RC3_4 = 'b80670b5bb241611a44b5189298bd4ba4ba2d49d66b789e277ab26b46817c9bc'
DEV = 'cfbe90f6a63f0b852af12075070246b6c502136ee46e074754ce07ddec9b2c1d'
SIZE = 482967

def sha(data):
    return hashlib.sha256(data).hexdigest()

def replace(data, offset, old, new):
    if len(old) != len(new) or data[offset:offset+len(old)] != old:
        raise ValueError(f'Unexpected bytes at {offset:#x}')
    data[offset:offset+len(old)] = new

def patch(data, offset, old, new):
    replace(data, offset, bytes.fromhex(old), bytes.fromhex(new))

def build(oem):
    if len(oem) != SIZE or sha(oem) != OEM:
        raise ValueError('Not the documented OEM ELF')
    base = bytearray(oem)
    patch(base, 0x24d94, '0410a0e3', '0110a0e3')
    patch(base, 0x24df8, 'a030a0e3', '6e30a0e3')
    patch(base, 0x25008, '0220a0e3', '3c20a0e3')
    if sha(base) != RC3: raise ValueError('RC3 reference mismatch')
    patch(base, 0x24d94, '0110a0e3', '0410a0e3')
    if sha(base) != RC3_4: raise ValueError('RC3 four-credit reference mismatch')
    dev = bytearray(base)
    # Fixed-address ET_EXEC: local C-string loads; existing constructors/destructors retained.
    patch(dev, 0x1e1a8, 'fba0ffeb0030a0e1', 'e0300ae3163040e3')
    patch(dev, 0x1e1cc, 'f2a0ffeb0030a0e1', '083b00e3173040e3')
    replace(dev, 0x6a0e0, b'Delphi\0\0', b'Google\0\0')
    replace(dev, 0x70b08, b'MIB Standard2 ZR Nav'.ljust(24,b'\0'), b'Desktop Headunit'.ljust(24,b'\0'))
    if sha(dev) != DEV: raise ValueError('RC6 development candidate mismatch')
    return {'AndroidAuto.RC6-OEM-Identity': bytes(base), 'AndroidAuto.RC6-Dev-Bench': bytes(dev)}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('oem', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    oem = args.oem.read_bytes()
    outputs = build(oem)
    args.output.mkdir(exist_ok=False)
    manifest = {'oem_sha256':sha(oem),'status':'offline only; P0 HOLD; no autostart; Dev isolated bench only','files':{}}
    for name,data in outputs.items():
        changes = [{'offset':hex(i),'old':f'{a:02x}','new':f'{b:02x}'} for i,(a,b) in enumerate(zip(oem,data)) if a!=b]
        inverse = bytearray(data)
        for c in changes: inverse[int(c['offset'],16)] = int(c['old'],16)
        if len(data)!=SIZE or inverse!=oem: raise ValueError('Inverse verification failed')
        (args.output/name).write_bytes(data)
        manifest['files'][name]={'sha256':sha(data),'size':len(data),'byte_differences':len(changes),'changes':changes}
        print(name,sha(data),len(changes))
    (args.output/'manifest.json').write_text(json.dumps(manifest,indent=2)+'\n')

if __name__ == '__main__':
    main()
