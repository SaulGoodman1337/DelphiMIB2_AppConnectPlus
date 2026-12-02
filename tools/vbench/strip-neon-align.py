#!/usr/bin/env python3
"""Remove NEON alignment hints ([rX, :128] etc.) from vld/vst instructions.

GCC 4.4.2 for ARM aligns stack variables to 8 bytes only, so buffers declared
with 16/32/64 byte alignment can violate the hint and fault. Without the hint
the same load/store works for any address. Macro invocations are left alone
because the hint is a separate macro argument there.
Usage: strip-neon-align.py <file.S>...
"""
import re
import sys

INS = re.compile(r'^\s*(\d+:|[A-Za-z_0-9\\()]+:)?\s*(vld[1-4]|vst[1-4])(\.[a-z]?\d+)?\s')
HINT = re.compile(r',\s*:(16|32|64|128|256|\\[A-Za-z_0-9]+)\s*\]')

total = 0
for path in sys.argv[1:]:
    out = []
    for line in open(path, encoding='latin1'):
        if INS.match(line):
            line, k = HINT.subn(']', line)
            total += k
        out.append(line)
    open(path, 'w', encoding='latin1').write(''.join(out))
print('stripped', total)
