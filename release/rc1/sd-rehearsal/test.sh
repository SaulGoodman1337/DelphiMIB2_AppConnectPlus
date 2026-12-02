#!/bin/ksh
# P0: rehearsal on SD only. Never write to /extbin or start a patched program.
set -u
fail() { echo "FAIL: $*" >&2; exit 1; }
case "${1-}" in aa) n=AndroidAuto;; cp) n=CarPlay;; *) fail 'usage: test.sh aa|cp';; esac
[ "$#" -eq 1 ] || fail 'one argument required'
b=$(cd "$(dirname "$0")" && pwd -P) || fail 'SD path'
case "$b" in /sdc1/delphi60fps-test|/sdc2/delphi60fps-test) ;; *) fail 'unexpected SD path';; esac
live=/extbin/apps/bin/$n
orig=$b/original/$n
patch=$b/patched/$n
for f in "$live" "$orig" "$patch"; do [ -f "$f" ] && [ ! -L "$f" ] || fail "missing/nonregular: $f"; done
cmp -s "$live" "$orig" || fail 'live file differs from OEM reference'
case "$n" in
 AndroidAuto) o='1540279232 482967'; p='3926870955 482967';;
 CarPlay) o='2789339703 644087'; p='2095729696 644087';;
esac
[ "$(cksum < "$orig" | awk '{print $1, $2}')" = "$o" ] || fail 'original checksum'
[ "$(cksum < "$patch" | awk '{print $1, $2}')" = "$p" ] || fail 'patch checksum'
d=$b/.rehearsal-$$
umask 077
mkdir "$d" || fail 'cannot create SD test directory'
trap 'rm -f "$d/backup" "$d/current" "$d/stage"; rmdir "$d"' 0
trap 'exit 1' 1 2 15
cp -p "$live" "$d/backup" && cmp -s "$d/backup" "$orig" || fail 'backup'
cp -p "$d/backup" "$d/current" || fail 'test copy'
cp -p "$d/current" "$d/stage" && cat "$patch" > "$d/stage" && cmp -s "$d/stage" "$patch" && mv -f "$d/stage" "$d/current" && cmp -s "$d/current" "$patch" || fail 'SD install rehearsal'
echo "SD_INSTALL_PASS $n"
cp -p "$d/current" "$d/stage" && cat "$d/backup" > "$d/stage" && cmp -s "$d/stage" "$orig" && mv -f "$d/stage" "$d/current" && cmp -s "$d/current" "$orig" || fail 'SD rollback rehearsal'
cmp -s "$live" "$orig" || fail 'live file changed externally'
echo "SD_ROLLBACK_PASS $n (OEM untouched; not AP Protection approval)"
