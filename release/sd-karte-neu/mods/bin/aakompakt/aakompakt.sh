#!/bin/ksh
# aakompakt: Kompaktanzeige mit Fahrzeugwerten ueber der Coolwalk-Wetterkachel (nativer Dienst, libscreen).
#
# Der Dienst mods/bin/aakompakt/aakompakt legt ein eigenes screen-Fenster an die Stelle der Wetterkachel
# und zeigt es nur, wenn das AA-Bild auf dem Display liegt (/ramdisk/sdmods/aa_vis aus dem AndroidAuto-
# Blob ab RC48-AA6S). Werte aus /ramdisk/sdmods/aaapp/values.txt (HMI-Erweiterung, jede Sekunde).
# Lage, Felder und Farben in mods/config/aakompakt.cfg; Aenderungen gelten sofort (Dienst liest neu).
#
#   ksh aakompakt.sh start             Dienst starten (boot.sh, wenn enable=1)
#   ksh aakompakt.sh down              Dienst beenden
#   ksh aakompakt.sh show [s]          Anzeige <s> Sekunden erzwingen (Standard 60), auch ohne aa_vis
#   ksh aakompakt.sh cal [s]           wie show, mit rotem Rahmen und Koordinaten (Lage einstellen)
#   ksh aakompakt.sh stop              erzwungene Anzeige sofort beenden
#   ksh aakompakt.sh foto [verz]       nach <verz> s (Standard 10) Bildschirmfoto nach mods/log/aakompakt-bild-N.bmp
#   ksh aakompakt.sh preset ul|ur|ro|ru  Lage-Vorlage (unten links/rechts, rechts oben/unten)
#   ksh aakompakt.sh move <dx> <dy>    Lage verschieben (px)
#   ksh aakompakt.sh size <dw> <dh>    Groesse aendern (px)
#   ksh aakompakt.sh felder a|b|c|d    Feldsatz (siehe unten)
#   ksh aakompakt.sh set <k> <v>       enable 0|1, gate 0|1|2, mode 0|1, x/y/w/h, cols 1-3
#   ksh aakompakt.sh get <k> [std]     Wert lesen (GEM)
#   ksh aakompakt.sh status            Zustand und letzte Logzeilen
#
# AP-Schutz: schreibt nur /ramdisk/aakompakt, mods/config/aakompakt.cfg und mods/log/aakompakt*.
# Keine OEM-Datei, kein geschuetzter Pfad (Liste docs/p0-ap-protection-audit.md).

RUN=/ramdisk/sdmods
W=/ramdisk/aakompakt
D=${0%/*}; [ "$D" = "$0" ] && D=.
SD=""
[ -f $RUN/card ] && read SD < $RUN/card
if [ -z "$SD" ] || [ ! -d "$SD/mods" ]; then
    # Projektregel: keine festen /sdcN-Pfade; Kartenwurzel aus dem eigenen Skriptpfad
    case "$D" in /*) ;; *) D=$(cd "$D" 2>/dev/null && pwd) ;; esac
    SD=${D%/mods/bin/aakompakt}
    [ "$SD" = "$D" ] || [ ! -d "$SD/mods" ] && SD=""
fi
M=$SD/mods
CFG=$M/config/aakompakt.cfg
NLOG=$M/log/aakompakt.log
LDP=/proc/boot:/extbin/apps/lib:/ifs2:/extbin/apps/usr/lib/graphics:/extbin/apps/usr/lib/graphics/jacinto6

[ -d $W ] || mkdir $W 2>/dev/null

cfg() { # cfg <schluessel> <standard>
    v=""
    [ -f "$CFG" ] && v=$(awk -v k="$1" '{ sub(/\r$/, ""); if ($0 ~ "^" k "[ \t]*=") { v=substr($0, index($0, "=")+1); sub(/^[ \t]+/, "", v); sub(/[ \t]+$/, "", v); print v; exit } }' < "$CFG")
    [ -n "$v" ] && echo "$v" || echo "$2"
}
pids_of() { pidin ar 2>/dev/null | awk -v n="$1" '{ p=$2; sub(".*/", "", p); if (p == n) printf "%s ", $1 }'; }
need_sd() { [ -n "$SD" ] || { echo "FEHLER: SD-Karte mit mods/bin/aakompakt nicht gefunden"; exit 1; }; }

put() { # put <k> <v> [<k> <v> ...]: Werte in die cfg schreiben, Dienst liest sofort neu
    need_sd
    [ -f "$CFG" ] || : > "$CFG"
    A=""; FS1=$(awk 'BEGIN { printf "%c", 28 }')   # Trenner, der in keinem Wert vorkommt (fields enthaelt ";" und "|")
    while [ $# -ge 2 ]; do A="$A$1=$2$FS1"; shift 2; done
    awk -v kv="$A" -v fs1="$FS1" 'BEGIN { n = split(kv, p, fs1); for (i = 1; i <= n; i++) if (p[i] != "") { j = index(p[i], "="); k[substr(p[i], 1, j-1)] = substr(p[i], j+1) } }
        { l = $0; sub(/\r$/, "", l); hit = ""
          for (x in k) if (!(x in done) && l ~ ("^#?[ \t]*" x "[ \t]*=")) hit = x
          if (hit != "") { print hit "=" k[hit]; done[hit] = 1; next } print }
        END { for (x in k) if (!(x in done)) print x "=" k[x] }' < "$CFG" > $W/cfg.part && cp $W/cfg.part "$CFG" && sync 2>/dev/null
    : > $W/reload
}

num() { case "$1" in -[0-9]*|[0-9]*) case "${1#-}" in *[!0-9]*) return 1 ;; esac; return 0 ;; esac; return 1; }

case "${1:-status}" in
    start)
        need_sd
        [ "$(cfg enable 0)" = 1 ] || { echo "aakompakt aus (enable=0)"; exit 0; }
        [ -n "$(pids_of aakompakt)" ] && { echo "aakompakt laeuft schon [$(pids_of aakompakt)]"; exit 0; }
        [ -f $M/bin/aakompakt/aakompakt ] || { echo "FEHLER: mods/bin/aakompakt/aakompakt fehlt"; exit 1; }
        cp $M/bin/aakompakt/aakompakt $W/aakompakt 2>/dev/null && chmod 755 $W/aakompakt || { echo "FEHLER: Kopie nach $W"; exit 1; }
        # Rueckfall mode=1 braucht eine iv-Kopie unter eigenem Namen (stop beendet dann nur unsere Fenster)
        for c in /extbin/apps/bin/iv /extbin/apps/bin/oem/iv; do [ -x $c ] && [ ! -x $W/aakview ] && cp $c $W/aakview 2>/dev/null && chmod 755 $W/aakview; done
        LD_LIBRARY_PATH=$LDP on -p 9 $W/aakompakt $CFG $NLOG </dev/null >/dev/null 2>&1 &
        echo "aakompakt gestartet (PID $!), Log mods/log/aakompakt.log" ;;
    down)
        slay -f -Q aakompakt >/dev/null 2>&1
        slay -f -Q aakview >/dev/null 2>&1
        echo "aakompakt beendet" ;;
    show|cal)
        need_sd
        if [ -z "$(pids_of aakompakt)" ]; then
            [ "$(cfg enable 0)" = 1 ] || { echo "aakompakt aus (enable=0), erst einschalten"; exit 1; }
            ksh $0 start >/dev/null
        fi
        S=${2:-60}; [ "$1" = cal ] && S=${2:-120}
        if [ "$1" = cal ]; then echo "$S cal" > $W/force; else echo "$S" > $W/force; fi
        echo "Kompaktanzeige $S s erzwungen$( [ "$1" = cal ] && echo ' mit Rahmen'): jetzt zur AA-Ansicht wechseln und Lage pruefen (x=$(cfg x 88) y=$(cfg y 300) w=$(cfg w 340) h=$(cfg h 168))" ;;
    stop)
        rm -f $W/force
        echo "erzwungene Anzeige beendet (mit aa_vis=1 bleibt sie ueber AA sichtbar)" ;;
    foto)
        need_sd
        [ -n "$(pids_of aakompakt)" ] || ksh $0 start >/dev/null
        DLY=${2:-10}
        ( sleep $DLY; : > $W/capture ) </dev/null >/dev/null 2>&1 &
        echo "Bildschirmfoto in $DLY s: jetzt zur AA-Ansicht wechseln. Datei mods/log/aakompakt-bild-N.bmp, Ergebnis im Log" ;;
    preset)
        case "$2" in
            ul) put x 88 y 300 w 340 h 168 preset ul ;;
            ur) put x 440 y 300 w 352 h 168 preset ur ;;
            ro) put x 520 y 8 w 272 h 228 preset ro ;;
            ru) put x 520 y 244 w 272 h 228 preset ru ;;
            *) echo "FEHLER: preset ul|ur|ro|ru"; exit 2 ;;
        esac
        echo "Lage $2: x=$(cfg x) y=$(cfg y) w=$(cfg w) h=$(cfg h)" ;;
    move|size)
        num "$2" && num "$3" || { echo "FEHLER: $1 <dx> <dy> (Zahlen)"; exit 2; }
        X=$(cfg x 88); Y=$(cfg y 300); WW=$(cfg w 340); HH=$(cfg h 168)
        if [ "$1" = move ]; then X=$((X + $2)); Y=$((Y + $3)); else WW=$((WW + $2)); HH=$((HH + $3)); fi
        [ $WW -lt 60 ] && WW=60; [ $HH -lt 40 ] && HH=40; [ $WW -gt 800 ] && WW=800; [ $HH -gt 480 ] && HH=480
        [ $X -lt 0 ] && X=0; [ $Y -lt 0 ] && Y=0
        [ $((X + WW)) -gt 800 ] && X=$((800 - WW)); [ $((Y + HH)) -gt 480 ] && Y=$((480 - HH))
        put x $X y $Y w $WW h $HH preset eigen
        echo "Lage: x=$X y=$Y w=$WW h=$HH" ;;
    felder)
        case "$2" in
            a) F="oil|Öl|°C;gbx|Getriebe|°C;volt|Batterie|V;out|Außen|°C"; C=2 ;;
            b) F="oil|Öl|°C;out|Außen|°C;cons|Verbrauch|l/100;range|Reichweite|km"; C=2 ;;
            c) F="oil|Öl|°C;volt|Batterie|V"; C=2 ;;
            d) F="oil|Öl|°C;gbx|Getriebe|°C;volt|Batterie|V;out|Außen|°C;cons|Verbrauch|l/100;brake|Bremse|bar"; C=3 ;;
            *) echo "FEHLER: felder a|b|c|d"; exit 2 ;;
        esac
        put fields "$F" cols $C felder $2
        echo "Felder $2: $F" ;;
    get)
        cfg "$2" "$3" ;;
    set)
        case "$2:$3" in
            enable:0|enable:1|gate:[0-2]|mode:[01]|cols:[1-3]) ;;
            x:*|y:*|w:*|h:*|radius:*) num "$3" || { echo "FEHLER: Zahl erwartet"; exit 2; } ;;
            *) echo "FEHLER: erlaubt enable 0|1, gate 0|1|2, mode 0|1, cols 1-3, x/y/w/h/radius <px>"; exit 2 ;;
        esac
        put "$2" "$3"
        echo "$2=$3 gespeichert (mods/config/aakompakt.cfg)"
        [ "$2:$3" = enable:1 ] && ksh $0 start
        [ "$2:$3" = enable:0 ] && ksh $0 down
        [ "$2" = mode ] && [ -n "$(pids_of aakompakt)" ] && { ksh $0 down >/dev/null; sleep 1; ksh $0 start >/dev/null; echo "Dienst neu gestartet"; } ;;
    status)
        A=""; [ -f $RUN/aa_vis ] && A=$(awk '{ printf "%s ", $0 }' < $RUN/aa_vis)
        echo "Dienst: [$(pids_of aakompakt)] enable=$(cfg enable 0) gate=$(cfg gate 1) mode=$(cfg mode 0)"
        echo "Lage: x=$(cfg x 88) y=$(cfg y 300) w=$(cfg w 340) h=$(cfg h 168) (Vorlage $(cfg preset ul)), Felder $(cfg felder a)"
        echo "aa_vis: ${A:-fehlt (AndroidAuto vor RC48: nur GEM-Test sichtbar)}"
        [ -f $NLOG ] && awk '{a[NR%14]=$0} END {for (i=NR+1;i<=NR+14;i++) if ((i%14) in a) print a[i%14]}' < $NLOG ;;
    *)
        echo "aakompakt.sh start|down|show [s]|cal [s]|stop|foto [s]|preset ul|ur|ro|ru|move dx dy|size dw dh|felder a-d|set k v|get k|status"; exit 2 ;;
esac
exit 0
