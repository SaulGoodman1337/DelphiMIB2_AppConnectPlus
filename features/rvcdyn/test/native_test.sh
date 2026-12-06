#!/bin/bash
# Host-Test fuer den nativen Dienst: echte Hauptschleife gegen eine libscreen-Attrappe.
# Prueft: unsichtbar ohne vis/force, sichtbar bei vis=1, neu zeichnen nur bei Lenkwinkel-Aenderung,
# force-Datei, sauberes Ende bei SIGTERM.
set -e
H=$(cd "$(dirname "$0")/.." && pwd); T=$(mktemp -d); trap 'kill $P 2>/dev/null; rm -rf $T' EXIT
gcc -shared -fPIC -o $T/libscreen.so.1 $H/test/mock_screen.c
gcc -O2 -o $T/rvcdyn $H/src/rvcdyn.c -lm -ldl
sed -e "s|^steer_file=.*|steer_file=$T/rvc|" $H/mods/config/rvcdyn.cfg > $T/cfg
echo "force_file=$T/force" >> $T/cfg
fail() { echo "FEHLER: $*"; echo "--- stderr"; cat $T/err; echo "--- log"; cat $T/log; exit 1; }
printf 'steer_deg10=0\nvis=0\n' > $T/rvc
LD_LIBRARY_PATH=$T $T/rvcdyn $T/cfg $T/log 2>$T/err & P=$!
sleep 0.6
grep -q "CREATEWIN" $T/err && fail "Fenster ohne vis angelegt"
grep -q "POST" $T/err && fail "gezeichnet obwohl unsichtbar"
printf 'steer_deg10=0\nvis=1\n' > $T/rvc; sleep 0.6
grep -q "CREATEWIN" $T/err || fail "kein Fenster bei vis=1"
grep -q "SET 14 8" $T/err || fail "FORMAT RGBA8888 nicht gesetzt"
grep -q "SETCV 20 DPY_PUBLIC_SPLASHSCREEN_TOPMOST" $T/err || fail "Fenstername _TOPMOST fehlt"
grep -q "SET 54 " $T/err && fail "ZORDER gesetzt (nur Fenstermanager)"
grep -q "SET 51 " $T/err && fail "VISIBLE gesetzt (nur Fenstermanager)"
[ $(grep -c POST $T/err) = 1 ] || fail "erwartet genau 1 Bild bei gleichem Lenkwinkel"
sleep 0.5; [ $(grep -c POST $T/err) = 1 ] || fail "neu gezeichnet ohne Aenderung"
for a in 500 1200 -3000 -4900; do printf "steer_deg10=$a\nvis=1\n" > $T/rvc; sleep 0.15; done
[ $(grep -c POST $T/err) -ge 5 ] || fail "Lenkwinkel-Aenderungen nicht gezeichnet"
grep "POST" $T/err | grep -q "pixels=0" && fail "leeres Bild gepostet"
printf 'steer_deg10=-4900\nvis=0\n' > $T/rvc; sleep 0.5
[ "$(grep 'WIN' $T/err | tail -1)" = "DESTROYWIN" ] || fail "nicht ausgeblendet"
# GEM-Test ohne HMI-Signal: force-Datei mit 2 s
echo 2 > $T/force; sleep 0.6
[ "$(grep 'WIN' $T/err | tail -1)" = "CREATEWIN" ] || fail "force blendet nicht ein"
sleep 2.3
[ "$(grep 'WIN' $T/err | tail -1)" = "DESTROYWIN" ] || fail "force laeuft nicht ab"
kill $P; wait $P 2>/dev/null || true
grep -q "Ende (Signal)" $T/log || fail "kein sauberes Ende"
echo "rvcdyn native_test OK ($(grep -c POST $T/err) Bilder)"
