#!/usr/bin/env python3
"""Rewrites javac -target 8 class files for the J9 Foundation 1.1 VM of the
head unit: major version 52 -> 48 (Java 1.4) and every StackMapTable
attribute removed (1.4 VMs verify by type inference; the HMI also runs
with -noverify). Refuses classes that use anything newer than 1.4 at the
constant-pool level (invokedynamic, method handles, StringBuilder)."""
import struct
import sys


def downgrade(b):
    if b[:4] != b'\xca\xfe\xba\xbe':
        raise ValueError('not a class file')
    minor, major = struct.unpack_from('>HH', b, 4)
    if major > 52:
        raise ValueError('compile with -target 8')
    n = struct.unpack_from('>H', b, 8)[0]
    p, i, utf = 10, 1, {}
    while i < n:
        t = b[p]
        if t == 1:
            ln = struct.unpack_from('>H', b, p + 1)[0]
            utf[i] = b[p + 3:p + 3 + ln].decode('utf-8', 'replace')
            p += 3 + ln
        elif t in (3, 4):
            p += 5
        elif t in (5, 6):
            p += 9
            i += 1
        elif t in (7, 8, 16, 19, 20):
            p += 3
        elif t in (9, 10, 11, 12, 18):
            if t == 18:
                raise ValueError('invokedynamic not allowed')
            p += 5
        elif t == 15:
            raise ValueError('method handle not allowed')
        else:
            raise ValueError('cp tag %d' % t)
        i += 1
    for s in utf.values():
        if 'java/lang/StringBuilder' in s:
            raise ValueError('StringBuilder not in Foundation 1.1: use StringBuffer, no string +')
    out = bytearray(b[:4]) + struct.pack('>HH', 0, 48) + b[8:p]
    q = p + 6
    ifc = struct.unpack_from('>H', b, q)[0]
    q += 2 + 2 * ifc
    out += b[p:q]

    def attrs(q, out, in_code):
        cnt = struct.unpack_from('>H', b, q)[0]
        q += 2
        keep = []
        for _ in range(cnt):
            name, ln = struct.unpack_from('>HI', b, q)
            body = b[q + 6:q + 6 + ln]
            q += 6 + ln
            nm = utf.get(name)
            if nm == 'StackMapTable':
                continue
            if nm == 'Code':
                ms, ml, cl = struct.unpack_from('>HHI', body, 0)
                r = 8 + cl
                et = struct.unpack_from('>H', body, r)[0]
                r += 2 + 8 * et
                sub = bytearray()
                # reuse attrs() on the code body by temporarily indexing into it
                cnt2 = struct.unpack_from('>H', body, r)[0]
                r2, kept = r + 2, []
                for _ in range(cnt2):
                    n2, l2 = struct.unpack_from('>HI', body, r2)
                    if utf.get(n2) != 'StackMapTable':
                        kept.append(body[r2:r2 + 6 + l2])
                    r2 += 6 + l2
                nb = body[:r] + struct.pack('>H', len(kept)) + b''.join(kept)
                keep.append(struct.pack('>HI', name, len(nb)) + nb)
            else:
                keep.append(struct.pack('>HI', name, ln) + body)
        out += struct.pack('>H', len(keep)) + b''.join(keep)
        return q

    for _ in range(2):   # fields, methods
        cnt = struct.unpack_from('>H', b, q)[0]
        out += b[q:q + 2]
        q += 2
        for _ in range(cnt):
            out += b[q:q + 6]
            q = attrs(q + 6, out, False)
    q = attrs(q, out, False)
    if q != len(b):
        raise ValueError('trailing bytes')
    return bytes(out)


if __name__ == '__main__':
    for path in sys.argv[1:]:
        data = open(path, 'rb').read()
        open(path, 'wb').write(downgrade(data))
        print('48', path)
