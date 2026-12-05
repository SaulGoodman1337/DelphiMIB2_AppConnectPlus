#!/bin/ksh
# HMI-/Touch-Latenz-Messung (Issue #30). Nur lesend, aendert nichts am System.
#
#   hmilat.sh run [sekunden] [notiz]   Messung im Vordergrund (Standard 60 s)
#   hmilat.sh bg  [sekunden] [notiz]   dasselbe im Hintergrund (fuer GEM/boot.sh)
#   hmilat.sh loop [block]             Dauerbetrieb: Bloecke a 60 s, solange mods/config/schalter/HMI_LAT liegt
#   hmilat.sh summary                  Zusammenfassung der letzten Messung zeigen
#
# Was gemessen wird, jede Sekunde:
#   - CPU-Takt, DVFS-Stufe/-Modus, Kerntemperatur, Last je Kern (eigener, nur lesender
#     DVFS-Client: /extbin/apps/usr/bin/dvfs_client -> cat /dev/dvfs_client_N)
#   - ob ein Telefon im Android-Auto-Modus steckt (USB-AOA)
#   - CPU-Fresser je Prozess (hogs aus der Firmware, -s 1)
#   - VW-HMI (j9): wie viele Threads laufen bzw. auf CPU warten (pidin)
# Am Ende: Systemlog-Eintraege der Messzeit (HMI, Watchdog, Thermik, GC, Touch), gefiltert.
# Einmal am Anfang/Ende: Thread-Prioritaeten von j9 (VW-HMI), SysServices (Touch-Weg),
# AndroidAuto, Grafik; APS-Partitionen, falls "aps" vorhanden.
#
# Ergebnis: <karte>/mods/log/hmilat.log (Zusammenfassung + Rohdaten).
# Waehrend der Messung im normalen Radiomenue tippen/wischen (Radio, Medien, Einstellungen).
# Sinnvoll: einmal OHNE Telefon, einmal MIT verbundenem Android Auto (Radiomenue im Vordergrund).
#
# Keine AP-geschuetzte Datei, nichts in /extbin, kein festes /sdcN (Karte aus /ramdisk/sdmods/card
# oder aus dem eigenen Pfad). Prioritaeten, Takt und Thermik werden NICHT veraendert.
RUN=/ramdisk/sdmods
W=$RUN/hmilat
DVC=/extbin/apps/usr/bin/dvfs_client
HOGS=/extbin/apps/usr/bin/hogs

SD=""
[ -f $RUN/card ] && read SD < $RUN/card
if [ -z "$SD" ] || [ ! -d "$SD/mods" ]; then
    case "$0" in */mods/bin/hmilat/hmilat.sh) SD=${0%/mods/bin/hmilat/hmilat.sh} ;; esac
fi
M=$SD/mods; XCFG=$M/config; XSW=$M/config/schalter; XBIN=$M/bin
LOG=$M/log/hmilat.log

ts() { date '+%Y-%m-%d %H:%M:%S' 2>/dev/null; }
# pidin mit Zeitlimit (Befund 03.12.: Messung blieb zweimal bei einem pidin-Aufruf haengen,
# erst im DVFS-Teil, dann im Schnappschuss). Haengt pidin laenger als 8 s, wird es beendet und
# die Stelle in hmilat-live.txt vermerkt; die Messung laeuft weiter.
pt() {
    mkdir -p $W 2>/dev/null
    pidin "$@" > $W/pt.out 2>/dev/null &
    ptp=$!
    ( sleep 8; kill -9 $ptp 2>/dev/null && echo "$(ts) pidin $* haengt (8 s), abgebrochen" >> $M/log/hmilat-live.txt ) </dev/null >/dev/null 2>&1 &
    ptw=$!
    wait $ptp 2>/dev/null
    kill $ptw 2>/dev/null
    cat $W/pt.out 2>/dev/null
}
pids_of() { pt ar | awk -v n="$1" '{ p=$2; sub(".*/", "", p); if (p == n) printf "%s ", $1 }'; }
aoa_active() {
    lsusb 2>/dev/null | awk '$1=="Vendor"{v=tolower($3)} $1=="Product"{p=tolower($3); if (v=="0x18d1" && p ~ /^0x2d0[0-5]$/) f=1} END{exit f?0:1}'
}
[ -x $HOGS ] || HOGS=$(command -v hogs 2>/dev/null)
[ -x $DVC ] || DVC=$(command -v dvfs_client 2>/dev/null)

# Threads (tid, Name, Prioritaet, Zustand) eines Prozesses
threads() {
    for p in $(pids_of $1); do
        echo "--- $1 (PID $p):"
        pt -p $p | awk 'NR==1 || NF>=4'
    done
}

snapshot() {
    echo "== Prozesse/Threads ($1, $(ts)) =="
    for n in j9 SysServices AndroidAuto AndroidAutoServices CarPlay ThermalManager PrioWatchdog; do echo "$(ts) Schnappschuss $1: $n" >> $M/log/hmilat-live.txt; threads $n; done
    echo "--- Grafik/Eingabe (Name enthaelt screen/display/devi/devc/io-hid/vip):"
    pt ar | awk 'tolower($0) ~ /screen|display|devi-|io-hid|devc-|vip/ && !/awk/'
    if command -v aps >/dev/null 2>&1; then
        echo "--- APS (aps show -l):"; aps show -l 2>&1 | awk 'NR<=40'
    fi
    if command -v pidin >/dev/null 2>&1; then
        echo "--- Scheduler-Partitionen (pidin -F '%a %b %N %p %H'):"
        pt -F "%a %b %N %p %H" | awk 'NR==1 || tolower($0) ~ /j9|sysservices|androidauto|carplay/' | awk 'NR<=60'
    fi
}

do_run() {
    DUR=${1:-60}; NOTE=$2
    case "$DUR" in ""|*[!0-9]*) DUR=60 ;; esac
    [ "$DUR" -lt 10 ] && DUR=10; [ "$DUR" -gt 600 ] && DUR=600
    [ -n "$SD" ] && [ -d "$M" ] || { echo "FEHLER: SD-Karte nicht gefunden"; return 1; }
    mkdir -p $M/log $W 2>/dev/null
    LIVE=$M/log/hmilat-live.txt
    # Lebenszeichen VOR allen Vorbereitungen (DVFS-Client, Schnappschuss): bleibt die Messung
    # irgendwo haengen, zeigt die letzte Zeile in hmilat-live.txt, wo.
    echo "hmilat $(ts) do_run ${DUR}s ${NOTE:--}, Karte $SD, Vorbereitung" > $LIVE
    echo "$(ts) hmilat do_run ${DUR}s ${NOTE:--}: Vorbereitung (DVFS-Client, Schnappschuss)" >> $LOG
    sync 2>/dev/null
    if [ -f $W/run.pid ] && kill -0 $(cat $W/run.pid) 2>/dev/null; then
        echo "Messung laeuft schon (PID $(cat $W/run.pid))."; return 0
    fi
    echo $$ > $W/run.pid
    rm -f $W/samples $W/hogs $W/snap0 $W/snap1 $W/dvfs.err $W/j9 $W/slog $W/dv.cur

    # eigener DVFS-Client (nur Statusabfrage), registriert sich als /dev/dvfs_client_N
    DEV=""; DPID=""
    # Befund 03.12.2026: zweimal blieb die Messung genau hier haengen (Lebenszeichen "Vorbereitung",
    # danach nichts, hmilat.err leer). Der DVFS-Client ist darum nur noch mit Schalter
    # mods/config/schalter/HMI_LAT_DVFS dabei; ohne ihn fehlen nur Takt/DVFS-Stufe/Temperatur.
    if [ -x "$DVC" ] && [ -f $XSW/HMI_LAT_DVFS ]; then
        echo "$(ts) DVFS-Client startet ($DVC)" >> $LIVE
        ls /dev 2>/dev/null | awk '/^dvfs_client_/' > $W/dev.before
        DCB=" $(pids_of dvfs_client)"   # Client des ThermalManager nie beenden
        $DVC >$W/dvfs.err 2>&1 &
        DPID=$!
        i=0
        while [ $i -lt 10 ]; do
            sleep 1; i=$((i+1))
            DEV=$(ls /dev 2>/dev/null | awk '/^dvfs_client_/' | awk 'NR==FNR{a[$0]=1; next} !($0 in a)' $W/dev.before - | awk 'NR==1')
            [ -n "$DEV" ] && break
        done
        [ -n "$DEV" ] && DEV=/dev/$DEV
    fi

    echo "$(ts) DVFS ${DEV:-keins}, Schnappschuss Start" >> $LIVE
    snapshot "Start" > $W/snap0 2>&1
    echo "$(ts) Schnappschuss fertig" >> $LIVE
    J9P=$(pids_of j9); J9P=${J9P%% *}
    SL0=$(sloginfo 2>/dev/null | awk 'END{print NR}')
    echo "$(ts) j9 ${J9P:-?}, sloginfo ${SL0:-?} Zeilen, starte Messschleife" >> $LIVE

    # hogs parallel, eine Tabelle je Sekunde
    HPID=""
    if [ -n "$HOGS" ]; then
        $HOGS -i $DUR -s 1 > $W/hogs 2>&1 &
        HPID=$!
    fi

    # Sofort ein Lebenszeichen auf die Karte: auch abgebrochene Messungen hinterlassen Daten
    echo "hmilat $(ts) Start, Dauer ${DUR}s, Notiz ${NOTE:--}, DVFS ${DEV:-keins}, j9 ${J9P:-?}" >> $LIVE
    echo "$(ts) hmilat gestartet (${DUR}s, ${NOTE:--}), Zwischenstand in mods/log/hmilat-live.txt" >> $LOG
    sync 2>/dev/null
    t=0; aa=0
    while [ $t -lt $DUR ]; do
        # lsusb nur alle 5 s
        [ $((t % 5)) = 0 ] && { aa=0; aoa_active && aa=1; }
        if [ -n "$DEV" ]; then
            # cat auf das DVFS-Geraet mit Zeitlimit: liefert der Treiber nie EOF, haengt die
            # Messung sonst fuer immer (Verdacht nach 01.12.: keine hmilat.log auf der Karte)
            : > $W/dv.cur
            cat $DEV > $W/dv.cur 2>/dev/null &
            CP=$!
            sleep 1
            kill $CP 2>/dev/null
            awk 'NR<=24' $W/dv.cur | awk -v t=$t -v aa=$aa -F'=' '
                { k=$1; gsub(/[ \t-]/, "", k); v=$2; sub(/^[ \t]+/, "", v); sub(/[ \t]+$/, "", v) }
                k=="CoreTemp" { temp=v+0 }
                k=="PowerLevel" { lvl=v+0 }
                k=="FrequencyLevel" { split(v, a, " "); f=int(a[1]/1000000) }
                k=="Mode" { split(v, a, " "); mode=a[1] }
                k ~ /^CPU[0-9]+Load$/ { n=k; sub(/^CPU/, "", n); sub(/Load$/, "", n); ld[n+0]=v+0; nc=(n+1>nc?n+1:nc) }
                END { printf "t=%d f=%d lvl=%s mode=%s temp=%s aa=%d", t, f, lvl, mode, temp, aa
                      for (i=0; i<nc; i++) printf " cpu%d=%d", i, ld[i]; printf "\n" }' >> $W/samples
        else
            echo "t=$t f=? aa=$aa" >> $W/samples
            sleep 1
        fi
        # j9 (VW-HMI): Threads, die laufen (RUNNING) oder auf CPU warten (READY) = Rechenstau
        if [ -n "$J9P" ]; then
            pt -p $J9P | awk -v t=$t '$0 ~ /RUNNING/ {r++} $0 ~ /READY/ {q++; n=n (n?",":"") $3}
                END { printf "t=%d j9run=%d j9ready=%d %s\n", t, r, q, (q ? "wartend=" n : "") }' >> $W/j9
        fi
        # alle 10 s Zwischenstand auf die Karte
        if [ $((t % 10)) = 9 ]; then
            { awk 'END{print}' $W/samples; awk 'END{print}' $W/j9 2>/dev/null; } >> $LIVE 2>/dev/null; sync 2>/dev/null
        fi
        t=$((t+1))
    done

    [ -n "$HPID" ] && { sleep 2; kill $HPID 2>/dev/null; }
    snapshot "Ende" > $W/snap1 2>&1
    # Systemlog-Eintraege waehrend der Messung (HMI, Watchdog, Thermik, Speicher, Touch)
    sloginfo 2>/dev/null | awk -v s=${SL0:-0} 'NR>s' | awk 'tolower($0) ~ /j9|hmi|watchdog|priowd|thermal|dvfs|gc|heap|memory|gesture|touch|sysservices|overload|timeout/' | awk 'NR<=300' > $W/slog
    # eigenen Client beenden (er kann sich per procmgr_daemon abkoppeln, dann stimmt $! nicht)
    [ -n "$DPID" ] && kill $DPID 2>/dev/null
    for p in $(pids_of dvfs_client); do
        case "$DCB " in *" $p "*) ;; *) kill $p 2>/dev/null ;; esac
    done

    {
        echo "=================================================================="
        echo "hmilat $(ts)  Dauer ${DUR}s  Notiz: ${NOTE:--}"
        echo "Firmware-Werkzeuge: dvfs_client=${DVC:-fehlt} (Geraet ${DEV:-keins}) hogs=${HOGS:-fehlt}"
        [ -s $W/dvfs.err ] && { echo "dvfs_client-Ausgabe:"; awk 'NR<=5' $W/dvfs.err; }
        summary_of $W/samples $W/hogs $W/j9 $W/slog
        echo "---------- Rohdaten: Sekundenwerte ----------"
        cat $W/samples 2>/dev/null
        echo "---------- Rohdaten: j9-Threads je Sekunde ----------"
        cat $W/j9 2>/dev/null
        echo "---------- Systemlog waehrend der Messung (gefiltert) ----------"
        cat $W/slog 2>/dev/null
        cat $W/snap0 2>/dev/null
        cat $W/snap1 2>/dev/null
        echo "---------- Rohdaten: hogs (je Sekunde) ----------"
        cat $W/hogs 2>/dev/null
    } >> $LOG
    # Zusammenfassung separat fuer GEM/menu
    { echo "hmilat $(ts)  Dauer ${DUR}s  Notiz: ${NOTE:--}"; summary_of $W/samples $W/hogs $W/j9 $W/slog; } > $W/last.txt
    cp $W/last.txt $M/log/hmilat-last.txt 2>/dev/null
    echo "$(ts) fertig" >> $LIVE 2>/dev/null
    sync 2>/dev/null
    rm -f $W/run.pid
    cat $W/last.txt
}

# Zusammenfassung: Takt-Verteilung, Last, Temperatur, AA-Anteil, groesste CPU-Fresser
summary_of() {
    echo "---------- Zusammenfassung ----------"
    awk '
        { for (i=1; i<=NF; i++) { split($i, kv, "="); v[kv[1]]=kv[2] } n++
          fr[v["f"]]++; if (v["aa"]==1) aa++
          if (v["temp"]+0 > tmax) tmax=v["temp"]+0
          c0+=v["cpu0"]; c1+=v["cpu1"]; if (v["cpu0"]+0>m0) m0=v["cpu0"]+0; if (v["cpu1"]+0>m1) m1=v["cpu1"]+0
          md[v["mode"]]++ }
        END { if (!n) { print "keine Sekundenwerte"; exit }
              printf "Sekunden: %d, davon mit Android Auto verbunden: %d\n", n, aa
              printf "CPU-Takt (MHz: Sekunden):"; for (k in fr) printf " %s:%d", k, fr[k]; printf "\n"
              printf "DVFS-Modus:"; for (k in md) printf " %s:%d", k, md[k]; printf "\n"
              printf "Last Kern0 Mittel %d%% (max %d%%), Kern1 Mittel %d%% (max %d%%), Temperatur max %d\n", c0/n, m0, c1/n, m1, tmax }' "$1" 2>/dev/null
    # hogs: Spalte 4 = Anteil an der Gesamt-CPU (PIDS%), Mittel ueber alle Tabellen
    awk '
        $1 ~ /^[0-9]+$/ && $4 ~ /%$/ { p=$4; sub(/%/, "", p); s[$2]+=p; c[$2]++ }
        /PID[ \t]+NAME/ { tabs++ }
        END { if (!tabs) { print "hogs: keine Daten"; exit }
              printf "Groesste CPU-Fresser (Mittel ueber %d s, %% der Gesamt-CPU):\n", tabs
              # Top 10 ohne sort (gibt es auf dem Radio evtl. nicht)
              for (r=1; r<=10; r++) { b=""; bv=-1
                  for (k in s) if (!(k in done) && s[k] > bv) { bv=s[k]; b=k }
                  if (b == "") break; done[b]=1; printf "%6.1f %s\n", bv/tabs, b } }' "$2" 2>/dev/null
    [ -s "$3" ] && awk '{ for (i=1; i<=NF; i++) { split($i, kv, "="); v[kv[1]]=kv[2] } n++
            if (v["j9ready"]+0 > 0) st++; s+=v["j9ready"]; if (v["j9ready"]+0 > mx) mx=v["j9ready"]+0 }
        END { printf "VW-HMI (j9): in %d von %d s warteten Threads auf CPU (Mittel %.1f, max %d)\n", st, n, s/n, mx }' "$3"
    [ -s "$4" ] && echo "Systemlog: $(awk 'END{print NR}' "$4") passende Eintraege (HMI/Watchdog/Thermik/GC/Touch), siehe hmilat.log"
}

# Dauerbetrieb: Messblöcke hintereinander, bis mods/config/schalter/HMI_LAT fehlt oder die Karte weg ist.
# Log wird bei 2 MB nach hmilat.old.log rotiert.
do_loop() {
    B=${1:-60}
    while [ -n "$SD" ] && [ -f $XSW/HMI_LAT ]; do
        sz=$(ls -l $LOG 2>/dev/null | awk '{print $5}')
        [ "${sz:-0}" -gt 2097152 ] 2>/dev/null && mv -f $LOG $M/log/hmilat.old.log
        do_run $B dauer >/dev/null 2>&1 || break
        sleep 5
    done
}

case "${1:-run}" in
run) shift; do_run "$@" ;;
loop) shift; do_loop "$@" ;;
bg)  shift; ( do_run "$@" ) </dev/null >/dev/null 2>&1 &
     echo "Messung gestartet (${1:-60} s). Jetzt im Radiomenue tippen und wischen."
     echo "Ergebnis danach unter 'Touch-Messung: Ergebnis' bzw. mods/log/hmilat.log." ;;
summary) if [ -f $W/last.txt ]; then cat $W/last.txt
         elif [ -f $M/log/hmilat-last.txt ]; then cat $M/log/hmilat-last.txt
         else echo "Noch keine Messung."; fi
         [ -f $W/run.pid ] && kill -0 $(cat $W/run.pid) 2>/dev/null && echo "(Messung laeuft gerade)" ;;
*) echo "hmilat.sh run|bg [sekunden] [notiz] | summary"; exit 2 ;;
esac
