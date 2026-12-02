#!/bin/sh
# Host-Test der Logik von mibdump (Linux, gleicher Quelltext mit -DHOST):
# Teilung, Pruefsummen, verify, Schutzregeln, vorzeitiges Ende, kein Ueberschreiben.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
t=$(mktemp -d -p "${HOME:-/root}"); trap 'rm -rf "$t"' EXIT
cc -DHOST -O2 -w -o "$t/mibdump" "$here/../src/mibdump.c"
M="$t/mibdump"; pass=0; fail=0
ok()  { pass=$((pass+1)); echo "ok   $1"; }
bad() { fail=$((fail+1)); echo "FAIL $1"; }
head -c $((40*1024*1024+12345)) /dev/urandom > "$t/src.img"
mkdir -p "$t/card/backup/x"; : > "$t/card/backup/x/.mibbackup"
D="$t/card/backup/x"
# 1) Teilung in 16-MiB-Teile, Summen stimmen mit sha256sum ueberein
"$M" dump "$t/src.img" "$D" fs0 16 "$t/status" > "$t/out" 2>&1 && ok "dump rc=0" || bad "dump rc"
[ "$(ls "$D" | grep -c '^fs0\.[0-9][0-9][0-9]$')" = 3 ] && ok "3 Teile" || bad "Teilanzahl"
(cd "$D" && sha256sum -c --quiet fs0.sha256) && ok "sha256sum -c" || bad "sha256sum -c"
cat "$D"/fs0.0?? | cmp - "$t/src.img" && ok "Teile = Quelle" || bad "Teile != Quelle"
want=$(sha256sum < "$t/src.img" | cut -d' ' -f1)
grep -q "sha256_gesamt=$want" "$D/fs0.info" && ok "Gesamt-SHA" || bad "Gesamt-SHA"
grep -q "^FERTIG fs0" "$t/status" && ok "Statusdatei" || bad "Statusdatei"
[ "$("$M" size "$t/src.img")" = $((40*1024*1024+12345)) ] && ok "size" || bad "size"
# 2) verify ok, dann ein Byte kippen -> verify meldet Fehler
"$M" verify "$D" fs0 > /dev/null && ok "verify ok" || bad "verify ok"
printf 'X' | dd of="$D/fs0.001" bs=1 seek=100 conv=notrunc 2>/dev/null
"$M" verify "$D" fs0 > "$t/v" && bad "verify erkennt Fehler nicht" || { grep -q "FALSCH fs0.001" "$t/v" && ok "verify erkennt Fehler"; }
# 3) kein Ueberschreiben
"$M" dump "$t/src.img" "$D" fs0 16 > /dev/null 2>&1 && bad "ueberschreibt" || ok "kein Ueberschreiben"
# 4) Schutzregeln
mkdir -p "$t/nomark"
rc=0; "$M" dump "$t/src.img" "$t/nomark" a 16 > /dev/null 2>&1 || rc=$?; [ $rc = 2 ] && ok "ohne .mibbackup abgelehnt" || bad "ohne Marke"
rc=0; "$M" dump "$t/src.img" /dev a > /dev/null 2>&1 || rc=$?; [ $rc = 2 ] && ok "/dev abgelehnt" || bad "/dev"
rc=0; "$M" dump "$t/src.img" /ffs/etc a > /dev/null 2>&1 || rc=$?; [ $rc = 2 ] && ok "/ffs abgelehnt" || bad "/ffs"
rc=0; "$M" dump "$t/src.img" "$D/../x" a > /dev/null 2>&1 || rc=$?; [ $rc = 2 ] && ok ".. abgelehnt" || bad ".."
rc=0; "$M" dump "$t/src.img" "$D" "../a" > /dev/null 2>&1 || rc=$?; [ $rc = 2 ] && ok "Name mit / abgelehnt" || bad "Name"
# 5) Quelle ohne Groesse (Pipe) wird bis zum Ende gelesen
mkfifo "$t/fifo"; (cat "$t/src.img" > "$t/fifo" &)
"$M" dump "$t/fifo" "$D" pipe 16 > /dev/null 2>&1 && cat "$D"/pipe.0?? | cmp -s - "$t/src.img" && ok "Pipe ohne Groesse" || bad "Pipe"
# 6) hash
[ "$("$M" hash "$t/src.img" | cut -d' ' -f1)" = "$want" ] && ok "hash" || bad "hash"
echo "$pass ok, $fail fehlgeschlagen"; [ $fail = 0 ]
