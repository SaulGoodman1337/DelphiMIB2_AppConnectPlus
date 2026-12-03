#!/bin/bash
# Host-Test fuer aakompakt.sh: Radio-Pfade in ein Temp-Verzeichnis umgebogen, pidin/slay/sync als Attrappen.
# Prueft set/get, Vorlagen, Verschieben mit Randbegrenzung, Feldsaetze (UTF-8), reload-Datei, show/cal/foto.
set -e
H=$(cd "$(dirname "$0")/.." && pwd)
T=$(mktemp -d)
trap 'rm -rf $T' EXIT
mkdir -p $T/ramdisk/sdmods $T/sdc0/mods/bin/aakompakt $T/sdc0/mods/config $T/sdc0/mods/log $T/mock
cp $H/mods/config/aakompakt.cfg $T/sdc0/mods/config/
: > $T/sdc0/mods/bin/aakompakt/aakompakt
echo $T/sdc0 > $T/ramdisk/sdmods/card
printf '#!/bin/bash\necho "  4711 /ramdisk/aakompakt/aakompakt"\n' > $T/mock/pidin
printf '#!/bin/bash\nexit 0\n' > $T/mock/slay; printf '#!/bin/bash\nexit 0\n' > $T/mock/sync
chmod +x $T/mock/*
sed -e "s|/ramdisk|$T/ramdisk|g" -e "s|/extbin|$T/extbin|g" -e 's|^#!/bin/ksh|#!/bin/bash|' \
    $H/mods/bin/aakompakt/aakompakt.sh > $T/aakompakt.sh
export PATH=$T/mock:$PATH
S="bash $T/aakompakt.sh"
C=$T/sdc0/mods/config/aakompakt.cfg
fail() { echo "FEHLER: $*"; cat $C; exit 1; }

[ "$($S get x)" = 88 ] || fail "get x"
$S set gate 2 | grep -q "gate=2 gespeichert" || fail set
[ "$($S get gate)" = 2 ] || fail "gate nicht gespeichert"
[ -f $T/ramdisk/aakompakt/reload ] || fail "reload-Datei fehlt"
$S set gate 7 >/dev/null && fail "gate 7 akzeptiert"
$S set x abc >/dev/null && fail "x abc akzeptiert"
$S preset ru >/dev/null
[ "$($S get x):$($S get y):$($S get w):$($S get h):$($S get preset)" = "520:244:272:228:ru" ] || fail "preset ru"
$S move 100 100 >/dev/null
[ "$($S get x):$($S get y)" = "528:252" ] || fail "move nicht am Rand begrenzt ($($S get x):$($S get y))"
$S size -500 -500 >/dev/null
[ "$($S get w):$($S get h)" = "60:40" ] || fail "size Mindestgroesse"
$S move -999 -999 >/dev/null
[ "$($S get x):$($S get y):$($S get preset)" = "0:0:eigen" ] || fail "move links/oben"
$S felder b >/dev/null
[ "$($S get fields)" = "oil|Öl|°C;out|Außen|°C;cons|Verbrauch|l/100;range|Reichweite|km" ] || fail "felder b ($($S get fields))"
[ "$($S get cols):$($S get felder)" = "2:b" ] || fail "cols/felder"
[ "$(grep -c '^fields=' $C)" = 1 ] || fail "fields doppelt"
grep -q "^# Lage in Display-Pixeln" $C || fail "Kommentare verloren"
$S cal | grep -q "120 s erzwungen mit Rahmen" || fail cal
[ "$(cat $T/ramdisk/aakompakt/force)" = "120 cal" ] || fail "force cal"
$S show 30 >/dev/null; [ "$(cat $T/ramdisk/aakompakt/force)" = "30" ] || fail "force show"
$S stop >/dev/null; [ -f $T/ramdisk/aakompakt/force ] && fail "stop"
$S foto 0 >/dev/null; sleep 0.5; [ -f $T/ramdisk/aakompakt/capture ] || fail "foto"
$S status | grep -q "aa_vis: fehlt" || fail status
echo "aakompakt host_test OK"
