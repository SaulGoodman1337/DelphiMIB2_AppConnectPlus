#!/bin/sh
# Diagnose-Logger (Schalter mods/config/schalter/DIAG): schreibt ausfuehrlich und sofort auf die SD-Karte,
# damit nach einem Absturz mit Radio-Neustart alles da ist. Nur lesend, nur RAM + Karte.
#   ksh <Karte>/mods/bin/diaglog/diag.sh <Karte>     (startet boot.sh im Hintergrund)
# Dateien in <Karte>/mods/log/, pro Radiostart eine Nummer N (mods/log/bootcount):
#   ../sysinfo.log  einmal pro Start: pidin info (CPU/RAM), cpuinfo, asinfo, df, Blockgeraete (eMMC/Partitionen)
#   bN-start.txt  Start-Schnappschuss: Variante, Protokoll, Schalter, aa.cfg (RAM), Starter,
#                 pidin ar/info, Mounts, /tmp, sloginfo komplett
#   bN-mon.log    je Monitor-Zeile auch die MPU-Chiptemperatur (thermrd once, nur lesend)
#   bN-slog.log   neue sloginfo-Zeilen, alle 5 s (Zeitstempel davor)
#   bN-mon.log    alle 10 s: AA/CarPlay-PIDs, Thread-Zustaende von AA, FreeMem, AA-Speicher
#   bN-event.txt  bei jedem Wechsel der AA- oder CarPlay-PID (Start, Absturz, Neustart):
#                 pidin der alten/neuen PID, pidin ar, letzte 200 sloginfo-Zeilen, ls /tmp
# slog/mon sammeln sich im RAM (/ramdisk/sdmods/diag/*.buf) und gehen alle 30 s gesammelt auf die
# Karte (eine langsame Karte bremst sonst Ton und Bild, RC45-Befund). Vor jedem PID-Wechsel-Ereignis
# wird sofort geschrieben; Ereignisse und Start-Schnappschuss gehen weiterhin direkt mit "sync" raus.
# Bei einem Radio-Neustart fehlen also hoechstens die letzten 30 s slog/mon.
# Jede Datei hoechstens 4 MB, die Diagnose haelt hoechstens 30 Starts (aelteste werden ueberschrieben,
# es wird nichts geloescht ausser eigenen alten bN-Dateien auf der Karte).
# Pausen: mods/config/schalter/DIAG enthaelt optional "<sloginfo-sek> <monitor-sek>", Standard "5 10".
SD=${1:-}
[ -n "$SD" ] && [ -d "$SD/mods" ] || exit 1
M=$SD/mods; XCFG=$M/config; XSW=$M/config/schalter; XBIN=$M/bin
D=$M/log
RUN=/ramdisk/sdmods
MAXB=4194304
mkdir -p $D $RUN/diag 2>/dev/null || exit 1

ts() { date '+%Y-%m-%d %H:%M:%S' 2>/dev/null; }
fsize() { ls -l "$1" 2>/dev/null | awk '{print $5; exit}'; }
pids_of() { pidin ar 2>/dev/null | awk -v n="$1" '{ p=$2; sub(".*/", "", p); if (p == n) printf "%s ", $1 }'; }
roomy() { s=$(fsize "$1"); [ -z "$s" ] || [ "$s" -lt $MAXB ]; }
cut40() { awk -v n="${1:-40}" 'NR <= n'; }
FL=30   # Sekunden zwischen zwei Schreibvorgaengen slog/mon auf die Karte
flush() {   # RAM-Puffer slog/mon an die Kartendateien anhaengen, ein sync
    _w=""
    for k in slog mon; do
        f=$RUN/diag/$k.buf
        if [ -s $f ]; then roomy $B-$k.log && cat $f >> $B-$k.log; : > $f; _w=1; fi
    done
    [ -n "$_w" ] && sync 2>/dev/null
}

N=$(awk 'NR==1 { print $1 + 0 }' 2>/dev/null < $D/bootcount); N=$(( ${N:-0} + 1 ))
echo $N > $D/bootcount
B=$D/b$N
OLD=$((N - 30)); [ $OLD -gt 0 ] && for f in $D/b$OLD-*; do [ -f "$f" ] && rm -f "$f"; done
set -- $(awk 'NR==1 { print $1, $2 }' 2>/dev/null < $XSW/DIAG)
SL=${1:-5}; MO=${2:-10}
case "$SL" in [1-9]|[1-5][0-9]) ;; *) SL=5 ;; esac
case "$MO" in [1-9]|[1-9][0-9]) ;; *) MO=10 ;; esac
echo $$ > $RUN/diag/pid

# ---------- Start-Schnappschuss ----------
{
    echo "===== Diagnose Start b$N  $(ts)  (sloginfo alle ${SL}s, Monitor alle ${MO}s) ====="
    echo "--- Karte: $SD"
    echo "--- AA-Variante (RAM): $(cat $RUN/AndroidAuto.variant 2>/dev/null || echo '-')"
    echo "--- Schalter in mods/ (AA_RCn: hoechste Nummer gewinnt):"
    ls $XSW 2>/dev/null | awk '/^[A-Z][A-Z0-9_]*(\.done|\.failed)?$/' | awk '{ printf "%s ", $0 } END { print "" }'
    echo "--- AA_PROTO: $(cat $XSW/AA_PROTO 2>/dev/null || echo aus)  RAM-Protokoll: $(cat $RUN/proto 2>/dev/null || echo OEM)"
    echo "--- Starter: $(grep -o 'STARTER_VERSION=[0-9]*' /extbin/apps/bin/AndroidAuto 2>/dev/null | awk 'NR==1')  $(ls -l /extbin/apps/bin/AndroidAuto /extbin/apps/bin/AndroidAuto.oem 2>&1 | awk '{print $5, $NF}' | awk '{ printf "%s; ", $0 }')"
    echo "--- CarPlay: $(ls -l /extbin/apps/bin/CarPlay /extbin/apps/bin/CarPlay.oem 2>&1 | awk '{print $5, $NF}' | awk '{ printf "%s; ", $0 }')  geladen: $(cat $RUN/cp/variant 2>/dev/null || echo -)"
    echo "--- aa.cfg (RAM-Kopie, so liest sie AA):"; cat $RUN/aa.cfg 2>&1
    echo "--- lib im RAM: $(ls -l $RUN/lib 2>&1 | awk 'NR>1 { printf "%s %s; ", $5, $NF }')"
    echo "--- pidin info:"; pidin info 2>&1 | cut40 20
    echo "--- pidin ar:"; pidin ar 2>&1
    echo "--- Mounts / Platz:"; df -k 2>&1 | cut40 40
    echo "--- ls -l /tmp:"; ls -l /tmp 2>&1 | cut40 60
    echo "--- sloginfo komplett:"; sloginfo 2>&1
    echo "===== Ende Start-Schnappschuss $(ts) ====="
} > $B-start.txt 2>&1
sync 2>/dev/null

# ---------- Systemdaten (einmal pro Start, mods/log/sysinfo.log) ----------
{
    echo "===== sysinfo b$N $(ts) ====="
    echo "--- pidin info (CPU, RAM):"; pidin info 2>&1
    echo "--- pidin syspage=cpuinfo:"; pidin syspage=cpuinfo 2>&1 | cut40 30
    echo "--- pidin syspage=asinfo (Speicherbereiche):"; pidin syspage=asinfo 2>&1 | cut40 60
    echo "--- df -k (Partitionen, Groesse/frei):"; df -k 2>&1
    echo "--- Blockgeraete (/dev hd*, mmc*, emmc*, sd*, fs*):"; ls -l /dev 2>&1 | awk '$NF ~ /^(hd|mmc|emmc|sd|fs|sdc|nand|ifs)/'
    echo "--- Groessen der Blockgeraete (ls -lL, Bytes):"; for d in /dev/hd* /dev/emmc* /dev/mmc*; do [ -e "$d" ] && ls -lL "$d" 2>&1; done
    echo "--- mount (aktive Mounts):"; mount 2>&1 | cut40 60
    echo
} >> $M/log/sysinfo.log 2>&1
sync 2>/dev/null

# ---------- Ereignis bei PID-Wechsel ----------
event() {   # $1 Name, $2 alte PIDs, $3 neue PIDs
    roomy $B-event.txt || return 0
    {
        echo "===== $(ts) $1: PID [$2] -> [$3] ====="
        for p in $2 $3; do echo "--- pidin -p $p:"; pidin -p $p 2>&1 | cut40 60; done
        echo "--- pidin ar:"; pidin ar 2>&1
        echo "--- ls -l /tmp:"; ls -l /tmp 2>&1 | cut40 40
        echo "--- sloginfo (letzte 200 Zeilen):"; sloginfo 2>&1 | awk '{ l[NR % 200] = $0 } END { s = NR > 200 ? NR - 199 : 1; for (i = s; i <= NR; i++) print l[i % 200] }'
        echo
    } >> $B-event.txt 2>&1
    sync 2>/dev/null
}

# ---------- Schleife ----------
sloginfo 2>/dev/null > $RUN/diag/slog.old
LA=$(pids_of AndroidAuto); LC=$(pids_of CarPlay)
echo "$(ts) b$N gestartet, AA [$LA] CarPlay [$LC]" >> $B-mon.log; sync 2>/dev/null
: > $RUN/diag/slog.buf; : > $RUN/diag/mon.buf
T=0; FT=0
TR=$RUN/diag/thermrd; [ -x $TR ] || { cp $XBIN/therm/thermrd $TR 2>/dev/null && chmod 755 $TR; }
while [ -f $XSW/DIAG ]; do
    sleep $SL; T=$((T + SL)); FT=$((FT + SL))
    # sloginfo-Delta
    sloginfo 2>/dev/null > $RUN/diag/slog.new
    NEU=$(awk 'NR == FNR { s[$0] = 1; next } !($0 in s)' $RUN/diag/slog.old $RUN/diag/slog.new)
    mv -f $RUN/diag/slog.new $RUN/diag/slog.old
    if [ -n "$NEU" ] && roomy $B-slog.log; then
        { echo "--- $(ts)"; echo "$NEU"; } >> $RUN/diag/slog.buf
    fi
    # PID-Wechsel sofort festhalten
    P=$(pids_of AndroidAuto); C=$(pids_of CarPlay)
    [ "$P" != "$LA" ] && { flush; event AndroidAuto "$LA" "$P"; LA=$P; }
    [ "$C" != "$LC" ] && { flush; event CarPlay "$LC" "$C"; LC=$C; }
    # Monitor
    if [ $T -ge $MO ]; then
        T=0
        if roomy $B-mon.log; then
            ST=$(for p in $P; do pidin -p $p 2>/dev/null; done | awk 'NR > 1 && $2 ~ /^[0-9]+$/ { n++; s[$5]++ } END { o = n + 0 " thr"; for (k in s) o = o " " k "=" s[k]; print o }')
            AM=$(for p in $P; do pidin -p $p mem 2>/dev/null; done | awk '$1 ~ /^[0-9]+$/ && $2 ~ /^[0-9]+$/ { d = $7 } END { print d }')
            FR=$(pidin info 2>/dev/null | awk 'match($0, /FreeMem:[^ ]*/) { print substr($0, RSTART + 8, RLENGTH - 8); exit }')
            TP=""; [ -x $TR ] && TP=$($TR once 2>/dev/null | awk '{ for (i = 1; i <= NF; i++) if ($i ~ /^temp=/) print substr($i, 6) }')
            echo "$(ts) AA [$P] $ST data=$AM | CarPlay [$C] | FreeMem $FR | Chip ${TP:-?} C" >> $RUN/diag/mon.buf
        fi
    fi
    [ $FT -ge $FL ] && { FT=0; flush; }
done
flush
echo "$(ts) b$N beendet (mods/config/schalter/DIAG entfernt)" >> $B-mon.log; sync 2>/dev/null
