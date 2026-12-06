#!/bin/sh
# Einmalige Systemaenderungen in /extbin/apps/bin fuer das SD-Overlay:
#   1) Starter:  AndroidAuto -> Starter-Skript, OEM-Original als AndroidAuto.oem
#   2) iv-Filter: iv -> Filter-Skript, OEM-iv nach oem/iv. Unterdrueckt die blauen,
#      gruenen und roten Statusbilder von /etc/rc rund um delphi.sh, sonst nichts.
# Bereits installierte Teile werden uebersprungen.
#   ksh /sdc1/mods/bin/starter/install-starter.sh          pruefen und installieren (ohne Neustart)
#   ksh /sdc1/mods/bin/starter/install-starter.sh check    nur Voraussetzungen pruefen
#   ksh /sdc1/mods/bin/starter/install-starter.sh auto     wie boot.sh: mit Bildschirmmeldungen,
#                                                      Neustart nur wenn der Starter neu ist
# Automatisch beim Radiostart, wenn die leere Datei mods/config/schalter/INSTALL_STARTER existiert.
# Rueckweg: ksh /sdc1/mods/bin/starter/uninstall-starter.sh
#
# Als AndroidAuto.oem wird das OEM-Original von der Karte (mods/bin/aa/AndroidAuto.OEM)
# installiert, nicht die Datei, die gerade in /extbin liegt.
#
# Exitcodes: 0 installiert, 2 alles schon installiert (nichts zu tun), 1 Fehler (nichts geaendert)
case "$0" in */*) D=${0%/*} ;; *) D=. ;; esac
case "$D" in /*) ;; *) D=$(pwd)/$D ;; esac
M=${D%/bin/starter}; XCFG=$M/config; XSW=$M/config/schalter; XBIN=$M/bin
MODE=${1:-manual}
BIN=/extbin/apps/bin
LIVE=$BIN/AndroidAuto
OEM=$LIVE.oem
SIZE=482967
IV=$BIN/iv
IVOEM=$BIN/oem/iv
IVSIZE=45527
RUN=/ramdisk/sdmods
size() { ls -l "$1" 2>/dev/null | awk '{print $5; exit}'; }
FAIL=""
ok()  { echo "[starter] OK    $*"; }
bad() { [ -n "$FAIL" ] || FAIL=$1; shift; echo "[starter] FEHLT $*"; }

# Bild anzeigen (mods/bin/starter/img/<name>.png) fuer <sek> Sekunden, nur im Modus auto.
# Das echte iv wird als "sdinfo" nach /ramdisk kopiert: delphi.sh beendet in den ersten
# 45 s alle Prozesse namens "iv", und der iv-Filter darf nicht dazwischen stehen.
show() {
    [ "$MODE" = auto ] || return 0
    [ -f "$D/img/$1.png" ] || return 0
    if [ ! -x $RUN/sdinfo ]; then
        src=$IV; [ -f $IVOEM ] && src=$IVOEM
        [ "$(size $src)" = $IVSIZE ] || return 0
        mkdir -p $RUN 2>/dev/null
        cp $src $RUN/sdinfo 2>/dev/null && chmod 755 $RUN/sdinfo 2>/dev/null || return 0
    fi
    cp "$D/img/$1.png" $RUN/sdinfo-$1.png 2>/dev/null || return 0
    slay -f -Q sdinfo >/dev/null 2>&1
    $RUN/sdinfo -bg=black -z=255 -size=-1,-1 -qat=$2 -file=$RUN/sdinfo-$1.png >/dev/null 2>&1 &
}

echo "[starter] Pruefe Voraussetzungen ($(date 2>/dev/null)), Modus $MODE"
DO_AA=1; DO_IV=1; DO_UP=0
STARTER_VER=STARTER_VERSION=9
if [ -e "$OEM" ]; then
    DO_AA=0
    if grep -q "$STARTER_VER" "$LIVE" 2>/dev/null; then
        ok "Starter schon installiert, aktuelle Version ($OEM existiert)"
    elif [ "$(size $LIVE)" -lt 20000 ] 2>/dev/null && grep -q "SD-Overlay Starter" "$LIVE" 2>/dev/null; then
        DO_UP=1; ok "Starter installiert, aber aeltere Version: wird aktualisiert"
    else
        ok "Starter: $OEM existiert, $LIVE ist aber kein bekannter Starter, wird nicht angefasst"
    fi
fi
[ -e "$IVOEM" ] && { DO_IV=0; ok "iv-Filter schon installiert ($IVOEM existiert)"; }
if [ $DO_AA = 0 ] && [ $DO_IV = 0 ] && [ $DO_UP = 0 ]; then
    echo "[starter] Alles schon installiert, nichts zu tun"
    exit 2
fi
[ "$SYSTEM_RUNMODE" != "swdl" ] && ok "kein SWDL-Modus" || bad fail_swdl "SWDL-Modus aktiv"
if [ $DO_AA = 1 ]; then
    [ -f "$D/AndroidAuto.starter" ] && ok "Starter-Skript auf der Karte" || bad fail_files "$D/AndroidAuto.starter"
    [ "$(size $XBIN/aa/AndroidAuto.OEM)" = $SIZE ] && ok "OEM-Original auf der Karte ($SIZE Bytes)" || bad fail_files "mods/bin/aa/AndroidAuto.OEM mit $SIZE Bytes"
    n=0; for f in $XBIN/aa/AndroidAuto.RC*; do [ "$(size $f)" -gt 400000 ] 2>/dev/null && n=$((n+1)); done
    [ $n -gt 0 ] && ok "$n AndroidAuto-Varianten auf der Karte" || bad fail_files "keine AndroidAuto-Variante in mods/bin/aa"
    if [ ! -f "$LIVE" ] || [ -L "$LIVE" ]; then
        bad fail_firmware "$LIVE ist keine normale Datei"
    elif [ "$(size $LIVE)" = $SIZE ]; then
        ok "$LIVE hat $SIZE Bytes (OEM oder RC3/RC6/RC7, Firmware P0876D)"
    else
        bad fail_firmware "$LIVE hat $(size $LIVE) Bytes statt $SIZE (andere Firmware oder schon veraendert)"
    fi
    [ -d /ramdisk ] && ok "/ramdisk vorhanden" || bad fail_generic "/ramdisk fehlt"
    command -v waitfor >/dev/null 2>&1 && ok "waitfor vorhanden" || bad fail_generic "waitfor fehlt"
fi
if [ $DO_UP = 1 ]; then
    grep -q "$STARTER_VER" "$D/AndroidAuto.starter" 2>/dev/null && ok "neuer Starter auf der Karte" || bad fail_files "$D/AndroidAuto.starter ($STARTER_VER)"
fi
if [ $DO_IV = 1 ]; then
    [ -f "$D/iv.filter" ] && ok "iv-Filter auf der Karte" || bad fail_files "$D/iv.filter"
    if [ -f "$IV" ] && [ ! -L "$IV" ] && [ "$(size $IV)" = $IVSIZE ]; then
        ok "$IV hat $IVSIZE Bytes (OEM)"
    else
        bad fail_firmware "$IV hat $(size $IV) Bytes statt $IVSIZE (andere Firmware oder schon veraendert)"
    fi
fi
if touch $BIN/.starter-write-test 2>/dev/null; then rm -f $BIN/.starter-write-test; ok "$BIN beschreibbar"; else bad fail_readonly "$BIN nicht beschreibbar"; fi

if [ -n "$FAIL" ]; then
    echo "[starter] ABBRUCH ($FAIL): Voraussetzungen nicht erfuellt, nichts geaendert"
    show $FAIL 20
    exit 1
fi
[ "$MODE" = check ] && { echo "[starter] Pruefung bestanden (nur check, nichts geaendert)"; exit 0; }

[ $DO_AA = 1 ] && show install 30
if [ $DO_AA = 1 ]; then
    # OEM-Original als .oem ablegen (ueber .part, damit nie eine halbe Datei als .oem liegt)
    if ! { cp "$XBIN/aa/AndroidAuto.OEM" "$OEM.part" && chmod 755 "$OEM.part" && [ "$(size $OEM.part)" = $SIZE ] && mv -f "$OEM.part" "$OEM"; }; then
        echo "[starter] FEHLER beim Anlegen von $OEM, nichts geaendert"
        rm -f "$OEM.part"; show fail_generic 20; exit 1
    fi
    if ! { cp "$D/AndroidAuto.starter" "$LIVE.new" && chmod 755 "$LIVE.new" && mv -f "$LIVE.new" "$LIVE"; }; then
        echo "[starter] FEHLER beim Ersetzen, $LIVE unveraendert; entferne $OEM"
        rm -f "$LIVE.new" "$OEM"; show fail_generic 20; exit 1
    fi
    sync 2>/dev/null
    echo "[starter] OK: Starter installiert. $LIVE = Starter, $OEM = OEM-Original."
fi
if [ $DO_UP = 1 ]; then
    if ! { cp "$D/AndroidAuto.starter" "$LIVE.new" && chmod 755 "$LIVE.new" && mv -f "$LIVE.new" "$LIVE"; }; then
        echo "[starter] FEHLER beim Aktualisieren, alter Starter bleibt"
        rm -f "$LIVE.new"; show fail_generic 20; exit 1
    fi
    sync 2>/dev/null
    echo "[starter] OK: Starter aktualisiert ($STARTER_VER), wirkt ab dem naechsten Radiostart."
fi
if [ $DO_IV = 1 ]; then
    # OEM-iv nach oem/iv kopieren (Name bleibt "iv"), dann den Filter an seine Stelle
    if ! { mkdir -p $BIN/oem && cp "$IV" "$IVOEM.part" && chmod 755 "$IVOEM.part" && [ "$(size $IVOEM.part)" = $IVSIZE ] && mv -f "$IVOEM.part" "$IVOEM"; }; then
        echo "[starter] FEHLER beim Anlegen von $IVOEM, iv unveraendert"
        rm -f "$IVOEM.part"; show fail_generic 20; exit 1
    fi
    if ! { cp "$D/iv.filter" "$IV.new" && chmod 755 "$IV.new" && mv -f "$IV.new" "$IV"; }; then
        echo "[starter] FEHLER beim Ersetzen von $IV, unveraendert; entferne $IVOEM"
        rm -f "$IV.new" "$IVOEM"; show fail_generic 20; exit 1
    fi
    sync 2>/dev/null
    echo "[starter] OK: iv-Filter installiert. $IV = Filter, $IVOEM = OEM-iv."
fi

if [ "$MODE" = auto ] && [ $DO_AA = 1 ]; then
    show reboot 12
    echo "[starter] Neustart in 10 s (/extbin/apps/usr/bin/shutdown -S reboot)"
    (
        sleep 10
        sync 2>/dev/null
        /extbin/apps/usr/bin/shutdown -S reboot >/dev/null 2>&1
        # Kommt das Skript hier noch an, hat der Neustart nicht geklappt
        sleep 15
        show reboot_manual 60
    ) &
elif [ $DO_AA = 1 ]; then
    echo "[starter] Starter wirkt ab dem naechsten Radiostart."
else
    slay -f -Q sdinfo >/dev/null 2>&1
    echo "[starter] Kein Neustart noetig (iv-Filter wirkt sofort, neuer Starter ab dem naechsten Radiostart)."
fi
exit 0
