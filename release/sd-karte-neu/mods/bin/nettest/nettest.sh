#!/bin/sh
# nettest: Durchsatz-Messung Handy <-> Radio ueber das Radio-eigene Funkmodul
# (WLAN-Hotspot, WLAN-Client oder Bluetooth-PAN). Startet den OEM-iperf
# (/extbin/apps/bin/iperf, iperf 2) als Server auf dem WLAN/BT-Netzwerkstack
# /dev/d_ugzzf. Am Handy misst eine iperf-2-App als Client gegen die Radio-Adresse.
#
# Nur fluechtig: Arbeitsdateien in /ramdisk, Firewall-Regel nur im RAM (pfctl -R).
# Keine AP-geschuetzte Datei wird beruehrt (/etc, /extbin, /proc/boot unveraendert).
#
#   sh <Karte>/mods/bin/nettest/nettest.sh --boot   aus boot.sh, wenn Schalter
#                                                    mods/config/schalter/NET_TEST existiert
#   sh <Karte>/mods/bin/nettest/nettest.sh start|stop|status
#
# Log: <Karte>/mods/log/nettest.log (iperf-Ausgabe wird alle 30 s gesammelt
# auf die Karte geschrieben, nicht zeilenweise: die Karte ist langsam).

case "$0" in */*) D=${0%/*} ;; *) D=. ;; esac
case "$D" in /*) ;; *) D=$(pwd)/$D ;; esac
SDM=${D%/bin/nettest}
LOG=$SDM/log/nettest.log
RUN=/ramdisk/sdmods/nettest
PORT=5001
WSTACK=/dev/d_ugzzf
PFDEV=$WSTACK/dev/pf
IPERF=/extbin/apps/bin/iperf
IFC=/extbin/apps/usr/bin/ifconfig; [ -x $IFC ] || IFC=ifconfig

log() { echo "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) [nettest] $*" >> $LOG; }

PFCTL=""
for p in $(command -v pfctl 2>/dev/null) /usr/sbin/pfctl /sbin/pfctl /proc/boot/pfctl /extbin/apps/usr/sbin/pfctl /extbin/apps/usr/bin/pfctl; do
    [ -x "$p" ] && { PFCTL=$p; break; }
done

running() { [ -f $RUN/iperf.pid ] && kill -0 $(cat $RUN/iperf.pid) 2>/dev/null; }
# Adressen von wlan0/pan0 im WLAN/BT-Stack. Ohne IPv4-Adresse (Hotspot aus und in keinem WLAN
# angemeldet) steht hier ausdruecklich "keine", damit das Log nicht wie ein Skriptfehler aussieht.
addrs() {
    A=$(SOCK=$WSTACK $IFC -a 2>/dev/null | awk '/^[^ \t]/{i=$1; sub(":$","",i)} /inet /{ if (i !~ /^lo/) printf "%s=%s ", i, $2 }')
    if [ -n "$A" ]; then echo "$A"; else echo "keine (wlan0 ohne IPv4: Hotspot am Radio aus und in keinem WLAN angemeldet)"; fi
}

fw_rules() { $PFCTL -p $PFDEV -sr 2>/dev/null; }
fw_has() { fw_rules | grep -q "port = $PORT "; }
fw_on() {
    [ -n "$PFCTL" ] && [ -e $PFDEV ] || return 1
    fw_has && return 0
    fw_rules | grep -v "port = $PORT " > $RUN/pf.active
    [ -s $RUN/pf.active ] || return 0
    awk -v a="pass in quick proto tcp from any to any port $PORT keep state" \
        -v b="pass in quick proto udp from any to any port $PORT keep state" \
        '!done && $1 != "scrub" { print a; print b; done = 1 } { print } END { if (!done) { print a; print b } }' \
        < $RUN/pf.active > $RUN/pf.new
    if $PFCTL -p $PFDEV -R -f $RUN/pf.new > $RUN/pf.err 2>&1; then
        log "Port $PORT (TCP+UDP) in der WLAN-Firewall geoeffnet (nur RAM)"
    else
        log "Firewall-Regel nicht gesetzt (OEM-Regeln bleiben): $(cat $RUN/pf.err)"
    fi
}
fw_off() {
    [ -n "$PFCTL" ] && [ -e $PFDEV ] || return 0
    fw_has || return 0
    fw_rules | grep -v "port = $PORT " > $RUN/pf.oem
    [ -s $RUN/pf.oem ] && $PFCTL -p $PFDEV -R -f $RUN/pf.oem > /dev/null 2>&1 && log "Firewall-Regel entfernt"
}

# neue iperf-Zeilen gesammelt auf die Karte schreiben
flush() {
    [ -f $RUN/iperf.out ] || return 0
    N=$(awk 'END { print NR }' < $RUN/iperf.out)
    O=0; [ -f $RUN/flushed ] && O=$(cat $RUN/flushed)
    [ "$N" -gt "$O" ] || return 0
    awk -v o="$O" 'NR > o' < $RUN/iperf.out >> $LOG
    echo "$N" > $RUN/flushed
}

do_start() {
    mkdir -p $RUN
    [ -x $IPERF ] || { log "FEHLER: $IPERF fehlt"; echo "iperf fehlt"; return 1; }
    [ -e $WSTACK ] || { log "WLAN/BT-Stack $WSTACK fehlt (Bluetooth/WLAN aus?)"; echo "Stack fehlt"; return 1; }
    if running; then echo "laeuft schon (pid $(cat $RUN/iperf.pid))"; return 0; fi
    : > $RUN/iperf.out; echo 0 > $RUN/flushed
    SOCK=$WSTACK $IPERF -s -p $PORT -i 1 -f m >> $RUN/iperf.out 2>&1 &
    echo $! > $RUN/iperf.pid
    fw_on
    log "iperf-Server gestartet (pid $(cat $RUN/iperf.pid), TCP-Port $PORT, Adressen: $(addrs))"
    echo "iperf-Server laeuft, Port $PORT, Adressen: $(addrs)"
}

do_stop() {
    running && kill $(cat $RUN/iperf.pid) 2>/dev/null
    [ -f $RUN/loop.pid ] && kill $(cat $RUN/loop.pid) 2>/dev/null
    flush; fw_off
    rm -f $RUN/iperf.pid $RUN/loop.pid
    log "iperf-Server gestoppt"
    echo "gestoppt"
}

case "$1" in
--boot)
    mkdir -p $RUN
    echo $$ > $RUN/loop.pid
    # auf den WLAN/BT-Stack warten (PhoneServer startet ihn erst mit Bluetooth)
    n=0; while [ ! -e $WSTACK ] && [ $n -lt 60 ]; do sleep 5; n=$((n+1)); done
    do_start > /dev/null
    LAST=$(addrs)
    while :; do
        sleep 30
        running || { log "iperf beendet, starte neu"; do_start > /dev/null; }
        fw_on
        NOW=$(addrs); [ "$NOW" = "$LAST" ] || { log "Adressen jetzt: $NOW"; LAST=$NOW; }
        flush
    done ;;
start)  do_start ;;
stop)   do_stop ;;
status)
    if running; then echo "an (pid $(cat $RUN/iperf.pid)), Port $PORT, Adressen: $(addrs)"; flush; exit 0
    else echo "aus"; exit 1; fi ;;
*) echo "nettest.sh --boot|start|stop|status"; exit 2 ;;
esac
