#!/bin/sh
# WLAN (und BT) ohne Zuendung, Version 2 (03.12.2026): wlanhold haelt die Klemme S
# in den DATEN von PhoneServer auf 1. Der fruehere Code-Patch (wlanign) scheiterte
# am Radio immer mit "Server fault on msg pass" (Codeseiten schreibgeschuetzt).
# Keine Datei im Flash wird geaendert, keine AP-geschuetzte Datei beruehrt; ein
# Radio-Neustart stellt den OEM-Zustand her. Details: features/wlan-no-ignition.
#
#   ksh <Karte>/mods/bin/wlanign/wlanign.sh on|off|status|--boot
# Log: <Karte>/mods/log/wlanign.log (nur bei Aenderungen)

case "$0" in */*) D=${0%/*} ;; *) D=. ;; esac
case "$D" in /*) ;; *) D=$(pwd)/$D ;; esac
SDM=${D%/bin/wlanign}
LOG=$SDM/log/wlanign.log
RUN=/ramdisk/sdmods
BIN=$RUN/wlanhold
PIDF=$RUN/wlanhold.pid

log() { echo "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) [wlanign] $*" >> $LOG; }
running() { [ -f $PIDF ] && kill -0 $(cat $PIDF) 2>/dev/null; }

start_hold() {
    mkdir -p $RUN 2>/dev/null
    running && { echo "laeuft schon (PID $(cat $PIDF))"; return 0; }
    cp -f $D/wlanhold $BIN 2>/dev/null && chmod 755 $BIN 2>/dev/null
    [ -x $BIN ] || BIN=$D/wlanhold
    $BIN hold </dev/null >> $LOG 2>&1 &
    echo $! > $PIDF
    log "wlanhold gestartet (PID $!)"
    echo "an (wlanhold PID $!)"
}

case "$1" in
    on|--boot) start_hold ;;
    off)
        if running; then kill $(cat $PIDF) 2>/dev/null; log "wlanhold beendet"; fi
        rm -f $PIDF
        echo "aus (Klemme S gilt wieder ab dem naechsten Zuendungswechsel bzw. Neustart)"
        exit 1 ;;
    status)
        [ -x $BIN ] || BIN=$D/wlanhold
        if running; then echo "on, wlanhold PID $(cat $PIDF): $($BIN status 2>&1)"; exit 0; fi
        echo "off: $($BIN status 2>&1)"; exit 1 ;;
    *) echo "Aufruf: ksh $0 on|off|status|--boot"; exit 2 ;;
esac
