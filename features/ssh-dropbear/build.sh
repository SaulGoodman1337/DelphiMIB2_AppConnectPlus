#!/bin/sh
# Baut Dropbear 2022.83 fuer MIB2 Delphi (QNX 6.5.0 armle-v7) mit ntoarmv7-gcc 4.4.2
# aus dem SDP-6.5.0-ISO ueber tools/qnx_cc.py und schnuert das SD-Paket.
#
# Voraussetzungen: QNX_HOST/QNX_TARGET gesetzt, $QNX_HOST/usr/bin im PATH
# (Linux-Host: i386-Laufzeit noetig, z. B. libc6:i386), git, make, python3.
#
#   sh features/ssh-dropbear/build.sh <ausgabeordner> [passwort]
#
# Ohne Passwort fragt mkpass.py interaktiv. Das Passwort landet nur als
# gesalzener SHA-256-Hash in <ausgabeordner>/ssh/password, nie im Repo.
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
REPO=$(cd "$HERE/../.." && pwd)
OUT=${1:?Ausgabeordner angeben}
PASS=${2:-}
TAG=DROPBEAR_2022.83
COMMIT=a4689e25ec85904b9111f4e96d3994ff17b1c3e6
WORK=${WORK:-$(mktemp -d)}

[ -f "$REPO/tools/qnx_cc.py" ] || { echo "tools/qnx_cc.py fehlt (Issue #8)"; exit 1; }
command -v ntoarmv7-gcc >/dev/null || { echo "ntoarmv7-gcc nicht im PATH"; exit 1; }

git clone -q --depth 1 --branch $TAG https://github.com/mkj/dropbear.git "$WORK/dropbear"
cd "$WORK/dropbear"
[ "$(git rev-parse HEAD)" = "$COMMIT" ] || { echo "unerwarteter Commit"; exit 1; }
git apply "$HERE/patches/dropbear-2022.83-mib2.patch"
cp "$HERE/localoptions.h" localoptions.h

printf '#!/bin/sh\nexec python3 "%s" "$@"\n' "$REPO/tools/qnx_cc.py" > "$WORK/cc"
chmod +x "$WORK/cc"
LIBS=-lsocket CC="$WORK/cc" AR=ntoarm-ar RANLIB=ntoarm-ranlib ./configure \
    --host=arm-unknown-nto-qnx6.5.0eabi --disable-zlib --disable-lastlog \
    --disable-utmp --disable-utmpx --disable-wtmp --disable-wtmpx \
    --disable-pututline --disable-pututxline --disable-syslog --disable-harden >configure.out
make -j4 PROGRAMS="dropbear dropbearkey scp" >make.out 2>&1 || { tail -40 make.out; exit 1; }

mkdir -p "$OUT/ssh"
for p in dropbear dropbearkey scp; do ntoarm-strip -o "$OUT/ssh/$p" $p; done
cp "$HERE/sd/ssh/start-ssh.sh" "$HERE/sd/ssh/stop-ssh.sh" "$HERE/sd/ssh/netinfo.sh" "$HERE/sd/ssh/ssh-fw.sh" "$HERE/mkpass.py" "$HERE/LIESMICH-SD.txt" "$OUT/ssh/"
if [ -n "$PASS" ]; then python3 "$HERE/mkpass.py" "$OUT/ssh/password" "$PASS"; elif [ -t 0 ]; then python3 "$HERE/mkpass.py" "$OUT/ssh/password"; else echo "kein Passwort angegeben: ssh/password wird nicht erzeugt (Passwort-Login bleibt aus)"; fi
( cd "$OUT/ssh" && sha256sum dropbear dropbearkey scp start-ssh.sh stop-ssh.sh netinfo.sh ssh-fw.sh > SHA256SUMS )
ntoarm-readelf -d "$OUT/ssh/dropbear" | grep NEEDED
cat "$OUT/ssh/SHA256SUMS"
