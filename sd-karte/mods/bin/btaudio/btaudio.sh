#!/bin/sh
# Bluetooth-Telefonie in Breitband (HFP Wideband Speech / mSBC 16 kHz statt CVSD 8 kHz).
# Nur fluechtig: Programm in /ramdisk, nur Register/Heap des laufenden PhoneServer,
# keine Datei im Flash wird geaendert, AP-Schutz unberuehrt. Radio-Neustart = Original.
#
#   ksh <Karte>/mods/bin/btaudio/btaudio.sh status   Firmware-Check, WBS-Status, laeuft hook?
#   ksh <Karte>/mods/bin/btaudio/btaudio.sh on       Breitband-Hook jetzt starten (wirkt beim
#                                                naechsten Bluetooth-Start: BT aus/an)
#   ksh <Karte>/mods/bin/btaudio/btaudio.sh dts      DTS-Trace-Abzug von Hand nach mods/log/btdts
#   ksh <Karte>/mods/bin/btaudio/btaudio.sh off      Hook beenden (Breakpoints raus), Monitor bleibt
#   ksh <Karte>/mods/bin/btaudio/btaudio.sh --boot   aus boot.sh: wartet auf PhoneServer, startet
#                                                Hook (Schalter mods/config/schalter/BT_WIDEBAND) oder nur Monitor
#
# Log (immer, direkt auf die Karte): mods/log/btaudio.log
#   "WBS aktiv=1 -> Gespraech in BREITBAND" = das Telefonat laeuft in mSBC 16 kHz.
#   "WBS_enable=1 eingereiht fuer 2/2"      = Hook hat beim BT-Start gegriffen.
# Gleiche Anzeige ab Werk: GEM -> Telephone -> "WBS activity" (waehrend eines Gespraechs).

case "$0" in */*) D=${0%/*} ;; *) D=. ;; esac
case "$D" in /*) ;; *) D=$(pwd)/$D ;; esac
M=${D%/bin/*}; XCFG=$M/config; XSW=$M/config/schalter; XBIN=$M/bin
RUN=${BTAUDIO_RUN:-/ramdisk/sdmods/btaudio}
BIN=$RUN/btaudio
LOGF=$M/log/btaudio.log

log() { echo "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) [btaudio.sh] $*" >>$LOGF; }

prep() {
    mkdir -p $RUN $M/log 2>/dev/null
    cp -f $D/btaudio $BIN 2>/dev/null && chmod 755 $BIN 2>/dev/null
    [ -x $BIN ] || BIN=$D/btaudio
}

ps_running() {
    pidin ar 2>/dev/null | awk '{p=$2; sub(".*/","",p); if (p=="PhoneServer") f=1} END{exit f?0:1}'
}
# zweiter Debugger am PhoneServer? Frueher der PAN-Patch (pspatch hook), der ist seit 05.12.2026 entfernt.
# Alte Pruefung war immer wahr: pidin ar zeigt auch den awk-Aufruf selbst mit dem Text "pspatch hook".
# [p]spatch passt nicht auf das eigene Muster.
other_dbg() {
    pidin ar 2>/dev/null | awk '/[p]spatch hook/ {f=1} END{exit f?0:1}'
}
pid_ok() { [ -f $RUN/$1.pid ] && kill -0 $(cat $RUN/$1.pid) 2>/dev/null; }

start_mon() {
    pid_ok mon && return 0
    pid_ok hook && return 0          # hook hat den Monitor als Kind-Prozess
    mkdir -p $M/log/btdts 2>/dev/null
    BTAUDIO_DTS=$M/log/btdts $BIN mon </dev/null >>$LOGF 2>&1 &
    echo $! >$RUN/mon.pid
}
stop_mon() { pid_ok mon && kill $(cat $RUN/mon.pid) 2>/dev/null; rm -f $RUN/mon.pid; }

start_hook() {
    pid_ok hook && { echo "hook laeuft schon"; return 0; }
    if other_dbg; then
        log "pspatch hook (PAN-Patch) haengt schon am PhoneServer - Breitband-Hook NICHT gestartet"
        echo "FEHLER: alter pspatch hook (PAN-Patch) laeuft noch - Radio neu starten"
        start_mon
        return 1
    fi
    out=$($BIN status 2>&1)
    case "$out" in *firmware=ok*) ;; *) log "Firmware-Check: $out"; echo "$out"; start_mon; return 3 ;; esac
    stop_mon
    $BIN hook </dev/null >>$LOGF 2>&1 &
    echo $! >$RUN/hook.pid
    log "Breitband-Hook gestartet (pid $!), wirkt beim naechsten Bluetooth-Start"
    echo "hook gestartet"
}
stop_hook() {
    if pid_ok hook; then
        kill $(cat $RUN/hook.pid) 2>/dev/null
        i=0; while [ $i -lt 5 ] && pid_ok hook; do sleep 1; i=$((i+1)); done
        log "Breitband-Hook beendet"
    fi
    rm -f $RUN/hook.pid
}

prep
case "$1" in
    status)
        $BIN status
        pid_ok hook && echo "hook=laeuft" || echo "hook=aus"
        pid_ok mon && echo "monitor=laeuft (eigen)" || { pid_ok hook && echo "monitor=laeuft (im hook)" || echo "monitor=aus"; }
        [ -f $XSW/BT_WIDEBAND ] && echo "schalter=BT_WIDEBAND an" || echo "schalter=BT_WIDEBAND aus"
        ;;
    on)
        # v2 (05.12.2026): Breitband laeuft ab Werk (04.12.: 6:45 min WBS=1 ohne Hook), der Hook
        # wird nicht mehr gebraucht. Nur noch fuer Tests von Hand: "on force".
        if [ "$2" = force ]; then start_hook
        else echo "Breitband ist ab Werk an, Hook nicht noetig (Test: btaudio.sh on force)"; start_mon; fi ;;
    dts) mkdir -p $M/log/btdts; out=$(BTAUDIO_DTS=$M/log/btdts $BIN dts 2>&1); echo "$out"; echo "$out" >>$LOGF ;;
    off) stop_hook; start_mon; echo "hook aus, Monitor laeuft (Wirkung bis zum naechsten BT-Start)" ;;
    --boot)
        i=0
        while [ $i -lt 300 ] && ! ps_running; do sleep 1; i=$((i+1)); done
        if ! ps_running; then log "PhoneServer nach 300 s nicht gefunden"; exit 2; fi
        sleep 1
        # v2: nie mehr Hook beim Start. Breitband (mSBC) handelt das Modul ab Werk aus.
        [ -f $XSW/BT_WIDEBAND ] && log "Start nach ${i}s, Schalter BT_WIDEBAND wird ignoriert (Breitband ab Werk an, Hook entfernt): nur Monitor" \
                                || log "Start nach ${i}s: nur Monitor (Breitband ab Werk an)"
        start_mon
        ;;
    *)
        echo "Aufruf: ksh $0 status|on [force]|off|dts|--boot"
        exit 2
        ;;
esac
