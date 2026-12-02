#!/bin/sh
# Einstieg fuer den OEM-SD-Hook in /ffs/etc/rc (nur wenn /tmp/developer existiert).
# Aufruf durch rc: /sdc1/delphi.sh /sdc1/   (bzw. /sdc2)
# Aendert nichts im Flash oder auf /extbin. Alles liegt danach nur im RAM.
case "$1" in
    /sdc1|/sdc1/) SD=/sdc1 ;;
    /sdc2|/sdc2/) SD=/sdc2 ;;
    *) exit 2 ;;
esac
# rc zeigt vor dem Skript ein blaues und danach ein gruenes/rotes Bild (iv).
# Abschalten laesst sich das ohne Systemaenderung nicht, aber sofort schliessen:
if [ -f "$SD/mods/HIDE_STATUS" ]; then
    ( i=0; while [ $i -lt 45 ]; do slay -f -Q iv >/dev/null 2>&1; sleep 1; i=$((i+1)); done ) &
fi
[ -f "$SD/mods/boot.sh" ] || exit 3
mkdir -p "$SD/mods/log" 2>/dev/null
ksh "$SD/mods/boot.sh" "$SD" >>"$SD/mods/log/boot.log" 2>&1
exit $?
