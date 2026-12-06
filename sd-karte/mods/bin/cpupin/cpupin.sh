#!/bin/sh
# Kern-Aufteilung (RC45, Schalter cpu= in mods/config/aa.cfg, GEM-Menue "cpu"):
#   cpu=1  AndroidAuto auf dem zweiten Kern (macht das AA-Binary selbst, RC45),
#          HMI (j9) und Display/Touch (DisplayManagement) auf dem ersten Kern
#   cpu=2  umgekehrt
#   cpu=0  aus: beide Kerne fuer alle (VW-Standard)
# Aufruf aus boot.sh:  ksh <Karte>/mods/bin/cpupin/cpupin.sh <Karte> &
# Laeuft aus einer RAM-Kopie (Karte darf gezogen werden), prueft alle 30 s:
# neue PID (HMI-Neustart) oder geaenderter Schalter -> neu setzen. Das
# Hilfsprogramm cpupin setzt nur die Kernmaske der Threads (procfs
# DCMD_PROC_THREADCTL), es beendet oder stoppt nichts und schreibt nichts in
# den Prozess. Log: <Karte>/mods/log/cpupin.log (nur bei Aenderungen).
# Rueckbau: cpu=0 im Menue oder Karte ziehen und Radio neu starten.
SD=${1:-/sdc1}; SD=${SD%/}
M=$SD/mods; XCFG=$M/config; XSW=$M/config/schalter; XBIN=$M/bin
RUN=/ramdisk/sdmods
case "$0" in
    /ramdisk/*) ;;
    *) mkdir -p $RUN/cpupin 2>/dev/null
       if cp "$0" $RUN/cpupin/cpupin.sh 2>/dev/null && cp "$XBIN/cpupin/cpupin" $RUN/cpupin/cpupin 2>/dev/null; then
           chmod 755 $RUN/cpupin/cpupin 2>/dev/null
           exec ksh $RUN/cpupin/cpupin.sh "$SD"
       fi
       exit 3 ;;
esac
BIN=$RUN/cpupin/cpupin
LOG=$M/log/cpupin.log
NAMES="j9 DisplayManagement"
log() { echo "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) $*" >> $LOG 2>/dev/null; }
getcpu() {
    f=$RUN/aa.cfg; [ -f $f ] || f=$XCFG/aa.cfg
    [ -f $f ] || { echo 0; return; }
    awk -F= '$1 == "cpu" { v = $2 } END { sub(/[^0-9].*/, "", v); print v + 0 }' < $f
}
pids() {   # $1 = Programmname ohne Pfad
    pidin ar 2>/dev/null | awk -v n="$1" '{ p = $2; sub(/.*\//, "", p); if (p == n) print $1 }'
}
LAST=""
log "cpupin gestartet, Karte $SD, cpu=$(getcpu)"
sleep 20
while :; do
    C=$(getcpu)
    case "$C" in 1) MASK=1 ;; 2) MASK=2 ;; *) MASK=3 ;; esac
    NOW="$MASK"
    PL=""
    for n in $NAMES; do
        for p in $(pids $n); do PL="$PL $p"; NOW="$NOW $n=$p"; done
    done
    if [ "$NOW" != "$LAST" ]; then
        if [ "$MASK" = 3 ] && [ -z "$LAST" ]; then
            log "cpu=0: Kern-Aufteilung aus, nichts geaendert"
        elif [ -n "$PL" ]; then
            log "cpu=$C: Maske $MASK fuer$PL ($NOW)"
            $BIN $MASK $PL >> $LOG 2>&1
            log "cpupin rc=$?"
        else
            log "cpu=$C: keine Prozesse gefunden ($NAMES)"
        fi
        LAST="$NOW"
    fi
    sleep 30
done
