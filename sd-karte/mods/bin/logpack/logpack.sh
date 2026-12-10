#!/bin/ksh
# Logs des Radios fuer die AppConnect+ App in EIN komprimiertes Archiv packen.
#
#   ksh <Karte>/mods/bin/logpack/logpack.sh watch          Auftraege der App abarbeiten (aus boot.sh)
#   ksh <Karte>/mods/bin/logpack/logpack.sh pack [cores] [privat]   einmal packen (Test von Hand)
#
# Warum: Die App hat mods/log bisher Datei fuer Datei unkomprimiert ueber den Tunnel
# geholt (137 Dateien, jitter.log allein 15 MB). Text-Logs schrumpfen mit Deflate auf
# ein Zehntel und weniger. Das Radio hat GNU tar (/ffs/sbin/tar) und gzip (/ifs2) schon
# an Bord (full-backup.md), gzip ist dasselbe Deflate wie in ZIP. Deshalb kein eigenes
# Binary: tar | gzip, die App packt das tar.gz auf dem Handy in die Export-ZIP um.
#
# App-Schnittstelle (Dateiprotokoll, ram/ = /ramdisk/sdmods/):
#   Auftrag ram/aaapp/logpack.req   "pack <id> [cores] [privat]": cores = Core-Dumps mit,
#                                   privat = btdts/ (SCO-Traces) und pers-* (Persistenz-DBs mit
#                                   BT-Kopplungsdaten) mit; beides standardmaessig AUS (Groesse, Datenschutz)
#                                   "clean" (Archiv auf der Karte loeschen)
#   Zustand ram/aaapp/logpack.state lauf=ja|nein, id=, status=bereit|packe|ok|fehler,
#                                   datei=mods/export/mib2-logs.tar.gz <Byte>, roh=<Byte>,
#                                   sek=<Dauer>, tarrc=<rc>, fehler=<Text>, v=1
#   Archiv  mods/export/mib2-logs.tar.gz (Eintraege log/..., immer derselbe Name)
# Fehlt die Zustandsdatei (aelteres SD-Paket), holt die App die Dateien wie bisher einzeln.
#
# Nur lesend auf dem Radio. Geschrieben wird nur auf die Karte (mods/export/, mods/log/logpack.log)
# und in die RAM-Disk (/ramdisk/sdmods/aaapp/logpack.*). Keine AP-geschuetzte Datei.
# Radio-Shell: kein printf/head/tail/sed, nur echo und awk (awk liest ueber '< datei').

case "$0" in */*) D=${0%/*} ;; *) D=. ;; esac
case "$D" in /*) ;; *) D=$(pwd)/$D ;; esac
M=${D%/bin/logpack}                    # <Karte>/mods
SD=${M%/mods}                          # <Karte>
AAR=${LOGPACK_RAM:-/ramdisk/sdmods/aaapp}
OUTD=$M/export
OUT=$OUTD/mib2-logs.tar.gz
REL=mods/export/mib2-logs.tar.gz
LOG=$M/log/logpack.log
POLL=${LOGPACK_POLL:-2}

log() { echo "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) [logpack] $*" >> $LOG 2>/dev/null; }
fsize() { ls -l "$1" 2>/dev/null | awk '{print $5; exit}'; }

card_ok() {
    [ -d "$M/log" ] && [ "$M" != "$D" ] && [ -n "$SD" ] || { echo "FEHLER: Karte nicht erkannt (Skript muss in <Karte>/mods/bin/logpack liegen)"; return 1; }
    case "$SD" in /dev*|/ffs*|/extbin*|/persistence*|/proc*|/ifs*|/lng*|/media*|/etc*|/ramdisk*|"") echo "FEHLER: $SD ist keine SD-Karte"; return 1 ;; esac
    return 0
}

# Programm suchen: zuerst Vorgabe (Host-Test), dann die bekannten Orte der Firmware
pick() {  # pick <name> <vorgabe>
    for t in $2 /ffs/sbin/$1 /proc/boot/$1 /ifs2/$1 /extbin/apps/bin/$1 /bin/$1 /usr/bin/$1 /sbin/$1; do
        [ -n "$t" ] && [ -x "$t" ] && { echo "$t"; return 0; }
    done
    return 1
}

# Zustand atomar schreiben (Teildatei + mv), damit die App nie eine halbe Datei liest
state() {
    mkdir -p $AAR 2>/dev/null
    { echo "v=1"; for l in "$@"; do echo "$l"; done; } > $AAR/logpack.state.part 2>/dev/null &&
        mv -f $AAR/logpack.state.part $AAR/logpack.state 2>/dev/null
}

pack() {  # pack <id> <cores 0|1> <privat 0|1>
    id=$1; cores=$2; priv=$3
    TAR=$(pick tar "$LOGPACK_TAR"); GZ=$(pick gzip "$LOGPACK_GZIP")
    if [ -z "$TAR" ] || [ -z "$GZ" ]; then
        state "lauf=nein" "id=$id" "status=fehler" "fehler=tar oder gzip fehlt (tar=${TAR:-?} gzip=${GZ:-?})"
        log "FEHLER: tar=${TAR:-fehlt} gzip=${GZ:-fehlt}"; return 1
    fi
    state "lauf=ja" "id=$id" "status=packe"
    mkdir -p $OUTD 2>/dev/null
    rm -f $OUT $OUT.part $AAR/logpack.err $AAR/logpack.rc
    # Niedrige Prioritaet, damit AA-Video und HMI nicht ruckeln (nice ist auf dem Radio vorhanden)
    NI=""; nice -n 10 true 2>/dev/null && NI="nice -n 10"
    t0=$SECONDS
    # Core-Dumps (core, *.core) nur auf Wunsch: sie sind gross und schlecht komprimierbar.
    # gzip -6: Standardstufe, auf dem A15 schnell genug; die Karte ist der Engpass, nicht die CPU.
    # btdts/ und pers-*: 10.12. zusammen 55 % des Exports (8,7 + 3,2 MB), private BT-Daten -> nur auf Wunsch.
    set -f
    EX=""
    [ "$cores" = 1 ] || EX="--exclude=core --exclude=*.core"
    [ "$priv" = 1 ] || EX="$EX --exclude=btdts --exclude=pers-*"
    ( cd $M && $NI $TAR -cf - $EX log 2>$AAR/logpack.err; echo $? > $AAR/logpack.rc ) | $NI $GZ -6 -c > $OUT.part
    gzrc=$?
    set +f
    trc=$(awk 'NR==1' < $AAR/logpack.rc 2>/dev/null)
    sek=$((SECONDS - t0))
    # GNU tar: rc 1 = "Datei hat sich beim Lesen geaendert" (laufende Logs), Archiv ist trotzdem gueltig
    # Kein "gzip -t" hier: ob das alte gzip der Firmware -t kann, ist ungeprueft. Die App prueft
    # CRC32 und Laenge aus dem gzip-Trailer ohnehin beim Entpacken (GZIPInputStream).
    if [ $gzrc != 0 ] || [ -z "$trc" ] || [ "$trc" -gt 1 ] 2>/dev/null || [ "$(fsize $OUT.part)" -lt 20 ] 2>/dev/null; then
        err=$(awk 'NR<=3 { printf "%s%s", (NR > 1 ? " | " : ""), $0 }' < $AAR/logpack.err 2>/dev/null)
        rm -f $OUT.part
        state "lauf=nein" "id=$id" "status=fehler" "tarrc=$trc" "sek=$sek" "fehler=tar rc=$trc gzip rc=$gzrc $err"
        log "FEHLER id=$id tar rc=$trc gzip rc=$gzrc $err"
        return 1
    fi
    mv -f $OUT.part $OUT
    z=$(fsize $OUT)
    # Unkomprimierte Groesse aus dem gzip-Trailer (gzip -l, Zeile 2, Spalte 2)
    roh=$($GZ -l $OUT 2>/dev/null | awk 'NR==2 { print $2 }')
    state "lauf=nein" "id=$id" "status=ok" "datei=$REL $z" "roh=${roh:-0}" "sek=$sek" "tarrc=$trc"
    log "ok id=$id cores=$cores privat=$priv $z Byte (roh ${roh:-?}) in $sek s, tar rc=$trc"
    return 0
}

cmd=$1; [ $# -gt 0 ] && shift
case "$cmd" in
watch)
    card_ok || exit 1
    mkdir -p $AAR 2>/dev/null
    echo $$ > $M/log/logpack.watch.pid
    rm -f $OUT.part $AAR/logpack.req
    state "lauf=nein" "status=bereit"
    log "Waechter gestartet (PID $$, Auftrag $AAR/logpack.req)"
    while :; do
        if [ -f $AAR/logpack.req ]; then
            REQ=$(awk 'NR==1' < $AAR/logpack.req 2>/dev/null); rm -f $AAR/logpack.req
            log "Auftrag der App: $REQ"
            set -- $REQ
            case "$1" in
            pack)  c=0; p=0
                   for a in $3 $4; do [ "$a" = cores ] && c=1; [ "$a" = privat ] && p=1; done
                   pack "${2:-0}" $c $p ;;
            clean) rm -f $OUT $OUT.part; state "lauf=nein" "status=bereit" ;;
            esac
        fi
        sleep $POLL
    done ;;
pack)
    card_ok || exit 1
    c=0; p=0
    for a in $1 $2; do [ "$a" = cores ] && c=1; [ "$a" = privat ] && p=1; done
    pack hand $c $p && echo "ok: $REL ($(fsize $OUT) Byte)" || { echo "FEHLER, siehe mods/log/logpack.log"; exit 1; }
    exit 0 ;;
*)
    echo "Aufruf: logpack.sh watch | pack [cores] [privat]"
    exit 2 ;;
esac
