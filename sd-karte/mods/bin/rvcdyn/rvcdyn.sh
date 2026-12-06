#!/bin/ksh
# rvcdyn Stufe 1: Test fuer dynamische Rueckfahrlinien ueber dem Kamerabild (Low-Kamera).
#
# Befund: Die gruenen/roten Linien sind in das Videobild der Kamera eingebrannt, das Radio zeichnet
# sie nicht (Doku: docs/analysis/rueckfahrkamera-dynamische-linien.md im privaten Repo). Wir legen
# deshalb ZUSAETZLICH gelbe Linien ueber das Bild. Stufe 1 benutzt dafuer nur den OEM-Bildbetrachter
# /extbin/apps/bin/iv (PNG mit Alphakanal, eigenes screen-Fenster, Z-Order 255) und vorberechnete
# Bilder je Lenkradwinkel (mods/bin/rvcdyn/png, Schritt 30 Grad). Stufe 2 ersetzt das durch einen
# nativen Dienst mit libscreen.
#
#   ksh rvcdyn.sh test [verzoegerung]  nach <verzoegerung> s (Standard 20): Sichtbarkeitsprobe
#                                      (6 Fenster-Varianten je 6 s, grosse Nummer im Bild), danach
#                                      Live-Test (Linien folgen dem Lenkwinkel, live_sec Sekunden)
#   ksh rvcdyn.sh live [sekunden]      nur Live-Test, sofort
#   ksh rvcdyn.sh stop                 laufenden Test beenden, Overlay weg
#   ksh rvcdyn.sh status               letzte Zeilen von mods/log/rvcdyn.log
#   ksh rvcdyn.sh set <k> <wert>       Wert in mods/config/rvcdyn.cfg (enable 0|1, variant 1-6, sign 1|-1, delay, live_sec)
#
# Stufe 2 (nativer Dienst mods/bin/rvcdyn/rvcdyn, libscreen, stufenlose Linien):
#   ksh rvcdyn.sh start                Dienst starten (boot.sh, wenn enable=1). Sichtbar nur bei vis=1
#                                      von der HMI-Erweiterung (/ramdisk/sdmods/rvc) oder im Test (show)
#   ksh rvcdyn.sh show [sekunden]      Linien fuer <sekunden> (Standard 90) erzwingen: GEM tippen, R einlegen
#   ksh rvcdyn.sh down                 Dienst beenden
#   ksh rvcdyn.sh get <k>              Wert lesen (fuer das GEM-Menue)
#
# Ablauf im Auto: Motor an, stehen, Fuss auf der Bremse. Im GEM "Test starten" tippen, dann den
# Rueckwaertsgang einlegen. Die Kamera erscheint, unsere Varianten 1..6 kommen nacheinander.
# Notieren, welche Nummern zu sehen sind. Danach das Lenkrad langsam von Anschlag zu Anschlag drehen.
#
# Sicherheit: Jedes iv-Fenster beendet sich nach wenigen Sekunden selbst (-qat), auch wenn dieses
# Skript abbricht. OEM-Kamera, RearViewCam, CarServices und HMI bleiben unveraendert.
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
PNG=$M/bin/rvcdyn/png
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
flush() { # RAM-Log gesammelt auf die Karte (Karte ist langsam, nur am Ende schreiben)
    [ -d "$M/log" ] && [ -s $LOG ] && cat $LOG >> $CARLOG 2>/dev/null && : > $LOG
    sync 2>/dev/null
}
pids_of() { pidin ar 2>/dev/null | awk -v n="$1" '{ p=$2; sub(".*/", "", p); if (p == n) printf "%s ", $1 }'; }

IV=""
for c in /extbin/apps/bin/iv /extbin/apps/bin/oem/iv; do [ -x $c ] && [ -z "$IV" ] && IV=$c; done

# iv-Kopie unter eigenem Namen, damit "stop" nur unsere Fenster beendet
prep_iv() {
    [ -n "$IV" ] || { log "FEHLER: /extbin/apps/bin/iv fehlt"; return 1; }
    [ -x $W/rvcview ] || { cp $IV $W/rvcview 2>/dev/null && chmod 755 $W/rvcview; }
    [ -x $W/rvcview ] || { log "FEHLER: iv-Kopie nach $W nicht moeglich"; return 1; }
}

variant_args() {
    case "$1" in
        1) echo "-z=255" ;;
        2) echo "-z=255 -layer=1" ;;
        3) echo "-z=255 -layer=2" ;;
        4) echo "-z=255 -wname=DPY_OPS" ;;
        5) echo "-z=255 -wname=DPY_HMI2" ;;
        6) echo "-z=255 -layer=3" ;;
        *) echo "-z=255" ;;
    esac
}

show() { # show <png> <sekunden> <variante>  -> PID in $SHOWN
    LD_LIBRARY_PATH=$LDP $W/rvcview -f=$1 -bg=alpha -pos=0,0 -qat=$2 $(variant_args $3) </dev/null >> $LOG 2>&1 &
    SHOWN=$!
}

state() { # Zustand fuer das Log: Lenkwinkel (Rohwert *10), Kamera-Prozesse
    S=""
    [ -f $AACAR ] && S=$(awk -F= '$1=="steer_deg10" { print $2; exit }' < $AACAR)
    echo "steer_deg10=${S:--} vcapture=[$(pids_of VCapture)] rvc=[$(pids_of RearViewCam)]"
}

steer_bucket() { # Lenkradwinkel -> Dateiname s_m450..s_p450
    S=""
    [ -f $AACAR ] && S=$(awk -F= '$1=="steer_deg10" { print $2; exit }' < $AACAR)
    [ -z "$S" ] && { echo ""; return; }
    awk -v s="$S" -v sg="$(cfg sign 1)" -v sc="$(cfg scale 1)" 'BEGIN {
        d = s / 10.0 * sg * sc; b = int((d < 0 ? -d : d) / 30.0 + 0.5) * 30; if (b > 450) b = 450
        printf "s_%s%d", (d < 0 && b > 0) ? "m" : "p", b }'
}

probe() {
    log "=== Sichtbarkeitsprobe: 6 Varianten je 6 s (Nummer im Bild = Variante) ==="
    for v in 1 2 3 4 5 6; do
        log "Variante $v: $(variant_args $v) | $(state)"
        show $PNG/var$v.png 6 $v
        sleep 6
        kill $SHOWN 2>/dev/null
    done
}

live() { # live <sekunden>
    V=$(cfg variant 1)
    log "=== Live-Test $1 s, Variante $V, sign=$(cfg sign 1) scale=$(cfg scale 1) ==="
    i=0; LAST=""; OLD=""
    while [ $i -lt $1 ]; do
        [ -f $W/stop ] && break
        B=$(steer_bucket)
        [ -z "$B" ] && B=s_p0
        if [ "$B" != "$LAST" ] || [ $((i % 2)) = 0 ]; then
            # neues Fenster zuerst, dann das alte schliessen (kein Schwarzbild dazwischen)
            show $PNG/$B.png 3 $V
            [ -n "$OLD" ] && kill $OLD 2>/dev/null
            OLD=$SHOWN
        fi
        [ "$B" != "$LAST" ] && log "t=$i bild=$B $(state)"
        LAST=$B
        sleep 1
        i=$((i + 1))
    done
    [ -n "$OLD" ] && kill $OLD 2>/dev/null
}

info() {
    log "Karte=$SD iv=$IV png=$(ls $PNG 2>/dev/null | awk 'END{print NR}') Dateien"
    log "Prozesse: $(pidin ar 2>/dev/null | awk '/VCapture|RearViewCam|screen-cda|DisplayManagement/ { printf "%s ", $0 }')"
}

slog() {
    log "--- sloginfo (screen/iv/rvc, letzte 40) ---"
    sloginfo 2>/dev/null | grep -i -E "rvcview|screen|layer|rvc|vcapture|DPY_" | awk '{a[NR%40]=$0} END {for (i=NR+1;i<=NR+40;i++) if ((i%40) in a) print a[i%40]}' >> $LOG 2>&1
}

case "${1:-status}" in
    test)
        [ -n "$SD" ] || { echo "FEHLER: SD-Karte mit mods/bin/rvcdyn nicht gefunden"; exit 1; }
        DLY=${2:-$(cfg delay 20)}
        rm -f $W/stop
        echo "Test startet in $DLY s: jetzt Rueckwaertsgang einlegen (stehen, Bremse). Ergebnis: mods/log/rvcdyn.log"
        (
            prep_iv || { flush; exit 1; }
            log "##### rvcdyn Test $(date 2>/dev/null) #####"
            info
            sleep $DLY
            log "Start: $(state)"
            probe
            flush
            live $(cfg live_sec 60)
            slog
            log "Ende: $(state)"
            flush
        ) </dev/null >/dev/null 2>&1 &
        ;;
    live)
        [ -n "$SD" ] || { echo "FEHLER: SD-Karte nicht gefunden"; exit 1; }
        rm -f $W/stop
        echo "Live-Test laeuft ${2:-$(cfg live_sec 60)} s. Ergebnis: mods/log/rvcdyn.log"
        ( prep_iv || exit 1; info; live ${2:-$(cfg live_sec 60)}; slog; flush ) </dev/null >/dev/null 2>&1 &
        ;;
    stop)
        : > $W/stop
        rm -f $W/force
        slay -f -Q rvcview >/dev/null 2>&1
        echo "Overlay beendet"
        ;;
    status)
        echo "Dienst: [$(pids_of rvcdyn)] enable=$(cfg enable 1)"
        [ -f $M/log/rvcdyn-native.log ] && awk '{a[NR%12]=$0} END {for (i=NR+1;i<=NR+12;i++) if ((i%12) in a) print a[i%12]}' < $M/log/rvcdyn-native.log
        if [ -f "$CARLOG" ]; then
            awk '{a[NR%25]=$0} END {for (i=NR+1;i<=NR+25;i++) if ((i%25) in a) print a[i%25]}' < "$CARLOG"
        else
            echo "noch kein Test gelaufen (mods/log/rvcdyn.log fehlt)"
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
            enable:0|enable:1|variant:[1-6]|sign:1|sign:-1|delay:[0-9]|delay:[0-9][0-9]|live_sec:[0-9]|live_sec:[0-9][0-9]|live_sec:[0-9][0-9][0-9]) ;;
            *) echo "FEHLER: erlaubt enable 0|1, variant 1-6, sign 1|-1, delay 0-99, live_sec 0-999"; exit 2 ;;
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
        echo "rvcdyn.sh start | show [s] | down | test [s] | live [s] | stop | status | set <k> <v> | get <k>"; exit 2 ;;
esac
exit 0
