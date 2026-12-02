#!/bin/sh
# btpers - Bluetooth-Kopplung (und WLAN-Passwoerter) sicher speichern + protokollieren
#
# Befund 01.12.2026: PhoneServer haelt Kopplungen/Link-Keys (PERS_SetTrustedDevices,
# BT_linkKeyRsp) und die WLAN-Netze in der AP-Persistenz. Der PersistenceManager
# haelt diese Datenbank im RAM und schreibt sie erst beim ordentlichen Herunterfahren
# auf den eMMC (OEM-Werkzeug /extbin/apps/bin/PersShell -f = "force write down of AP
# persistence DB to eMMC"). Startet das Radio ohne ordentliches Herunterfahren neu
# (Absturz, Reset per Taste, Strom weg), ist eine neue Kopplung verloren: beim
# naechsten Start (z. B. ohne Karte) kennt das Radio nur den alten Key ->
# "neuen Key bestaetigen" bzw. "Unable to connect". Gleiches Muster wie #50.
#
# Dieses Skript ruft nur das OEM-Werkzeug auf (gleicher Schreibvorgang wie beim
# Ausschalten). Keine Datei wird von hier aus veraendert, nichts im AP-Schutz.
#
#   ksh <Karte>/mods/bin/btpers/btpers.sh --boot   aus boot.sh (Schalter mods/config/schalter/BT_PERSIST)
#   ksh <Karte>/mods/bin/btpers/btpers.sh flush    jetzt speichern
#   ksh <Karte>/mods/bin/btpers/btpers.sh status   Persistenz-Dateien und Zeiten
#
# Log: <Karte>/mods/log/btpers.log
# Schnappschuss: <Karte>/mods/log/pers-boot.* = Persistenz-Dateien so, wie sie beim
# Start auf dem eMMC lagen (= Stand nach dem VORHERIGEN Lauf, mit oder ohne Karte),
# pers-boot-old.* = einen Start davor. Damit sieht man, ob ein Vanilla-Start die
# Kopplung geaendert hat. pers-flush.* = Stand nach dem ersten Speichern.

case "$0" in */*) D=${0%/*} ;; *) D=. ;; esac
case "$D" in /*) ;; *) D=$(pwd)/$D ;; esac
M=${D%/bin/btpers}; XCFG=$M/config; XSW=$M/config/schalter; XBIN=$M/bin
L=$M/log
LOG=$L/btpers.log
PS=/extbin/apps/bin/PersShell
P=/persistence
RUN=/ramdisk/sdmods/btpers
EVERY=600        # Sekunden zwischen regelmaessigen Speicherungen
MAXSNAP=33554432 # groessere Dateien nicht auf die Karte kopieren

log() { echo "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) [btpers] $*" >> $LOG; }

ps_running() {
    pidin ar 2>/dev/null | awk '{p=$2; sub(".*/","",p); if (p=="PhoneServer") f=1} END{exit f?0:1}'
}
aa_pid() {
    pidin ar 2>/dev/null | awk '{p=$2; sub(".*/","",p); if (p=="AndroidAuto") printf "%s ", $1}'
}
# Persistenz-Dateien der obersten Ebene (Name Groesse), nur regulaere Dateien
pfiles() { ls -l $P 2>/dev/null | awk '$1 ~ /^-/ { print $NF, $5 }'; }

listing() { ls -l $P 2>&1 | awk '{ print "  " $0 }'; }

snap() {  # snap <praefix>
    pfiles > $RUN/pf.lst 2>/dev/null
    while read n s; do
        [ -n "$n" ] || continue
        if [ "$s" -le $MAXSNAP ] 2>/dev/null; then
            cp -f $P/$n $L/$1.$n 2>/dev/null && log "Schnappschuss $1.$n ($s Bytes)"
        else
            log "Schnappschuss $n uebersprungen ($s Bytes)"
        fi
    done < $RUN/pf.lst
}

# cksum gibt es auf dem Radio nicht: Name + Groesse + Zeitstempel aus ls -l (Uhr laeuft ab Start)
sums() { ls -l $P 2>/dev/null | awk '$1 ~ /^-/ { print $NF, $5, $6, $7, $8 }'; }

# Arbeitskopie des PersistenceManager (RAM) und Sicherung auf der zweiten Partition
RAMDB=/ramdisk/pers_db.sql
BKUP=/media/persistence_bkup
ramcopy() {  # ramcopy <name>: RAM-DB auf die Karte (ungepackt, sqlite)
    [ -f $RAMDB ] || { log "RAM-DB $RAMDB fehlt"; return 1; }
    cp -f $RAMDB $L/$1 2>/dev/null && log "RAM-DB nach $1: $(ls -l $RAMDB 2>/dev/null | awk '{print $5 " Bytes, " $6 " " $7 " " $8}')"
}
slogpers() {  # PersistenceManager-Meldungen aus sloginfo (falls er dorthin schreibt)
    sloginfo 2>/dev/null | grep -i -E "persist|writedown|bkup|pers_db|power cycle" | awk '{ l[NR % 30] = $0 } END { for (i = NR - 29; i <= NR; i++) if (i > 0) print "  slog: " l[i % 30] }' >> $LOG
}

flush() {  # flush <anlass>
    [ -x $PS ] || { log "FEHLER $PS fehlt"; return 1; }
    sums > $RUN/before 2>/dev/null
    out=$($PS -f 2>&1); rc=$?
    # rc=255 ist bei PersShell normal (meldet nur EV_PERSISTENCE_DO_FORCE_WRITEDOWN).
    # Der PersistenceManager schreibt nur, wenn sich seit dem letzten Schreiben etwas
    # geaendert hat; "keine Datei neu" heisst dann: es war nichts zu speichern.
    i=0; ch=""
    while [ $i -lt 15 ] && [ -z "$ch" ]; do
        sleep 1; i=$((i+1))
        sums > $RUN/after 2>/dev/null
        ch=$(awk 'NR==FNR { a[$1]=$0; next } a[$1] != $0 { printf "%s ", $1 }' $RUN/before $RUN/after)
    done
    log "PersShell -f ($1): ${ch:+neu geschrieben nach ${i}s: $ch}${ch:-keine Datei neu (nichts Ungespeichertes)}"
    awk '$1 == "pers_db.sql.gz" { print "  AP-DB jetzt: " $2 " Bytes, " $3 " " $4 " " $5 }' < $RUN/after >> $LOG
    ramcopy pers-ram.sql
    [ -n "$out" ] && echo "$out" | awk 'NR <= 5 { print "  PersShell: " $0 }' >> $LOG
    return 0
}

mkdir -p $L $RUN 2>/dev/null

case "$1" in
    flush)  flush manuell; echo "gespeichert, siehe mods/log/btpers.log" ;;
    status) listing; [ -f $LOG ] && awk '{ l[NR % 15] = $0 } END { for (i = NR - 14; i <= NR; i++) if (i > 0) print l[i % 15] }' < $LOG ;;
    --boot)
        log "Start: Persistenz beim Radiostart (Stand des vorherigen Laufs):"
        listing >> $LOG
        # alten Schnappschuss eine Stufe weiter schieben, dann neuen ziehen (vor jedem Speichern)
        for f in $L/pers-boot.*; do [ -f "$f" ] && mv -f "$f" "$L/pers-boot-old.${f#$L/pers-boot.}"; done
        snap pers-boot
        log "Sicherung $BKUP:"; ls -l $BKUP 2>&1 | awk '{ print "  " $0 }' >> $LOG
        for f in $BKUP/bkup_pers_db.sql.gz $BKUP/bkup_vip_sys_db.sql.gz; do
            [ -f $f ] && cp -f $f $L/pers-bkup.${f##*/} 2>/dev/null && log "Schnappschuss pers-bkup.${f##*/} ($(ls -l $f | awk '{print $5 " Bytes, " $6 " " $7 " " $8}'))"
        done
        log "RAM-DB beim Start: $(ls -l $RAMDB 2>&1)"
        slogpers
        i=0; while [ $i -lt 300 ] && ! ps_running; do sleep 2; i=$((i+2)); done
        # BT-Start und erste Kopplung abwarten, dann einmal speichern
        sleep 180
        flush "3 min nach Start"
        for f in $L/pers-flush.*; do [ -f "$f" ] && rm -f "$f"; done
        snap pers-flush
        ramcopy pers-ram-first.sql
        slogpers
        LA=$(aa_pid); BS=$( { ls -l $L/bt.log 2>/dev/null || echo x x x x 0; } | awk '{print $5}')
        T=0; DUE=0
        while :; do
            sleep 30; T=$((T+30))
            A=$(aa_pid)
            S=$( { ls -l $L/bt.log 2>/dev/null || echo x x x x 0; } | awk '{print $5}')
            # AA-Sitzung beginnt/endet oder AA-Kopplungsdialog (RC29 bt.log waechst): in 60 s speichern
            if [ "$A" != "$LA" ]; then LA=$A; [ $DUE = 0 ] && DUE=$((T+60)); fi
            if [ "$S" != "$BS" ]; then BS=$S; [ $DUE = 0 ] && DUE=$((T+60)); fi
            if [ $DUE != 0 ] && [ $T -ge $DUE ]; then DUE=0; flush "AA/BT-Ereignis"; T=0; continue; fi
            [ $T -ge $EVERY ] && { flush "regelmaessig"; T=0; DUE=0; }
        done
        ;;
    *) echo "btpers.sh --boot|flush|status" ;;
esac
