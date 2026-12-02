#!/bin/sh
# WLAN ohne Zuendung: PhoneServer im RAM so patchen, dass das WLAN nicht mehr
# an Klemme S haengt. Keine Datei im Flash wird geaendert, ein Neustart des
# Radios oder "off" stellt den OEM-Zustand her.
#
#   ksh <Karte>/mods/wlanign/wlanign.sh on       sofort setzen
#   ksh <Karte>/mods/wlanign/wlanign.sh off      sofort zuruecknehmen
#   ksh <Karte>/mods/wlanign/wlanign.sh status   on | off | Fehler
#   ksh <Karte>/mods/wlanign/wlanign.sh --boot   beim Radiostart: auf PhoneServer
#                                                warten und setzen (boot.sh)
#
# Wirkung: PhoneServer prueft die Klemme beim naechsten Klemmenwechsel bzw.
# beim Start des ALPS-Moduls. Ist das WLAN wegen "Zuendung aus" schon aus,
# geht es erst nach dem naechsten Wechsel oder Radio-Neustart wieder an.
# Nur Lese-/Schreibzugriff auf den Speicher von PhoneServer, nichts sonst.

case "$0" in */*) D=${0%/*} ;; *) D=. ;; esac
case "$D" in /*) ;; *) D=$(pwd)/$D ;; esac
RUN=${WLANIGN_RUN:-/ramdisk/sdmods}
BIN=$RUN/wlanign

log() { echo "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) [wlanign] $*"; }

# Programm in die RAM-Disk kopieren, damit die Karte entnommen werden kann
prep() {
    mkdir -p $RUN 2>/dev/null
    cp -f $D/wlanign $BIN 2>/dev/null && chmod 755 $BIN 2>/dev/null
    [ -x $BIN ] || BIN=$D/wlanign
}

ps_running() {
    pidin ar 2>/dev/null | awk '{p=$2; sub(".*/","",p); if (p=="PhoneServer") f=1} END{exit f?0:1}'
}

prep
case "$1" in
    on|off|status)
        $BIN $1
        ;;
    --boot)
        # So frueh wie moeglich setzen: PhoneServer entscheidet beim ersten
        # Start des ALPS-Moduls, ob das WLAN angeht.
        i=0
        while [ $i -lt 300 ] && ! ps_running; do sleep 1; i=$((i+1)); done
        if ! ps_running; then log "PhoneServer nach 300 s nicht gefunden"; exit 2; fi
        # Kurze Pause, bis der Prozess geladen ist; dann bis zu 30 Versuche
        n=0
        while [ $n -lt 30 ]; do
            out=$($BIN on 2>&1); rc=$?
            [ $rc -eq 0 ] && { log "gesetzt nach ${i}s/${n}: $out"; exit 0; }
            case "$out" in *unbekannte*) log "$out"; exit 2 ;; esac
            sleep 1; n=$((n+1))
        done
        log "fehlgeschlagen: $out"
        exit 2
        ;;
    *)
        echo "Aufruf: ksh $0 on|off|status|--boot"
        exit 2
        ;;
esac
