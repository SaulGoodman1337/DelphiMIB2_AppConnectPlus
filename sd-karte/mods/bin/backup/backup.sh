#!/bin/ksh
# Full-Backup des Radios auf die SD-Karte (AA-Mods-Menue, Seite "Backup").
#
#   ksh <Karte>/mods/bin/backup/backup.sh start fs0    nur Flash fs0 (QSPI-NOR: /dev/fs0 + /dev/fs0pN) + /ffs als tar
#   ksh <Karte>/mods/bin/backup/backup.sh start voll   fs0 wie oben + komplette eMMC (/dev/mmc0) + /persistence als tar
#   ksh <Karte>/mods/bin/backup/backup.sh status       Fortschritt bzw. Ergebnis
#   ksh <Karte>/mods/bin/backup/backup.sh verify       letztes Backup von der Karte zuruecklesen und pruefen
#   ksh <Karte>/mods/bin/backup/backup.sh list         Backups auf der Karte
#   ksh <Karte>/mods/bin/backup/backup.sh check        nur Quellen, Groessen und freien Platz anzeigen
#
# NUR LESEND: Quellen werden mit O_RDONLY gelesen (mibdump), es wird nichts
# gemountet, ausgehaengt, formatiert oder auf internen Speicher geschrieben.
# Geschrieben wird nur auf die Karte: <Karte>/backup/<datum>-<modus>/ und
# <Karte>/mods/log/backup.{log,status}. Keine AP-geschuetzte Datei wird
# beruehrt. Die Karte wird ueber den Ort dieses Skripts gefunden (kein /sdcN).
#
# Ergebnis je Abbild: <name>.000, .001 ... (je 1024 MiB, FAT32-tauglich),
# <name>.sha256 (je Teil), <name>.info (Groesse, SHA-256 des Gesamtabbilds).
# Dazu SHA256SUMS.txt (alles, fuer "sha256sum -c"), info.txt, ERGEBNIS.txt.
# Wiederherstellung und Pruefung am PC: LIESMICH-backup.txt.

case "$0" in */*) D=${0%/*} ;; *) D=. ;; esac
case "$D" in /*) ;; *) D=$(pwd)/$D ;; esac
M=${D%/bin/backup}; XCFG=$M/config; XSW=$M/config/schalter; XBIN=$M/bin                   # <Karte>/mods
SD=${M%/mods}                      # <Karte>
LOG=$M/log/backup.log
ST=$M/log/backup.status
LOCK=$M/log/backup.pid
PART_MIB=1024                      # Teilgroesse (FAT32: Datei < 4 GiB)
RESERVE_MIB=64                     # Luft auf der Karte
TOOL=$D/mibdump
DEV=${BACKUP_DEV:-/dev}              # nur fuer Host-Tests umlenkbar

log() { echo "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) [backup] $*" >> $LOG 2>/dev/null; }
say() { echo "$*"; log "$*"; }
setst() { echo "$*" > $ST.part 2>/dev/null && mv -f $ST.part $ST 2>/dev/null; }
lastlines() { awk -v n="$1" '{a[NR]=$0} END{for(i=NR-n+1;i<=NR;i++) if(i>0) print a[i]}' "$2" 2>/dev/null; }

card_ok() {
    [ -d "$M" ] && [ "$M" != "$D" ] && [ -n "$SD" ] || { echo "FEHLER: Karte nicht erkannt (Skript muss in <Karte>/mods/bin/backup liegen)"; return 1; }
    case "$SD" in /dev*|/ffs*|/extbin*|/persistence*|/proc*|/ifs*|/lng*|/media*|/etc*|/ramdisk*|/tmp*|"") echo "FEHLER: $SD ist keine SD-Karte"; return 1 ;; esac
    mkdir -p $M/log 2>/dev/null
    return 0
}

tool_ok() {
    [ -f "$TOOL" ] || { echo "FEHLER: mods/bin/backup/mibdump fehlt auf der Karte"; return 1; }
    if ! "$TOOL" size "$TOOL" >/dev/null 2>&1; then
        # FAT ohne Ausfuehrungsrecht: Kopie in die RAM-Disk (nur RAM, weg nach Neustart)
        mkdir -p /ramdisk/sdmods 2>/dev/null
        cp -f "$D/mibdump" /ramdisk/sdmods/mibdump 2>/dev/null && chmod 755 /ramdisk/sdmods/mibdump 2>/dev/null
        TOOL=/ramdisk/sdmods/mibdump
        "$TOOL" size "$TOOL" >/dev/null 2>&1 || { echo "FEHLER: mibdump laeuft nicht auf diesem Radio"; return 1; }
    fi
    return 0
}

running() {
    [ -f $LOCK ] || return 1
    p=$(cat $LOCK 2>/dev/null)
    [ -n "$p" ] && kill -0 $p 2>/dev/null
}

# (Radio-Shell: kein printf/head/tail/sed, nur echo und awk)
# Quellen je Modus: "<geraet> <name>"
sources() {
    for n in $(ls $DEV 2>/dev/null | awk '/^fs0(p[0-9]+)?$/'); do echo "$DEV/$n $n"; done
    [ "$1" = voll ] && [ -e $DEV/mmc0 ] && echo "$DEV/mmc0 mmc0"
}

# freier Platz auf der Karte in MiB (df und statvfs; der kleinere gueltige Wert)
free_mib() {
    a=$(df -k "$SD" 2>/dev/null | awk 'NR>1 && NF>=4 { v=$4 } END { if (v ~ /^[0-9]+$/) print int(v/1024) }')
    b=$("$TOOL" free "$SD" 2>/dev/null | awk '/^[0-9]+$/ { print int($1/1048576) }')
    echo "$a $b" | awk '{ m=""; for(i=1;i<=NF;i++) if ($i ~ /^[0-9]+$/ && $i > 0 && (m=="" || $i < m)) m=$i; print (m=="" ? -1 : m) }'
}

check() {  # check <modus>: Quellen + Platz, setzt NEED_MIB/FREE_MIB/SRCS
    SRCS=$(sources $1)
    [ -n "$SRCS" ] || { say "FEHLER: keine Quelle gefunden (/dev/fs0 fehlt?)"; return 1; }
    NEED_MIB=0
    echo "$SRCS" | while read dev name; do
        s=$("$TOOL" size $dev 2>/dev/null)
        echo "$dev ${s:-?}"
    done > $M/log/backup.sizes
    while read dev s; do
        say "Quelle $dev: $s Byte"
    done < $M/log/backup.sizes
    NEED_MIB=$(awk -v p=$PART_MIB '{ if ($2 ~ /^[0-9]+$/) t+=$2; else u=1 } END { print int(t/1048576)+1 }' $M/log/backup.sizes)
    # tar-Kopien: /ffs (wenige MiB), /persistence (Belegung laut df)
    T=16
    if [ "$1" = voll ]; then
        T=$(df -k /persistence 2>/dev/null | awk 'NR>1 && NF>=4 { v=$3 } END { if (v ~ /^[0-9]+$/) print int(v/1024)+16; else print 600 }')
    fi
    NEED_MIB=$((NEED_MIB + T + RESERVE_MIB))
    FREE_MIB=$(free_mib)
    say "Platzbedarf ca. $NEED_MIB MiB, frei auf der Karte: $FREE_MIB MiB"
    if [ "$FREE_MIB" -ge 0 ] 2>/dev/null && [ "$FREE_MIB" -lt "$NEED_MIB" ]; then
        say "FEHLER: zu wenig Platz auf der Karte ($FREE_MIB MiB frei, $NEED_MIB MiB noetig)"
        return 1
    fi
    [ "$FREE_MIB" -lt 0 ] 2>/dev/null && say "Warnung: freier Platz nicht ermittelbar, Backup bricht bei voller Karte mit Fehler ab"
    return 0
}

run() {  # run <modus>  (laeuft im Hintergrund)
    MODE=$1
    [ -f $LOCK ] || echo $$ > $LOCK    # "start" hat schon die PID des Hintergrundlaufs eingetragen
    STAMP=$(date '+%Y%m%d-%H%M%S' 2>/dev/null); [ -n "$STAMP" ] || STAMP=$$
    OUT=$SD/backup/$STAMP-$MODE
    log "===== Backup $MODE gestartet (Karte $SD) ====="
    setst "LAEUFT Vorbereitung ($MODE)"
    if ! check $MODE; then setst "FEHLER: $(lastlines 1 $LOG | awk '{ sub(/.*\[backup\] /, ""); print }')"; rm -f $LOCK; return 1; fi
    mkdir -p $OUT || { say "FEHLER: $OUT nicht anlegbar (Karte schreibgeschuetzt?)"; setst "FEHLER: Zielordner nicht anlegbar"; rm -f $LOCK; return 1; }
    : > $OUT/.mibbackup
    say "Ziel: backup/$STAMP-$MODE"

    {   echo "MIB2 Delphi Full-Backup ($MODE)"
        echo "datum=$(date 2>/dev/null)"
        echo "modus=$MODE"
        echo "teilgroesse_mib=$PART_MIB"
        echo "--- uname"; uname -a 2>/dev/null
        echo "--- quellen (Groesse in Byte)"; cat $M/log/backup.sizes
        echo "--- ls -l /dev/fs* /dev/mmc*"; ls -l /dev/fs* /dev/mmc* 2>&1
        echo "--- mount"; mount 2>&1
        echo "--- df -k"; df -k 2>&1
        echo "--- Entwicklungsgeraet"; ls /tmp/developer /tmp/production 2>&1
    } > $OUT/info.txt 2>&1

    NICE=""; [ -x /extbin/apps/usr/bin/nice ] && NICE="/extbin/apps/usr/bin/nice -n 5"
    RC=0; NAMES=""
    while read dev s; do
        name=${dev##*/}
        say "Lese $dev -> $name.000 ... ($s Byte)"
        $NICE "$TOOL" dump $dev $OUT $name $PART_MIB $ST >> $LOG 2>&1
        r=$?
        if [ $r -ne 0 ]; then say "FEHLER beim Lesen von $dev (rc=$r)"; RC=1; break; fi
        NAMES="$NAMES $name"
    done < $M/log/backup.sizes

    if [ $RC = 0 ]; then
        setst "LAEUFT Dateikopie /ffs"
        # Dateiweise Kopien (nur lesen); Aenderungen waehrend des Lesens sind nur eine Warnung
        (cd / && tar -cf $OUT/ffs.tar ffs) >> $LOG 2>&1 || log "Warnung: tar /ffs rc=$?"
        if [ $MODE = voll ]; then
            setst "LAEUFT Dateikopie /persistence"
            (cd / && tar -cf $OUT/persistence.tar persistence) >> $LOG 2>&1 || log "Warnung: tar /persistence rc=$?"
        fi
    fi

    # Pruefung: alle Teile von der Karte zuruecklesen
    if [ $RC = 0 ]; then
        for name in $NAMES; do
            setst "LAEUFT Pruefung $name (von der Karte zuruecklesen)"
            "$TOOL" verify $OUT $name >> $LOG 2>&1 || { say "FEHLER: Pruefung $name fehlgeschlagen (Karte defekt/voll?)"; RC=1; }
        done
    fi

    # Gesamtliste fuer sha256sum -c
    cat $OUT/*.sha256 > $OUT/SHA256SUMS.txt 2>/dev/null
    for f in ffs.tar persistence.tar; do
        [ -f $OUT/$f ] && (cd $OUT && "$TOOL" hash $f) >> $OUT/SHA256SUMS.txt 2>>$LOG
    done
    for f in $OUT/*.info; do echo "--- ${f##*/}"; cat $f; done >> $OUT/info.txt 2>/dev/null
    cp $D/LIESMICH-backup.txt $OUT/ 2>/dev/null
    rm -f $OUT/.mibbackup

    if [ $RC = 0 ]; then
        MB=$(awk '{ if ($2 ~ /^[0-9]+$/) t+=$2 } END { print int(t/1048576) }' $M/log/backup.sizes)
        R="FERTIG OK: backup/$STAMP-$MODE ($MB MiB Rohabbilder:$NAMES, alle Teile geprueft)"
    else
        R="FEHLER: Backup unvollstaendig in backup/$STAMP-$MODE, Details mods/log/backup.log"
    fi
    echo "$R" > $OUT/ERGEBNIS.txt
    sync 2>/dev/null
    say "$R"
    setst "$R"
    log "===== Backup $MODE beendet (rc=$RC) ====="
    rm -f $LOCK
    return $RC
}

do_verify() {
    L=$(ls -d $SD/backup/*-* 2>/dev/null | awk 'END{print}')
    [ -n "$L" ] || { say "Kein Backup auf der Karte"; return 1; }
    [ -f $LOCK ] || echo $$ > $LOCK
    log "===== Pruefung $L ====="
    RC=0
    for s in $L/*.sha256; do
        [ -f "$s" ] || continue
        n=${s##*/}; n=${n%.sha256}
        setst "LAEUFT Pruefung ${L##*/}/$n"
        "$TOOL" verify $L $n >> $LOG 2>&1 || RC=1
    done
    if [ $RC = 0 ]; then R="PRUEFUNG OK: ${L##*/} (alle Teile stimmen)"; else R="PRUEFUNG FEHLER: ${L##*/}, Details mods/log/backup.log"; fi
    say "$R"; setst "$R"; rm -f $LOCK
    return $RC
}

cmd=$1; shift
case "$cmd" in
start)
    card_ok || exit 1
    tool_ok || exit 1
    case "$1" in fs0|voll) ;; *) echo "Aufruf: backup.sh start fs0|voll"; exit 2 ;; esac
    if running; then echo "Backup laeuft bereits: $(cat $ST 2>/dev/null)"; exit 1; fi
    setst "LAEUFT Start ($1)"
    ( run $1 ) </dev/null >/dev/null 2>&1 &
    echo $! > $LOCK                    # $$ waere im Unterprozess die PID dieses Aufrufs
    echo "Backup ($1) gestartet. Dauer: fs0 ca. 1-2 min, voll je nach Karte 10-40 min."
    echo "Zuendung an lassen, Karte nicht ziehen. Fortschritt: 'Backup-Status anzeigen'."
    log "gestartet aus GEM/Shell: $1"
    exit 0 ;;
run)    card_ok && tool_ok || exit 1; run "$1"; exit $? ;;
verify)
    card_ok || exit 1; tool_ok || exit 1
    if running; then echo "Laeuft bereits: $(cat $ST 2>/dev/null)"; exit 1; fi
    ( do_verify ) </dev/null >/dev/null 2>&1 &
    echo $! > $LOCK
    echo "Pruefung des letzten Backups gestartet (liest alle Teile von der Karte). Ergebnis: 'Backup-Status anzeigen'."
    exit 0 ;;
status)
    card_ok || exit 1
    if running; then echo "Backup laeuft (PID $(cat $LOCK)):"; else echo "Kein Backup aktiv. Letzter Stand:"; fi
    echo "  $(cat $ST 2>/dev/null || echo 'noch kein Backup')"
    echo "Log (letzte Zeilen, mods/log/backup.log):"
    lastlines 12 $LOG | awk '{ print "  " $0 }'
    exit 0 ;;
list)
    card_ok || exit 1
    found=0
    for b in $SD/backup/*-*; do
        [ -d "$b" ] || continue; found=1
        echo "${b##*/}: $(cat $b/ERGEBNIS.txt 2>/dev/null || echo 'unvollstaendig/abgebrochen')"
    done
    [ $found = 1 ] || echo "Keine Backups auf der Karte (Ordner backup/)."
    exit 0 ;;
check)
    card_ok || exit 1; tool_ok || exit 1
    LOG=/dev/null
    for m in fs0 voll; do echo "== Modus $m"; check $m; done
    exit 0 ;;
*)
    echo "Aufruf: backup.sh start fs0|voll | status | verify | list | check"
    exit 2 ;;
esac
