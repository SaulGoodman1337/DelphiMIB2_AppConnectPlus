#!/bin/sh
# therm: Thermik-Logger (nur lesend) fuer die Lueftersuche und die CPU-Drosselung.
#
# Was geloggt wird (alles nach <Karte>/mods/log/therm.log, gebuendelt geschrieben):
#   - MPU-Chiptemperatur je Minute (min/avg/max, Messung alle 5 s) ueber mods/bin/therm/thermrd.
#     thermrd liest NUR das Register CTRL_CORE_TEMP_SENSOR_MPU (0x4A00232C), das auch dvfsmgr-j6
#     benutzt. Kein DVFS-Client (der hat hmilat am 03.12. aufgehaengt), kein Eingriff in ThermalManager.
#   - Drossel-Ereignisse aus dem Systemlog (dvfsmgr-j6 meldet "Maximum temperature ... exceeded",
#     "level ... reenabled", "Changing Power Level (..Hz-->..Hz)"), einmal je Minute eingesammelt.
#   - einmal beim Start: Drosselschwellen aus /ramdisk/dvfs_j6.conf, laufende Thermik-Prozesse.
#   - einmal beim Start (Schalter HKP_HILFE): "HKPCmd help" -> mods/log/hkp.log. Der Lueftercode sitzt
#     nach der Firmware-Analyse im HKP (Housekeeping-Prozessor), nicht im AP oder VIP. "help" listet nur
#     dessen Shell-Befehle auf, aendert nichts. Ausgabe wird nach 8 s abgeschnitten.
#
# Schalter: mods/config/schalter/THERM_LOG (an/aus, auch im GEM unter "AA Schalter > Diagnose").
#           Faellt der Schalter weg, endet der Logger innerhalb von 5 s.
# AP-Schutz: liest nur, schreibt nur /ramdisk/sdmods/therm und mods/log/. Kein geschuetzter Pfad.
#
#   sh <Karte>/mods/bin/therm/therm.sh --boot     aus boot.sh
#   sh <Karte>/mods/bin/therm/therm.sh once       aktuelle Temperatur anzeigen (GEM)

case "$0" in */*) D=${0%/*} ;; *) D=. ;; esac
case "$D" in /*) ;; *) D=$(pwd)/$D ;; esac
SDM=${D%/bin/therm}
XSW=$SDM/config/schalter
LOG=$SDM/log/therm.log
HLOG=$SDM/log/hkp.log
W=/ramdisk/sdmods/therm
SW=$XSW/THERM_LOG

ts() { date '+%Y-%m-%d %H:%M:%S' 2>/dev/null; }
log() { echo "$(ts) $*" >> $LOG; }

prep() {
    mkdir -p $W $SDM/log 2>/dev/null
    [ -x $W/thermrd ] || { cp $D/thermrd $W/thermrd 2>/dev/null && chmod 755 $W/thermrd; }
    [ -x $W/thermrd ]
}

slog_scan() {   # neue DVFS-/Thermik-Zeilen seit dem letzten Aufruf an therm.log anhaengen
    sloginfo 2>/dev/null > $W/slog.all
    N=$(awk 'END{print NR}' < $W/slog.all)
    L=$(cat $W/slog.n 2>/dev/null); case "$L" in ""|*[!0-9]*) L=0 ;; esac
    [ "$N" -lt "$L" ] && L=0          # Systemlog uebergelaufen
    awk -v s=$L 'NR>s' < $W/slog.all | awk 'tolower($0) ~ /dvfs|therm|temperature|power level|hkp|fan|luefter/' | awk 'NR<=200 {print "slog: " $0}' > $W/slog.new
    echo $N > $W/slog.n
    [ -s $W/slog.new ] && cat $W/slog.new >> $LOG
    rm -f $W/slog.all
}

hkp_help() {
    HC=/extbin/apps/bin/HKPCmd; [ -x $HC ] || HC=$(command -v HKPCmd 2>/dev/null)
    { echo "== $(ts) HKPCmd help (nur lesend, Shell-Befehlsliste des HKP) =="; } >> $HLOG
    [ -n "$HC" ] && [ -x "$HC" ] || { echo "HKPCmd nicht gefunden" >> $HLOG; return; }
    SL0=$(sloginfo 2>/dev/null | awk 'END{print NR}')
    $HC help > $W/hkp.out 2>&1 &
    HP=$!
    sleep 8
    kill $HP 2>/dev/null && echo "(nach 8 s beendet)" >> $W/hkp.out
    cat $W/hkp.out >> $HLOG
    echo "-- Systemlog-Zeilen der letzten 8 s (Antwort des HKP kommt evtl. ueber HKPLogger):" >> $HLOG
    sloginfo 2>/dev/null | awk -v s=${SL0:-0} 'NR>s' | awk 'NR<=300' >> $HLOG
    sync 2>/dev/null
}

case "$1" in
once)
    prep || { echo "thermrd fehlt"; exit 1; }
    echo "Chiptemperatur MPU: $($W/thermrd once)"
    echo "Drosselschwellen (Stufe Takt: gesperrt ab / frei unter):"
    awk '$1 ~ /^[0-9]$/ {print "  Stufe " $1 ": " $4 " / " $5 " C"}' < /ramdisk/dvfs_j6.conf 2>/dev/null
    [ -f $LOG ] && { echo "Letzte Eintraege therm.log:"; awk '{a[NR%8]=$0} END{for(i=NR-7;i<=NR;i++) if(i>0) print a[i%8]}' < $LOG; }
    ;;
--boot)
    [ -f $SW ] || exit 0
    prep || { log "FEHLER: thermrd nicht nach $W kopierbar"; exit 1; }
    # atomare Sperre: boot.sh lief am 04.12. zweimal in derselben Sekunde, die pid-Pruefung allein
    # liess dann zwei Logger starten (doppelte Koepfe in therm.log/hkp.log)
    mkdir $W/lock 2>/dev/null || { if [ -f $W/run.pid ] && kill -0 $(cat $W/run.pid) 2>/dev/null; then exit 0; fi; }
    echo $$ > $W/run.pid
    sleep 20
    {
        echo "== $(ts) therm Start (Logger v1, thermrd nur lesend 0x4A00232C) =="
        echo "Jetzt: $($W/thermrd once 2>&1)"
        echo "Drosselschwellen /ramdisk/dvfs_j6.conf (Stufe, Last hoch/runter, gesperrt ab, frei unter):"
        awk '$1 ~ /^[0-9]$/' < /ramdisk/dvfs_j6.conf 2>/dev/null
        echo "Thermik-Prozesse:"
        pidin ar 2>/dev/null | awk 'tolower($0) ~ /thermal|dvfs|hkp/ && !/awk/'
    } >> $LOG
    sync 2>/dev/null
    [ -f $XSW/HKP_HILFE ] && hkp_help
    $W/thermrd loop $LOG 5 60 $SW </dev/null >>$W/thermrd.err 2>&1 &
    TP=$!
    while [ -f $SW ] && kill -0 $TP 2>/dev/null; do
        sleep 60
        slog_scan
    done
    log "therm Ende (Schalter weg oder thermrd beendet, rc-Datei $W/thermrd.err: $(cat $W/thermrd.err 2>/dev/null))"
    rm -f $W/run.pid; rmdir $W/lock 2>/dev/null
    ;;
*)
    echo "usage: therm.sh --boot | once"
    ;;
esac
