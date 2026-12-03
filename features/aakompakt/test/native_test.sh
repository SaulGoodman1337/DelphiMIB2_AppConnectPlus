#!/bin/bash
# Host-Test der Hauptschleife von aakompakt gegen eine libscreen-Attrappe (test/mock_screen.c):
# aa_vis 0/1, halber Schreibstand ohne t_ms, force/cal, Werteaenderung, cfg-Aenderung (Fenster neu), Bildschirmfoto.
set -e
H=$(cd "$(dirname "$0")/.." && pwd)
T=$(mktemp -d)
trap 'kill $P 2>/dev/null; rm -rf $T' EXIT
cc -shared -fPIC -o $T/libscreen.so.1 $H/test/mock_screen.c
cc -O2 -o $T/aak $H/src/aakompakt.c -ldl
mkdir -p $T/ram/aaapp $T/log
printf 'v.oil=87\nv.gbx=--\nv.volt=13.9\nv.out=--\n' > $T/ram/aaapp/values.txt
printf 'temp_c10=45\n' > $T/ram/aa_car
cat > $T/aak.cfg <<C
enable=1
values_file=$T/ram/aaapp/values.txt
car_file=$T/ram/aa_car
vis_file=$T/ram/aa_vis
force_file=$T/ram/force
capture_file=$T/ram/capture
C
fail() { echo "FEHLER: $*"; echo "--- log"; cat $T/log/aakompakt.log; echo "--- stderr"; cat $T/err; exit 1; }
LD_LIBRARY_PATH=$T $T/aak $T/aak.cfg $T/log/aakompakt.log 2> $T/err &
P=$!
sleep 0.6
grep -q "SET 51 " $T/err && fail "VISIBLE gesetzt (darf nur der Window-Manager)"
grep -q "SET 57 2" $T/err || fail "Sensitivity NEVER fehlt"
grep -q "SETCV 20 DPY_PUBLIC_SPLASHSCREEN_TOPMOST" $T/err || fail "Fenstername TOPMOST fehlt"
grep -q "SET 54 " $T/err && fail "ZOrder gesetzt (iv setzt keine)"
grep -q "POST" $T/err && fail "ohne aa_vis gezeichnet"
printf 'vis=1\nz=5\n' > $T/ram/aa_vis          # halber Stand (kein t_ms): verwerfen
sleep 0.4
grep -q "sichtbar=1" $T/log/aakompakt.log && fail "halber aa_vis-Stand akzeptiert"
printf 'vis=1\nz=5\nt_ms=100\n' > $T/ram/aa_vis
sleep 0.5
grep -q "POST buf=1" $T/err || fail "kein Bild bei aa_vis=1"
grep -q "sichtbar=1 (aa_vis=1 z=5" $T/log/aakompakt.log || fail "Log sichtbar=1"
[ "$(grep -c DESTROYWIN $T/err)" = 1 ] || fail "Probefenster nicht genau einmal zerstoert"
N=$(grep -c POST $T/err)
sleep 1.2
[ "$(grep -c POST $T/err)" = "$N" ] || fail "neu gezeichnet ohne Aenderung"
printf 'v.oil=88\nv.gbx=--\nv.volt=13.9\nv.out=--\n' > $T/ram/aaapp/values.txt
sleep 0.8
[ "$(grep -c POST $T/err)" -gt "$N" ] || fail "Werteaenderung nicht gezeichnet"
H0=$(grep -c "sichtbar=0" $T/log/aakompakt.log)
printf 'vis=1\nz=5\n' > $T/ram/aa_vis          # halber Stand waehrend sichtbar: bleibt sichtbar
sleep 0.4
[ "$(grep -c "sichtbar=0" $T/log/aakompakt.log)" = "$H0" ] || fail "halber Stand hat ausgeblendet"
printf 'vis=0\nz=5\nt_ms=200\n' > $T/ram/aa_vis
sleep 0.4
[ "$(grep -c "sichtbar=0" $T/log/aakompakt.log)" -gt "$H0" ] || fail "aa_vis=0 blendet nicht aus"
[ "$(grep -c DESTROYWIN $T/err)" = 2 ] || fail "Fenster beim Ausblenden nicht zerstoert"
echo "30 cal" > $T/ram/force
sleep 0.4
grep -q "force=1 cal=1" $T/log/aakompakt.log || fail "force/cal"
: > $T/ram/capture
sleep 0.5
grep -q READDISPLAY $T/err || fail "Bildschirmfoto nicht gelesen"
ls $T/log/aakompakt-bild-1.bmp >/dev/null 2>&1 || fail "BMP fehlt"
[ "$(stat -c %s $T/log/aakompakt-bild-1.bmp)" = $((54 + 800 * 480 * 4)) ] || fail "BMP-Groesse"
sleep 1.1; echo "x=400" >> $T/aak.cfg; touch -d '+2 sec' $T/aak.cfg
sleep 1.5
grep -q "cfg neu: 4 Felder, 340x168+400+300" $T/log/aakompakt.log || fail "cfg nicht live nachgeladen"
[ "$(grep -c "Fenster DPY_PUBLIC_SPLASHSCREEN_TOPMOST 340x168+400+300" $T/log/aakompakt.log)" = 1 ] || fail "Fenster nicht mit neuer Lage angelegt"
kill $P; wait $P 2>/dev/null || true
grep -q "Ende" $T/log/aakompakt.log || fail "kein sauberes Ende"
echo "aakompakt native_test OK ($(grep -c POST $T/err) Bilder)"
