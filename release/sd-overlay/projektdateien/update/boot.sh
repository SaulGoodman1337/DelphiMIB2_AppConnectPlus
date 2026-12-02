#!/bin/sh
# MIB2 Delphi SD-Overlay (Testimage): RC7/RC6-AndroidAuto + Dropbear, nur fluechtig.
# Wird von ../delphi.sh beim Start aufgerufen. Manuell: ksh /sdc1/mods/boot.sh /sdc1
#
# Schalter (leere Dateien in mods/):
#   ENABLE_AA         AndroidAuto-Variante per Prefix-Link /proc/boot/AndroidAuto einblenden
#                     Standard: RC7-Pipeline (am Geraet bestaetigt 30.11.2026)
#   AA_RC8            Variante RC8-Config (liest mods/aa/aa.cfg: dpi, credits, fps, Kennung)
#   AA_RC6            Variante RC6-OEM-Identity statt RC7
#   AA_DEV_IDENTITY   Variante RC6-Dev-Bench (Google/Desktop Headunit) statt RC7
#                     (Vorrang bei mehreren Dateien: AA_RC8, AA_RC6, AA_DEV_IDENTITY)
#   AA_NO_RESTART     laufendes AndroidAuto NICHT neu starten (Overlay erst beim naechsten AA-Start)
#   ENABLE_SSH        Dropbear starten (WLAN sofort, USB-Ethernet sobald eine Adresse da ist)
#   HIDE_STATUS       OEM-Statusbilder (iv) sofort schliessen, 45 s lang jede Sekunde
#
# Rueckbau: Karte entnehmen und Radio neu starten. Niemals rm auf /proc/boot oder /extbin.

SD=${1:-/sdc1}
M=$SD/mods
# /tmp ist /dev/shmem: dort kann QNX keine Verzeichnisse anlegen ("Function not implemented").
# Deshalb liegt alles auf der RAM-Disk /ramdisk (rc wartet vor dem SD-Hook auf /ramdisk).
RUN=/ramdisk/sdmods
SSHRUN=/ramdisk/mib2ssh
AA_MIN=400000   # Mindestgroesse einer AndroidAuto-Variante (RC6/RC7 482967, RC8 487063)
RC=0

log() { echo "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) $*"; }

fsize() { { ls -lL "$1" 2>/dev/null || ls -l "$1" 2>/dev/null; } | awk '{print $5; exit}'; }

# PIDs eines Prozesses mit exakt diesem Programmnamen (AndroidAuto != AndroidAutoServices)
pids_of() {
    pidin ar 2>/dev/null | awk -v n="$1" '{ p=$2; sub(".*/", "", p); if (p == n) printf "%s ", $1 }'
}

# Log klein halten
if [ "$(fsize $M/log/boot.log)" -gt 262144 ] 2>/dev/null; then
    mv -f $M/log/boot.log $M/log/boot.old.log
fi

log "===== boot.sh start (SD=$SD) ====="
log "developer=$([ -f /tmp/developer ] && echo ja || echo nein) production=$([ -f /tmp/production ] && echo ja || echo nein) runmode=${SYSTEM_RUNMODE:-normal}"

if [ "$SYSTEM_RUNMODE" = "swdl" ]; then
    log "SWDL-Modus erkannt, nichts tun"
    exit 0
fi

mkdir -p $RUN || { log "FEHLER: $RUN nicht anlegbar"; exit 1; }

log "Prozesse vorher: AndroidAuto=[$(pids_of AndroidAuto)] AndroidAutoServices=[$(pids_of AndroidAutoServices)] CarPlay=[$(pids_of CarPlay)]"
log "/extbin/apps/bin/AndroidAuto: $(fsize /extbin/apps/bin/AndroidAuto) Bytes"

# ---------- AndroidAuto ----------
if [ -f $M/ENABLE_AA ]; then
    VAR=RC7-Pipeline
    if [ -f $M/AA_RC8 ]; then VAR=RC8-Config
    elif [ -f $M/AA_RC6 ]; then VAR=RC6-OEM-Identity
    elif [ -f $M/AA_DEV_IDENTITY ]; then VAR=RC6-Dev-Bench
    fi
    SRC=$M/aa/AndroidAuto.$VAR
    if [ -e /proc/boot/AndroidAuto ]; then
        log "AA: /proc/boot/AndroidAuto existiert bereits ($(ls -l /proc/boot/AndroidAuto 2>&1)), nichts geaendert"
    elif [ "$(fsize $SRC)" -lt $AA_MIN ] 2>/dev/null || [ -z "$(fsize $SRC)" ]; then
        log "AA: FEHLER $SRC fehlt oder hat falsche Groesse ($(fsize $SRC))"
        RC=1
    else
        WANT=$(fsize $SRC)
        cp "$SRC" $RUN/AndroidAuto && chmod 755 $RUN/AndroidAuto
        # RC8 liest aa.cfg beim Prozessstart; Kopie in den RAM, falls die SD spaeter fehlt
        if [ -f $M/aa/aa.cfg ]; then cp $M/aa/aa.cfg $RUN/aa.cfg && log "AA: aa.cfg nach $RUN kopiert"; fi
        if [ "$(fsize $RUN/AndroidAuto)" != "$WANT" ]; then
            log "AA: FEHLER beim Kopieren nach $RUN"
            RC=1
        elif ln -sP $RUN/AndroidAuto /proc/boot/AndroidAuto; then
            log "AA: Link gesetzt, Variante $VAR"
            log "AA: $(ls -l /proc/boot/AndroidAuto 2>&1)"
            log "AA: which AndroidAuto -> $(which AndroidAuto 2>&1)"
            OLD=$(pids_of AndroidAuto)
            if [ -n "$OLD" ] && [ -f $M/AA_NO_RESTART ]; then
                log "AA: AndroidAuto laeuft schon ($OLD), AA_NO_RESTART gesetzt: Overlay greift erst beim naechsten AA-Start"
            elif [ -n "$OLD" ]; then
                # Am Geraet geprueft (30.11.2026): procman startet AndroidAuto nach slay selbst neu
                # (neue PID, Argumente "-t -X15") und loest dabei den Namen ueber PATH auf.
                log "AA: AndroidAuto laeuft schon ($OLD), beende es, procman startet es mit der SD-Variante neu"
                slay AndroidAuto
                NEW=""; i=0
                while [ $i -lt 20 ]; do
                    sleep 1; i=$((i+1))
                    NEW=$(pids_of AndroidAuto)
                    [ -n "$NEW" ] && [ "$NEW" != "$OLD" ] && break
                done
                if [ -n "$NEW" ] && [ "$NEW" != "$OLD" ]; then
                    log "AA: neu gestartet nach ${i}s, PID $NEW"
                    for p in $NEW; do
                        log "AA: geladenes Programm: $(pidin -p $p mem 2>/dev/null | awk 'tolower($0) ~ /androidauto/ {print; exit}')"
                    done
                else
                    log "AA: FEHLER AndroidAuto nach 20 s nicht neu gestartet (vorher $OLD, jetzt [$NEW])"
                    RC=1
                fi
            fi
        else
            log "AA: FEHLER ln -sP fehlgeschlagen"
            RC=1
        fi
    fi
else
    log "AA: deaktiviert (mods/ENABLE_AA fehlt)"
fi

# ---------- Dropbear ----------
if [ -f $M/ENABLE_SSH ]; then
    if [ -f $SD/ssh/start-ssh.sh ]; then
        (
            MIB2SSH_RUN=$SSHRUN SSH_STACKS=wlan ksh $SD/ssh/start-ssh.sh
            # USB-Ethernet bekommt seine Adresse erst, wenn der Adapter steckt:
            # bis zu 10 Minuten alle 20 s erneut versuchen.
            i=0
            while [ $i -lt 30 ]; do
                if [ -f $SSHRUN/dropbear-eth.pid ] && kill -0 $(cat $SSHRUN/dropbear-eth.pid) 2>/dev/null; then
                    break
                fi
                MIB2SSH_RUN=$SSHRUN SSH_STACKS=eth ksh $SD/ssh/start-ssh.sh >$SSHRUN.eth-last.log 2>&1 && { cat $SSHRUN.eth-last.log; log "SSH: eth gestartet"; break; }
                [ $i -eq 0 ] && cat $SSHRUN.eth-last.log
                sleep 20
                i=$((i+1))
            done
        ) >>$M/log/ssh.log 2>&1 &
        log "SSH: Start im Hintergrund, Log mods/log/ssh.log und $SSHRUN/"
    else
        log "SSH: FEHLER $SD/ssh/start-ssh.sh fehlt"
        RC=1
    fi
else
    log "SSH: deaktiviert (mods/ENABLE_SSH fehlt)"
fi

# OEM-Statusbild: wird in ../delphi.sh unterdrueckt (HIDE_STATUS).

# Nachkontrolle nach 60 s: laeuft AA, und von wo?
( sleep 60; log "Nachkontrolle: AndroidAuto=[$(pids_of AndroidAuto)] CarPlay=[$(pids_of CarPlay)]"; pidin ar 2>/dev/null | grep -iE "androidauto|carplay|dropbear" ) >>$M/log/boot.log 2>&1 &

log "boot.sh Ende, rc=$RC"
exit $RC
