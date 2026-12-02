#!/bin/sh
# Host test for pspatch: builds it for Linux and runs it against a sparse file
# laid out like the PhoneServer address space (offset = virtual address).
#   sh radio/test/run.sh <PhoneServer binary>
set -eu
here=$(cd "$(dirname "$0")" && pwd)
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
gcc -O2 -Wall -o "$t/pspatch" "$here/../pspatch.c"
python3 - "$1" "$t/as" <<'PY'
import sys
d=open(sys.argv[1],'rb').read()
with open(sys.argv[2],'wb') as f:
    f.seek(0x100000); f.write(d[:0x3cbd3c])          # text
    f.seek(0x4ccd3c); f.write(d[0x3cbd3c:0x3cbd3c+0x2498])  # data
    f.seek(0x4cec00); f.write((0x00008426).to_bytes(4,'little'))  # enabledFunctions_ (example)
    f.seek(0x503040); f.write((0x00080000).to_bytes(4,'little'))  # disabled incl. PANU (example)
    f.seek(0x506950); f.write(b'\0')
PY
export PSPATCH_AS="$t/as"
export PSPATCH_STATE="$t/state"
fail=0
chk() { if echo "$1" | grep -q "$2"; then :; else echo "FAIL: erwartet '$2' in:"; echo "$1"; fail=1; fi; }
o=$("$t/pspatch" check); chk "$o" "signatur=ok"; chk "$o" "p1_tabelle=original"; chk "$o" "p2_code=original"; chk "$o" "panu_angefragt=nein"
o=$("$t/pspatch" probe); chk "$o" "probe=ok"
o=$("$t/pspatch" apply); chk "$o" "OK gepatcht"; chk "$o" "p1_tabelle=gepatcht"; chk "$o" "p2_code=gepatcht"; chk "$o" "enabled=0x00088426 disabled=0x00000000 panu_angefragt=ja"
o=$("$t/pspatch" apply); chk "$o" "OK gepatcht"
o=$("$t/pspatch" undo); chk "$o" "p1_tabelle=original"; chk "$o" "p2_code=original"; chk "$o" "enabled=0x00008426 disabled=0x00080000"
# wrong firmware: corrupt signature -> nothing written
printf 'X' | dd of="$t/as" bs=1 seek=$((0x4b68c4)) conv=notrunc 2>/dev/null
o=$("$t/pspatch" apply || true); chk "$o" "nichts geschrieben"; chk "$o" "p1_tabelle=original"
[ $fail -eq 0 ] && echo "pspatch host test OK" || { echo "pspatch host test FAILED"; exit 1; }
