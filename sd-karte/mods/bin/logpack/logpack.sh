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
#                                   datei=<pfad> <Byte> (ram/aaapp/mib2-logs.tar.gz oder
#                                   mods/export/mib2-logs.tar.gz), ort=ramdisk|karte, roh=<Byte>,
#                                   sek=<Dauer>, tarrc=<rc>, fehler=<Text>, v=1
#   Archiv  /ramdisk/sdmods/aaapp/mib2-logs.tar.gz, wenn sicher Platz ist, sonst mods/export/ (Eintraege log/...)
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
    rm -f $OUT $OUT.part $AAR/mib2-logs.tar.gz $AAR/mib2-logs.tar.gz.part $AAR/logpack.err $AAR/logpack.rc
    # Prioritaet: absolut statt relativ. Gemessen (pidin, Logs 02.12./09.12.): AndroidAuto-Threads laufen
    # auf 10r..22r, HMI-Warteschlangen auf 6..8 (touch-latency-aa.md), rvcdyn auf 9. "nice -n 10" waere nur
    # relativ zum Aufrufer (boot.sh erbt 15 von "on -p 15 ksh /ffs/etc/rc") und laege mit 5 knapp unter der
    # HMI. "on -p 2" setzt tar und gzip fest auf 2: sie bekommen nur Rechenzeit, die AA, Audio, Video und
    # HMI uebrig lassen (2 x A15). "on" ist auf dem Radio vorhanden (rvcdyn.sh startet mit on -p 9).
    PRIO=""
    if on -p 2 true 2>/dev/null; then PRIO="on -p 2"
    elif nice -n 19 true 2>/dev/null; then PRIO="nice -n 19"; fi
    # Ziel: RAM-Disk statt Karte, wenn sicher genug Platz ist (Karte: bis 875 ms je Schreibvorgang, und
    # die Logger schreiben dort gleichzeitig). /ramdisk hat 32 MB (devf-ram -s0,32m), davon ~28 MB frei,
    # aber AA-Kopie, aaapp und Logpuffer liegen auch dort -> 8 MB Reserve. Grenze fuer das Archiv:
    # geschaetzte Groesse = Rohgroesse / 3 (Text-Logs schrumpfen 8-11x), Core-Dumps immer auf die Karte.
    raw=$(ls -lR $M/log 2>/dev/null | awk -v p="$priv" '
        /^\// || /:$/ { skip = (p != 1 && ($0 ~ /\/btdts/)) ; next }
        NF >= 9 && $1 ~ /^-/ { n = $NF; if (skip) next
            if (p != 1 && n ~ /^pers-/) next
            if (n == "core" || n ~ /\.core$/) next
            s += $5 }
        END { printf "%d", s / 1024 }')
    free=$(df -k ${LOGPACK_RAMFS:-/ramdisk} 2>/dev/null | awk 'END { print $4 }')
    DST=$OUT; DREL=$REL; WHERE=karte
    if [ "$cores" != 1 ] && [ -n "$raw" ] && [ -n "$free" ] && [ $((raw / 3 + 8192)) -lt "$free" ] 2>/dev/null; then
        DST=$AAR/mib2-logs.tar.gz; DREL=ram/aaapp/mib2-logs.tar.gz; WHERE=ramdisk
    else
        mkdir -p $OUTD 2>/dev/null
    fi
    t0=$SECONDS
    # Core-Dumps (core, *.core) nur auf Wunsch: sie sind gross und schlecht komprimierbar.
    # gzip -6 statt -1: bei Prio 2 stoert die CPU-Zeit nicht, der Engpass ist der Tunnel zum Handy, und -6
    # macht Text-Logs ~25 % kleiner als -1.
    # btdts/ und pers-*: 10.12. zusammen 55 % des Exports (8,7 + 3,2 MB), private BT-Daten -> nur auf Wunsch.
    # Dateiliste selbst bauen statt tar das Verzeichnis durchlaufen zu lassen (Befund 11.12., SD-77):
    # /ffs/sbin/tar brach mit "log/...: Cannot stat: Filename too long" und rc=2 ab. readdir von fs-dos
    # liefert in mods/log offenbar einen Eintrag "..." (vermutlich ein FAT-Eintrag, den QNX nicht als
    # Namen darstellen kann; welcher, ist offen), den stat mit ENAMETOOLONG ablehnt. Die
    # ksh-Muster log/* ueberspringen Namen mit fuehrendem Punkt, und alles ausser [A-Za-z0-9._-] wird
    # ausgelassen. tar bekommt die Liste per -T; ausgelassene Namen stehen als warnung= im Zustand.
    rm -f $AAR/logpack.list
    n=0; skip=""
    ( cd $M && for f in log/* log/*/* log/*/*/*; do
        [ -f "$f" ] || continue
        b=${f##*/}
        case "$f" in *[!A-Za-z0-9._/-]*) echo "skip $f" >&2; continue ;; esac
        if [ "$cores" != 1 ]; then case "$b" in core|*.core) continue ;; esac; fi
        if [ "$priv" != 1 ]; then case "$f" in log/btdts/*|log/pers-*|log/*/pers-*) continue ;; esac; fi
        echo "$f"
      done ) > $AAR/logpack.list 2> $AAR/logpack.skip
    n=$(awk 'END { print NR }' < $AAR/logpack.list)
    # Versteckte Eintraege (fuehrender Punkt) fuer die Diagnose festhalten, ohne sie zu packen
    dots=$(ls -a $M/log 2>/dev/null | awk '/^\./ && $0 != "." && $0 != ".." { printf "%s%s", (c++ ? "," : ""), $0 }')
    skip=$(awk '{ sub(/^skip /, ""); printf "%s%s", (NR > 1 ? "," : ""), $0 }' < $AAR/logpack.skip 2>/dev/null)
    [ -n "$dots" ] && skip="${skip:+$skip,}$dots"
    [ -n "$skip" ] && log "nicht gepackt (Name unbrauchbar oder versteckt): $skip"
    # --ignore-failed-read (GNU tar): eine unlesbare Datei ist nur Warnung, nicht Abbruch. Wird geprueft,
    # weil die Version auf dem Radio unbekannt ist.
    IGN=""
    $TAR --ignore-failed-read -cf - $D/logpack.sh >/dev/null 2>&1 && IGN=--ignore-failed-read
    set -f
    EX="$IGN -T $AAR/logpack.list"
    if [ $WHERE = ramdisk ]; then
        # Harte Grenze zusaetzlich zur Schaetzung: gzip darf hoechstens (frei - 8 MB) schreiben
        # (ulimit -f in 512-Byte-Bloecken); wird sie gerissen, bricht gzip ab und es geht auf die Karte.
        lim=$(( (free - 8192) * 2 ))
        ( cd $M && $PRIO $TAR -cf - $EX 2>$AAR/logpack.err; echo $? > $AAR/logpack.rc ) | ( ulimit -f $lim 2>/dev/null; $PRIO $GZ -6 -c > $DST.part )
        if [ $? != 0 ]; then
            log "RAM-Disk-Grenze gerissen oder gzip-Fehler, packe neu auf die Karte"
            rm -f $DST.part; DST=$OUT; DREL=$REL; WHERE=karte; mkdir -p $OUTD 2>/dev/null
        fi
    fi
    if [ $WHERE = karte ]; then
        ( cd $M && $PRIO $TAR -cf - $EX 2>$AAR/logpack.err; echo $? > $AAR/logpack.rc ) | $PRIO $GZ -6 -c > $DST.part
    fi
    gzrc=$?
    set +f
    trc=$(awk 'NR==1' < $AAR/logpack.rc 2>/dev/null)
    sek=$((SECONDS - t0))
    # GNU tar: rc 1 = "Datei hat sich beim Lesen geaendert" (laufende Logs: jitter.log, gps.log), das
    # Archiv ist trotzdem gueltig (tar packt die Laenge vom Zeitpunkt des stat). rc 2 = mindestens eine
    # Datei fehlte ("Error exit delayed"): tar laeuft dennoch bis zum Ende weiter und das Archiv ist
    # vollstaendig bis auf diese Datei. Deshalb gilt rc 2 als Erfolg mit Warnung, wenn gzip ok war und
    # das Archiv Daten enthaelt; nur rc >= 3 oder gzip-Fehler sind ein Fehler.
    # Kein "gzip -t" hier: ob das alte gzip der Firmware -t kann, ist ungeprueft. Die App prueft
    # CRC32 und Laenge aus dem gzip-Trailer ohnehin beim Entpacken (GZIPInputStream).
    if [ $gzrc != 0 ] || [ -z "$trc" ] || [ "$trc" -gt 2 ] 2>/dev/null || [ "$n" = 0 ] || [ "$(fsize $DST.part)" -lt 20 ] 2>/dev/null; then
        err=$(awk 'NR<=3 { printf "%s%s", (NR > 1 ? " | " : ""), $0 }' < $AAR/logpack.err 2>/dev/null)
        rm -f $DST.part
        state "lauf=nein" "id=$id" "status=fehler" "tarrc=$trc" "sek=$sek" "fehler=tar rc=$trc gzip rc=$gzrc $err"
        log "FEHLER id=$id tar rc=$trc gzip rc=$gzrc $err"
        return 1
    fi
    mv -f $DST.part $DST
    z=$(fsize $DST)
    # Unkomprimierte Groesse aus dem gzip-Trailer (gzip -l, Zeile 2, Spalte 2)
    roh=$($GZ -l $DST 2>/dev/null | awk 'NR==2 { print $2 }')
    warn=""
    [ "$trc" != 0 ] && warn=$(awk '/Cannot|changed|Error/ { printf "%s%s", (c++ ? " | " : ""), $0 }' < $AAR/logpack.err 2>/dev/null)
    [ -n "$skip" ] && warn="${warn:+$warn | }nicht gepackt: $skip"
    state "lauf=nein" "id=$id" "status=ok" "datei=$DREL $z" "ort=$WHERE" "roh=${roh:-0}" "sek=$sek" "tarrc=$trc" "dateien=$n" "warnung=$warn"
    log "ok id=$id cores=$cores privat=$priv ort=$WHERE prio=${PRIO:-erbt} $n Dateien $z Byte (roh ${roh:-?}) in $sek s, tar rc=$trc${warn:+ WARNUNG: $warn}"
    return 0
}

cmd=$1; [ $# -gt 0 ] && shift
case "$cmd" in
watch)
    card_ok || exit 1
    mkdir -p $AAR 2>/dev/null
    echo $$ > $M/log/logpack.watch.pid
    rm -f $OUT.part $AAR/logpack.req $AAR/mib2-logs.tar.gz $AAR/mib2-logs.tar.gz.part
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
            clean) rm -f $OUT $OUT.part $AAR/mib2-logs.tar.gz $AAR/mib2-logs.tar.gz.part; state "lauf=nein" "status=bereit" ;;
            esac
        fi
        sleep $POLL
    done ;;
pack)
    card_ok || exit 1
    c=0; p=0
    for a in $1 $2; do [ "$a" = cores ] && c=1; [ "$a" = privat ] && p=1; done
    pack hand $c $p && echo "ok: $(awk -F= '/^datei=/ { print $2 }' < $AAR/logpack.state)" || { echo "FEHLER, siehe mods/log/logpack.log"; exit 1; }
    exit 0 ;;
*)
    echo "Aufruf: logpack.sh watch | pack [cores] [privat]"
    exit 2 ;;
esac
