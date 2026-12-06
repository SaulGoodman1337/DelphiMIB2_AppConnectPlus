#!/bin/sh
# Radio-Neustart nach einer HMI-Installation, ohne geschuetzte Dateien.
#   ksh <Karte>/mods/bin/reboot/reboot.sh [anlass]
# Weg: Datei /ramdisk/sdmods/hmi_reboot.req. Die Komponente aareboot der HMI-Erweiterung
# (ab Jar 531439 Bytes) ruft dann DSIPowerManagement.rebootSystem() auf, wie VW nach einem
# Software-Update. Greift nur, wenn die GERADE LAUFENDE HMI schon aareboot hat (siehe hmi-ext.log).
# Nicht nutzbar (am Radio getestet 30.11.2026): VIPCmd "tdev r 4" (rc 0, keine Wirkung),
# "shutdown -S reboot" (schaltet nur aus).
#
# Schleifenschutz: Vor dem Neustart wird mods/log/reboot.pending geschrieben. boot.sh
# raeumt es beim naechsten Start weg und erlaubt in diesem Start keinen automatischen
# Neustart. Es gibt also nie zwei automatische Neustarts hintereinander.
case "$0" in */*) D=${0%/*} ;; *) D=. ;; esac
case "$D" in /*) ;; *) D=$(pwd)/$D ;; esac
M=${D%/bin/reboot}; XCFG=$M/config; XSW=$M/config/schalter; XBIN=$M/bin
LOG=$M/log/reboot.log
VIPCMD=/extbin/apps/bin/VIPCmd
log() { L="$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) [reboot] $*"; echo "$L"; echo "$L" >> $LOG; }

mkdir -p $M/log 2>/dev/null
log "Neustart angefordert (Anlass: ${1:-manuell})"
# Laeuft in der HMI schon eine Erweiterung mit aareboot? Die Java-Seite schreibt bei jedem
# Start "AAHmiExt v1 started" und je Komponente "<name> v1 running" nach mods/log/hmi-ext.log.
# Nur der letzte Start zaehlt. (Befund 30.11.2026 22:16: die laufende HMI hatte noch ein Jar
# ohne aareboot, deshalb passierte nichts. Das neu installierte Jar wirkt erst nach dem Neustart.)
HX=$M/log/hmi-ext.log
# Die HMI kann beim Aufruf noch hochfahren: bis 30 s auf ihren Start-Eintrag warten.
i=0
while :; do
    AR=$(awk '/AAHmiExt v1 started/ { a = 0 } /aareboot v1 running/ { a = 1 } END { print a + 0 }' 2>/dev/null < $HX)
    [ "$AR" = 1 ] || [ $i -ge 20 ] && break
    sleep 2; i=$((i+2))
done
# Befund 03.12.2026 20:52: hmi-ext.log war nach dem Kartentausch neu angelegt, der Startvermerk
# der laufenden HMI (mit aareboot) stand nur in der alten Datei -> faelschlich "kein aareboot".
# Der Vermerk ist darum nur noch ein Hinweis: die Anforderung wird trotzdem gestellt; holt sie
# niemand ab, meldet der 60-s-Rueckfall unten "von Hand neu starten".
if [ "$AR" != 1 ] && [ ! -f $XSW/HMI_OFF_aareboot.Component ]; then
    log "Kein Startvermerk 'aareboot v1 running' im aktuellen hmi-ext.log, versuche den Neustart trotzdem"
fi
[ -f $XSW/HMI_OFF_aareboot.Component ] && { log "aareboot ist abgeschaltet (mods/config/schalter/HMI_OFF_aareboot.Component): von Hand neu starten"; exit 1; }
echo "${1:-manuell}" > $M/log/reboot.pending
# Persistenz sichern (offizielles Werkzeug, nur Schreibanstoss; rc 255 ist dabei normal)
[ -x /extbin/apps/bin/PersShell ] && { /extbin/apps/bin/PersShell -f >> $LOG 2>&1; log "PersShell -f rc=$?"; }
sync 2>/dev/null
# Offizieller Neustart: aareboot sieht die Datei (alle 2 s), benennt sie in hmi_reboot.done um
# und ruft DSIPowerManagement.rebootSystem() auf, wie VW nach einem Software-Update.
R=/ramdisk/sdmods
mkdir -p $R 2>/dev/null
rm -f $R/hmi_reboot.done 2>/dev/null
echo "${1:-manuell}" > $R/hmi_reboot.req
log "hmi_reboot.req gesetzt (aareboot laeuft), warte bis 60 s auf die HMI"
i=0; seen=0
while [ $i -lt 60 ]; do
    sleep 2; i=$((i+2))
    if [ $seen = 0 ] && [ -f $R/hmi_reboot.done ]; then
        seen=1; log "aareboot hat die Anforderung nach ${i}s uebernommen, rebootSystem() gesendet"
    fi
done
if [ $seen = 1 ]; then
    log "kein Neustart 60 s nach rebootSystem(): DSIPowerManagement hat nicht reagiert. Bitte mods/log/hmi-ext.log schicken."
else
    log "aareboot hat die Anforderung in 60 s nicht abgeholt. Bitte mods/log/hmi-ext.log schicken."
fi
log "Radio bitte von Hand neu starten (Zuendung aus/an)"
mv -f $R/hmi_reboot.req $R/hmi_reboot.stale 2>/dev/null
mv -f $M/log/reboot.pending $M/log/reboot.failed 2>/dev/null
sync 2>/dev/null
exit 1
