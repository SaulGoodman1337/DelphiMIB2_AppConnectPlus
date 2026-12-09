#!/bin/ksh
# rvcdyn: dynamische Rueckfahrlinien ueber dem Kamerabild (Low-Kamera).
#
# Befund: Die gruenen/roten Linien sind in das Videobild der Kamera eingebrannt, das Radio zeichnet
# sie nicht (Doku: docs/analysis/rueckfahrkamera-dynamische-linien.md im privaten Repo). Der native
# Dienst mods/bin/rvcdyn/rvcdyn legt deshalb ZUSAETZLICH gelbe Linien ueber das Bild (libscreen,
# stufenlos, geglaettet). Der alte Stufe-1-Test mit PNG-Bildern ueber iv ist entfernt (09.12.).
#
#   ksh rvcdyn.sh start                Dienst starten (boot.sh, wenn enable=1). Sichtbar nur bei vis=1
#                                      von der HMI-Erweiterung (/ramdisk/sdmods/rvc) oder im Test (show)
#   ksh rvcdyn.sh show [sekunden]      Linien fuer <sekunden> (Standard 90) erzwingen: GEM tippen, R einlegen
#   ksh rvcdyn.sh down                 Dienst beenden
#   ksh rvcdyn.sh get <k>              Wert lesen (fuer das GEM-Menue)
#   ksh rvcdyn.sh set <k> <wert>       Wert in mods/config/rvcdyn.cfg (enable 0|1, sign 1|-1, smooth_ms 0-9999)
#   ksh rvcdyn.sh status | stop        Log anzeigen bzw. erzwungene Anzeige beenden
#
# AP-Schutz: liest nur, schreibt nur /ramdisk/rvcdyn und mods/log/rvcdyn.log. Kein geschuetzter Pfad.

RUN=/ramdisk/sdmods
W=/ramdisk/rvcdyn
D=${0%/*}; [ "$D" = "$0" ] && D=.
SD=""
[ -f $RUN/card ] && read SD < $RUN/card
if [ -z "$SD" ] || [ ! -d "$SD/mods" ]; then
    # Projektregel: keine festen /sdcN-Pfade; Kartenwurzel aus dem eigenen Skriptpfad
    case "$D" in /*) ;; *) D=$(cd "$D" 2>/dev/null && pwd) ;; esac
    SD=${D%/mods/bin/rvcdyn}
    [ "$SD" = "$D" ] || [ ! -d "$SD/mods" ] && SD=""
fi
M=$SD/mods
CFG=$M/config/rvcdyn.cfg
CARLOG=$M/log/rvcdyn.log
LOG=$W/rvcdyn.log
AACAR=$RUN/aa_car
LDP=/proc/boot:/extbin/apps/lib:/ifs2:/extbin/apps/usr/lib/graphics:/extbin/apps/usr/lib/graphics/jacinto6

[ -d $W ] || mkdir $W 2>/dev/null

cfg() { # cfg <schluessel> <standard>
    v=""
    [ -f "$CFG" ] && v=$(awk -v k="$1" '{ sub(/\r$/, ""); if ($0 ~ "^" k "[ \t]*=") { v=substr($0, index($0, "=")+1); gsub(/[ \t]/, "", v); print v; exit } }' < "$CFG")
    [ -n "$v" ] && echo "$v" || echo "$2"
}
log() { echo "$(date '+%H:%M:%S' 2>/dev/null) $*" >> $LOG; }
pids_of() { pidin ar 2>/dev/null | awk -v n="$1" '{ p=$2; sub(".*/", "", p); if (p == n) printf "%s ", $1 }'; }

case "${1:-status}" in
    stop)
        rm -f $W/force
        echo "Erzwungene Anzeige beendet (der Dienst laeuft weiter, siehe down)"
        ;;
    status)
        echo "Dienst: [$(pids_of rvcdyn)] enable=$(cfg enable 1)"
        [ -f $M/log/rvcdyn-native.log ] && awk '{a[NR%12]=$0} END {for (i=NR+1;i<=NR+12;i++) if ((i%12) in a) print a[i%12]}' < $M/log/rvcdyn-native.log
        if [ -f "$CARLOG" ]; then
            awk '{a[NR%25]=$0} END {for (i=NR+1;i<=NR+25;i++) if ((i%25) in a) print a[i%25]}' < "$CARLOG"
        else
            echo "noch keine Anzeige im Log (mods/log/rvcdyn.log fehlt)"
        fi
        ;;
    start)
        [ -n "$SD" ] || { echo "FEHLER: SD-Karte nicht gefunden"; exit 1; }
        [ "$(cfg enable 1)" = 1 ] || { echo "rvcdyn aus (enable=0)"; exit 0; }
        [ -n "$(pids_of rvcdyn)" ] && { echo "rvcdyn laeuft schon [$(pids_of rvcdyn)]"; exit 0; }
        [ -f $M/bin/rvcdyn/rvcdyn ] || { echo "FEHLER: mods/bin/rvcdyn/rvcdyn fehlt"; exit 1; }
        cp $M/bin/rvcdyn/rvcdyn $W/rvcdyn 2>/dev/null && chmod 755 $W/rvcdyn || { echo "FEHLER: Kopie nach $W"; exit 1; }
        LD_LIBRARY_PATH=$LDP on -p 9 $W/rvcdyn $CFG $M/log/rvcdyn-native.log </dev/null >/dev/null 2>&1 &
        echo "rvcdyn gestartet (PID $!), Log mods/log/rvcdyn-native.log" ;;
    down)
        slay -f -Q rvcdyn >/dev/null 2>&1
        echo "rvcdyn beendet" ;;
    show)
        [ -n "$SD" ] || { echo "FEHLER: SD-Karte nicht gefunden"; exit 1; }
        if [ -z "$(pids_of rvcdyn)" ]; then
            [ "$(cfg enable 1)" = 1 ] || { echo "rvcdyn aus (enable=0), erst einschalten"; exit 1; }
            ksh $0 start >/dev/null
        fi
        echo "${2:-90}" > $W/force
        echo "Linien ${2:-90} s an: jetzt Rueckwaertsgang einlegen und lenken (Log mods/log/rvcdyn-native.log)" ;;
    get)
        cfg "$2" "$3" ;;
    set)
        case "$2:$3" in
            enable:0|enable:1|sign:1|sign:-1|smooth_ms:[0-9]|smooth_ms:[0-9][0-9]|smooth_ms:[0-9][0-9][0-9]|smooth_ms:[0-9][0-9][0-9][0-9]) ;;
            *) echo "FEHLER: erlaubt enable 0|1, sign 1|-1, smooth_ms 0-9999 (0 = keine Glaettung)"; exit 2 ;;
        esac
        [ -n "$SD" ] || { echo "FEHLER: SD-Karte nicht gefunden"; exit 1; }
        [ -f "$CFG" ] || : > "$CFG"
        awk -v k="$2" -v v="$3" '{ l=$0; sub(/\r$/, "", l)
            if (!done && l ~ ("^#?[ \t]*" k "[ \t]*=")) { print k "=" v; done=1; next } print }
            END { if (!done) print k "=" v }' < "$CFG" > $W/cfg.part && cp $W/cfg.part "$CFG" && sync 2>/dev/null
        echo "$2=$3 gespeichert (mods/config/rvcdyn.cfg)"
        [ "$2:$3" = enable:1 ] && ksh $0 start
        [ "$2:$3" = enable:0 ] && ksh $0 down
        [ "$2" = sign ] && [ -n "$(pids_of rvcdyn)" ] && { ksh $0 down >/dev/null; sleep 1; ksh $0 start >/dev/null; echo "Dienst neu gestartet"; } ;;
    *)
        echo "rvcdyn.sh start | show [s] | down | stop | status | set <k> <v> | get <k>"; exit 2 ;;
esac
exit 0
