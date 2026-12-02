#!/bin/sh
# Mock-Test von backup.sh auf dem PC (mksh als pdksh-Ersatz, mibdump als Host-Build):
# beide Modi, Teilung, Pruefung, Statusdatei, Abbruch bei zu wenig Platz, Doppelstart.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$here/../../.." && pwd)
SH=${SH:-mksh}
t=$(mktemp -d -p "${HOME:-/root}"); trap 'rm -rf "$t"' EXIT
C=$t/card; mkdir -p $C/mods/backup $C/mods/log $t/dev
cp $repo/release/sd-overlay/backup/backup.sh $repo/release/sd-overlay/backup/LIESMICH-backup.txt $C/mods/backup/
cc -DHOST -O2 -w -o $C/mods/backup/mibdump $here/../src/mibdump.c
head -c $((8*1024*1024)) /dev/urandom > $t/dev/fs0
head -c $((3*1024*1024)) /dev/urandom > $t/dev/fs0p0
head -c $((5*1024*1024)) /dev/urandom > $t/dev/fs0p1
head -c $((40*1024*1024+512)) /dev/urandom > $t/dev/mmc0
: > $t/dev/fs1p0
export BACKUP_DEV=$t/dev
pass=0; fail=0
ok()  { pass=$((pass+1)); echo "ok   $1"; }
bad() { fail=$((fail+1)); echo "FAIL $1"; }
waitdone() { i=0; while [ $i -lt 60 ]; do grep -q -E "^(FERTIG|FEHLER|PRUEFUNG)" $C/mods/log/backup.status 2>/dev/null && return 0; sleep 1; i=$((i+1)); done; return 1; }

# Teilgroesse fuer den Test auf 16 MiB
sed -i 's/^PART_MIB=1024/PART_MIB=16/' $C/mods/backup/backup.sh

$SH $C/mods/backup/backup.sh start fs0 > $t/o; waitdone && ok "fs0 fertig" || bad "fs0 haengt"
grep -q "^FERTIG OK" $C/mods/log/backup.status && ok "fs0 Status OK" || { bad "fs0 Status"; cat $C/mods/log/backup.status; }
B=$(ls -d $C/backup/*-fs0); ls $B > $t/l
for f in fs0.000 fs0p0.000 fs0p1.000 SHA256SUMS.txt info.txt ERGEBNIS.txt LIESMICH-backup.txt; do grep -qx $f $t/l || bad "fehlt $f"; done
grep -q fs1 $t/l && bad "fs1 (RAM) mitgesichert" || ok "fs1 nicht gesichert"
grep -q mmc0 $t/l && bad "mmc0 im fs0-Modus" || ok "kein mmc0 im fs0-Modus"
[ -f $B/.mibbackup ] && bad ".mibbackup bleibt" || ok "Marke entfernt"
(cd $B && grep -v tar SHA256SUMS.txt | sha256sum -c --quiet) && ok "SHA256SUMS fs0" || bad "SHA256SUMS fs0"
cmp -s $B/fs0.000 $t/dev/fs0 && ok "fs0 identisch" || bad "fs0 abweichend"

sleep 1
$SH $C/mods/backup/backup.sh start voll > $t/o; sleep 0.3
$SH $C/mods/backup/backup.sh start voll > $t/o2 2>&1 && bad "Doppelstart erlaubt" || ok "Doppelstart abgelehnt"
waitdone && grep -q "^FERTIG OK" $C/mods/log/backup.status && ok "voll fertig" || { bad "voll"; cat $C/mods/log/backup.status; }
B=$(ls -d $C/backup/*-voll)
[ "$(ls $B | grep -c '^mmc0\.[0-9]*$')" = 3 ] && ok "mmc0 in 3 Teilen" || bad "mmc0 Teile"
cat $B/mmc0.0?? | cmp -s - $t/dev/mmc0 && ok "mmc0 identisch" || bad "mmc0 abweichend"
(cd $B && grep -v tar SHA256SUMS.txt | sha256sum -c --quiet) && ok "SHA256SUMS voll" || bad "SHA256SUMS voll"

$SH $C/mods/backup/backup.sh verify > /dev/null; sleep 0.2; waitdone; grep -q "^PRUEFUNG OK" $C/mods/log/backup.status && ok "verify OK" || bad "verify"
printf 'Z' | dd of=$B/mmc0.001 bs=1 seek=7 conv=notrunc 2>/dev/null
$SH $C/mods/backup/backup.sh verify > /dev/null; sleep 0.2; waitdone; grep -q "^PRUEFUNG FEHLER" $C/mods/log/backup.status && ok "verify erkennt Fehler" || bad "verify Fehler"
$SH $C/mods/backup/backup.sh list | grep -q "voll: FERTIG OK" && ok "list" || bad "list"
$SH $C/mods/backup/backup.sh status | grep -q "PRUEFUNG FEHLER" && ok "status" || bad "status"

# zu wenig Platz: Bedarf kuenstlich hoch
sed -i 's/^RESERVE_MIB=64/RESERVE_MIB=99999999/' $C/mods/backup/backup.sh
n=$(ls $C/backup | wc -l)
$SH $C/mods/backup/backup.sh start fs0 > /dev/null; waitdone
grep -q "zu wenig Platz" $C/mods/log/backup.status && ok "Platzpruefung bricht ab" || { bad "Platzpruefung"; cat $C/mods/log/backup.status; }
[ "$(ls $C/backup | wc -l)" = $n ] && ok "kein Ordner bei Platzmangel" || bad "Ordner trotz Platzmangel"
grep -n -E '(^|[^a-z_])(printf|head|tail|sed) ' $repo/release/sd-overlay/backup/backup.sh | grep -v '^ *[0-9]*: *#' && bad "printf/head/tail/sed im Radio-Skript" || ok "nur echo/awk"
echo "$pass ok, $fail fehlgeschlagen"; [ $fail = 0 ]
