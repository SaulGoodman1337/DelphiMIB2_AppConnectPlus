#!/bin/sh
# gst: GStreamer-Probe auf dem Radio (Machbarkeit + Framework-Latenz), nur Messung, aendert nichts.
#
# gstprobe ist GLib 2.56 + GStreamer 1.16 statisch fuer QNX 6.5 (features/gstreamer-qnx, gebaut in
# build-sd mit der Radio-Toolchain, -marm). Kein dlopen, keine Plugin-Registry, nichts im Radio-Dateisystem.
# Ablauf beim Start (Schalter GST_PROBE):
#   1. 240 s warten (AA-Sitzung und HMI sollen zuerst stehen),
#   2. "gstprobe info" (Versionen, eingebaute Elemente) und "gstprobe lat 300 32768"
#      (appsrc ! queue ! appsink, 300 Puffer a 32 KiB ~ ein AA-H.264-Frame, min/avg/max in us)
#      mit niedriger Prioritaet (nice +10), jeweils mit Zeitgrenze 60 s,
#   3. Ergebnis nach mods/log/gst.log (einmal je Start, gebuendelt geschrieben).
# Zweck: Frage aus gstreamer-qnx-portierung-latenz.md beantworten, ob GStreamer auf dem Radio laeuft
# und welche Grundlatenz das Framework selbst hat (Basis fuer eine spaetere eigene AA-Pipeline).
# Schalter: mods/config/schalter/GST_PROBE (GEM "AA Schalter > Diagnose"). Fehlt er, passiert nichts.
# AP-Schutz: schreibt nur /ramdisk/sdmods/gst und mods/log/. Kein geschuetzter Pfad.
#
#   ksh <Karte>/mods/bin/gst/gst.sh --boot    aus boot.sh
#   ksh <Karte>/mods/bin/gst/gst.sh now       sofort messen (GEM/Telnet)

case "$0" in */*) D=${0%/*} ;; *) D=. ;; esac
case "$D" in /*) ;; *) D=$(pwd)/$D ;; esac
SDM=${D%/bin/gst}
LOG=$SDM/log/gst.log
W=/ramdisk/sdmods/gst
SW=$SDM/config/schalter/GST_PROBE
BUF=$W/gst.buf

ts() { date '+%Y-%m-%d %H:%M:%S' 2>/dev/null; }

run_to() {   # run_to <sekunden> <befehl...>: Befehl mit Zeitgrenze, Ausgabe nach $BUF
    t=$1; shift
    "$@" >> $BUF 2>&1 &
    p=$!
    i=0
    while kill -0 $p 2>/dev/null; do
        i=$((i + 1))
        if [ $i -ge $t ]; then kill -9 $p 2>/dev/null; echo "ABBRUCH nach ${t} s" >> $BUF; break; fi
        sleep 1
    done
    wait $p 2>/dev/null
    echo "rc=$?" >> $BUF
}

measure() {
    NICE=""
    command -v nice >/dev/null 2>&1 && NICE="nice -n 10"
    mkdir -p $W $SDM/log 2>/dev/null
    [ -x $W/gstprobe ] || { cp $D/gstprobe $W/gstprobe 2>/dev/null && chmod 755 $W/gstprobe; }
    : > $BUF
    echo "$(ts) gst: Start ($1)" >> $BUF
    if [ ! -x $W/gstprobe ]; then
        echo "$(ts) gst: gstprobe fehlt oder nicht ausfuehrbar" >> $BUF
    else
        echo "--- gstprobe info" >> $BUF
        run_to 60 $NICE $W/gstprobe info
        echo "--- gstprobe lat 300 32768" >> $BUF
        run_to 60 $NICE $W/gstprobe lat 300 32768
    fi
    echo "$(ts) gst: Ende" >> $BUF
    cat $BUF >> $LOG
}

case "$1" in
    --boot)
        [ -f $SW ] || exit 0
        sleep 240
        [ -f $SW ] || exit 0
        measure boot
        ;;
    now) measure manuell; cat $BUF ;;
    *) echo "Aufruf: gst.sh --boot | now" ;;
esac
