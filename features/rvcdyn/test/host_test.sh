#!/bin/bash
# Host-Test fuer rvcdyn.sh: Radio-Pfade in ein Temp-Verzeichnis umgebogen, pidin/sloginfo/slay/iv
# als Attrappen. Prueft: Varianten-Argumente, Live-Umschaltung nach Lenkwinkel, set/get, Log auf Karte.
# Aufruf: bash test/host_test.sh   (ksh fehlt im Container; das Skript nutzt nur ksh/bash-gemeinsame Syntax)
set -e
H=$(cd "$(dirname "$0")/.." && pwd)
T=$(mktemp -d)
trap 'rm -rf $T' EXIT
mkdir -p $T/ramdisk/sdmods $T/extbin/apps/bin $T/sdc0/mods/bin/rvcdyn/png $T/sdc0/mods/config $T/sdc0/mods/log $T/mock
cp $H/mods/config/rvcdyn.cfg $T/sdc0/mods/config/
for f in var1 var2 var3 var4 var5 var6 s_p0 s_p30 s_m30 s_m450 s_p450; do : > $T/sdc0/mods/bin/rvcdyn/png/$f.png; done
echo $T/sdc0 > $T/ramdisk/sdmods/card
cp $H/mods/bin/rvcdyn/rvcdyn.sh $T/sdc0/mods/bin/rvcdyn/rvcdyn.sh
cat > $T/extbin/apps/bin/iv <<'X'
#!/bin/bash
echo "IV $*" >> $IVLOG
X
cat > $T/mock/pidin <<'X'
#!/bin/bash
echo "  421918 RearViewCam"
X
printf '#!/bin/bash\nexit 0\n' > $T/mock/sloginfo
printf '#!/bin/bash\nexit 0\n' > $T/mock/slay
printf '#!/bin/bash\nexit 0\n' > $T/mock/sync
chmod +x $T/extbin/apps/bin/iv $T/mock/*
sed -e "s|/ramdisk|$T/ramdisk|g" -e "s|/extbin|$T/extbin|g" -e "s|/sdc\([0-3]\)|$T/sdc\1|g" \
    -e 's|^#!/bin/ksh|#!/bin/bash|' $H/mods/bin/rvcdyn/rvcdyn.sh > $T/rvcdyn.sh
export PATH=$T/mock:$PATH IVLOG=$T/iv.log
S="bash $T/rvcdyn.sh"
fail() { echo "FEHLER: $*"; cat $T/sdc0/mods/log/rvcdyn.log 2>/dev/null; exit 1; }

$S set variant 4 | grep -q "variant=4 gespeichert" || fail set
[ "$($S get variant 1)" = 4 ] || fail get
$S set variant 9 >/dev/null && fail "variant 9 akzeptiert"
$S set sign -1 >/dev/null; [ "$($S get sign 1)" = -1 ] || fail sign
$S set sign 1 >/dev/null; $S set live_sec 4 >/dev/null; $S set delay 0 >/dev/null

# Lenkwinkel waehrend des Live-Tests aendern
echo "steer_deg10=0" > $T/ramdisk/sdmods/aa_car
$S live 4
sleep 1.5; echo "steer_deg10=-280" > $T/ramdisk/sdmods/aa_car
sleep 1.2; echo "steer_deg10=5200" > $T/ramdisk/sdmods/aa_car
sleep 3
grep -q "s_p0.png" $IVLOG || fail "kein s_p0"
grep -q "s_m30.png" $IVLOG || fail "kein s_m30 bei -28 Grad"
grep -q "s_p450.png" $IVLOG || fail "kein s_p450 bei +520 Grad (Begrenzung)"
grep -q -- "-z=255 -wname=DPY_OPS" $IVLOG || fail "Variante 4 nicht benutzt"
grep -q -- "-qat=3" $IVLOG || fail "Selbstabschaltung fehlt"
grep -q "bild=s_m30" $T/sdc0/mods/log/rvcdyn.log || fail "Log auf Karte fehlt"

# Sichtbarkeitsprobe (verkuerzt: sleep 6 -> 0)
: > $IVLOG
sed -i 's/sleep 6$/sleep 0.3/' $T/rvcdyn.sh
$S set live_sec 0 >/dev/null
$S test 0 >/dev/null
sleep 2
for v in 1 2 3 4 5 6; do grep -q "var$v.png" $IVLOG || fail "Variante $v fehlt"; done
grep -q -- "-layer=2" $IVLOG || fail "layer-Variante fehlt"
grep -q "Sichtbarkeitsprobe" $T/sdc0/mods/log/rvcdyn.log || fail "Probe nicht geloggt"
$S status | grep -q "Variante 6" || fail status
echo "rvcdyn host_test OK"
