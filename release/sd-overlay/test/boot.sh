#!/bin/sh
# MIB2 Delphi SD-Overlay (Testimage): RC7/RC6-AndroidAuto + Dropbear, nur fluechtig.
# Wird von ../delphi.sh beim Start aufgerufen. Manuell: ksh /sdc1/mods/boot.sh /sdc1
#
# Schalter (leere Dateien in mods/):
#   ENABLE_AA         AndroidAuto-Variante per Prefix-Link /proc/boot/AndroidAuto einblenden
#                     Standard: RC7-Pipeline (am Geraet bestaetigt 30.11.2026)
#   DUMPER            Core-Dumps abgestuerzter Programme nach mods/log/core (dumper aus der Firmware, nur RAM)
#   INSTALL_HMI_EXT   einmalig die HMI-Erweiterung (AA-Titel/-Navi im Kombi) installieren, Neustart noetig
#   UNINSTALL_HMI_EXT HMI-Erweiterung entfernen (OEM-Dateien zurueck), Neustart noetig
#   RES_TEST          Display-Aufloesungstest "<modus> [haltezeit]", Start 90 s nach boot.sh (mods/restest)
#   AA_PROTO          AA-Protokoll 1.7 (Inhalt 7) oder 1.6 (Inhalt 6) per gepatchter libautoreceiver im RAM
#                     (nur mit Starter v7, /extbin/apps/lib bleibt unveraendert)
#   AA_RC19           Variante RC19-ZeroCopy (RC18 + copy=4)
#   AA_RC18           Variante RC18-Stream (RC17 + H.264-Strom im Profil)
#   AA_RC17           Variante RC17-Latency (RC16 + vsync/buffers/prio)
#   AA_RC16           Variante RC16-ARM (RC13 + copy=0..3, alles ARM, ersetzt RC14/RC15)
#   AA_RC13           Variante RC13-PhoneTrace (RC12 + vtable-Fix)
#   AA_RC12           Variante RC12-PhoneTrace (RC11 mit Fix fuer den Thread-Einsprung)
#   AA_RC11           Variante RC11-PhoneTrace (RC10 + Telefonstatus-Trace -> mods/log/phone.log)
#   AA_RCn            jede kuenftige Variante mods/aa/AndroidAuto.RCn-* (ohne Starter-Update)
#   AA_RC10           Variante RC10-NavTrace (RC9 + Navigations-Trace, navtrace=1 in aa.cfg -> mods/log/nav.log)
#   AA_RC9            Variante RC9-Profiler (wie RC8, plus profile=1 in aa.cfg -> mods/log/profile.log)
#   AA_RC8            Variante RC8-Config (liest mods/aa/aa.cfg: dpi, credits, fps, Kennung)
#   AA_RC6            Variante RC6-OEM-Identity statt RC7
#   AA_DEV_IDENTITY   Variante RC6-Dev-Bench (Google/Desktop Headunit) statt RC7
#                     (mehrere Schalter: die hoechste Nummer gewinnt; AA_DEV_IDENTITY nur ohne AA_RCn)
#   AA_NO_RESTART     laufendes AndroidAuto NICHT neu starten (Overlay erst beim naechsten AA-Start)
#   AA_FORCE_RESTART  laufendes AndroidAuto sofort neu starten, auch mit aktiver Telefonsitzung
#   INSTALL_STARTER   einmalig den Starter in /extbin installieren (prueft Voraussetzungen, siehe starter/)
#   ENABLE_CP         CarPlay mit den CP1-Dateien aus mods/cp starten (Einstellungen mods/cp/cp.cfg)
#   INSTALL_CP_STARTER  einmalig den CarPlay-Starter in /extbin installieren (mods/cp/install-cp.sh)
#   UNINSTALL_CP_STARTER  OEM-CarPlay zurueck an seinen Platz
#   ENABLE_SSH        Dropbear starten (WLAN sofort, USB-Ethernet sobald eine Adresse da ist)
#   INSTALL_MENU      einmalig das AA-Mods-Menue im GEM einrichten (Link in /extbin/apps/GEM und GEM_PROD, siehe menu/)
#   UNINSTALL_MENU    diesen Link wieder entfernen
#   HIDE_STATUS       OEM-Statusbilder (iv) sofort schliessen, 45 s lang jede Sekunde
#
# Rueckbau: Karte entnehmen und Radio neu starten. Niemals rm auf /proc/boot oder /extbin.

# Kartenwurzel: Argument von delphi.sh, sonst aus dem eigenen Pfad (kein fester Slot)
case "$0" in */mods/boot.sh) SD0=${0%/mods/boot.sh} ;; *) SD0=/sdc1 ;; esac
SD=${1:-$SD0}; SD=${SD%/}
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

# Android-Auto-Telefon im USB-Accessory-Modus? (Google AOA: Vendor 0x18d1, Product 0x2d00..0x2d05)
aoa_active() {
    lsusb 2>/dev/null | awk '$1=="Vendor"{v=tolower($3)} $1=="Product"{p=tolower($3); if (v=="0x18d1" && p ~ /^0x2d0[0-5]$/) f=1} END{exit f?0:1}'
}

# AndroidAuto beenden und auf den Neustart durch procman warten
aa_restart() {
    old=$1
    slay AndroidAuto
    new=""; n=0
    while [ $n -lt 20 ]; do
        sleep 1; n=$((n+1))
        new=$(pids_of AndroidAuto)
        [ -n "$new" ] && [ "$new" != "$old" ] && break
    done
    if [ -n "$new" ] && [ "$new" != "$old" ]; then
        log "AA: neu gestartet nach ${n}s, PID $new"
        for p in $new; do
            log "AA: geladenes Programm: $(pidin -p $p mem 2>/dev/null | awk 'tolower($0) ~ /androidauto/ {print; exit}')"
        done
    else
        log "AA: FEHLER AndroidAuto nach 20 s nicht neu gestartet (vorher $old, jetzt [$new])"
        RC=1
    fi
}

# AA neu starten, aber nie mitten in einer laufenden Telefonsitzung (schwarzes Bild):
# dann erst nach dem Trennen. $1 = alte PID(s), $2 = optionale Bildnamen jetzt/warten
aa_restart_safe() {
    OLD=$1
    if [ -f $M/AA_FORCE_RESTART ]; then
        aa_restart "$OLD"
    elif ! command -v lsusb >/dev/null 2>&1; then
        log "AA: lsusb fehlt, Sitzung nicht erkennbar: kein Neustart. Variante greift beim naechsten AA-Start (AA_FORCE_RESTART erzwingt)"
        [ -n "$2" ] && screen update_reboot 30
    elif ! aoa_active; then
        log "AA: AndroidAuto laeuft ($OLD), kein Telefon im AA-Modus: Neustart jetzt"
        [ -n "$3" ] && screen $3 8
        aa_restart "$OLD"
    else
        log "AA: AndroidAuto laeuft ($OLD) mit aktiver Telefonsitzung: Neustart erst nach dem Trennen"
        [ -n "$2" ] && screen $2 15
        (
            quiet=0
            while :; do
                sleep 3
                [ "$(pids_of AndroidAuto)" = "$OLD" ] || { log "AA-Watcher: AndroidAuto wurde inzwischen anderweitig neu gestartet, fertig"; break; }
                if aoa_active; then quiet=0; else quiet=$((quiet+1)); fi
                if [ $quiet -ge 2 ]; then
                    log "AA-Watcher: Telefon getrennt, starte AndroidAuto neu"
                    aa_restart "$OLD"
                    break
                fi
            done
        ) >>$M/log/boot.log 2>&1 &
    fi
}

# Hinweisbild ueber eine Kopie des echten iv (Name sdinfo, wird von HIDE_STATUS nicht beendet)
screen() {
    [ -f $M/starter/img/$1.png ] || return 0
    if [ ! -x $RUN/sdinfo ]; then
        src=/extbin/apps/bin/oem/iv; [ -f $src ] || src=/extbin/apps/bin/iv
        [ "$(fsize $src)" = 45527 ] || return 0
        cp $src $RUN/sdinfo 2>/dev/null && chmod 755 $RUN/sdinfo 2>/dev/null || return 0
    fi
    cp $M/starter/img/$1.png $RUN/sdinfo-$1.png 2>/dev/null || return 0
    slay -f -Q sdinfo >/dev/null 2>&1
    $RUN/sdinfo -bg=black -z=255 -size=-1,-1 -qat=$2 -file=$RUN/sdinfo-$1.png >/dev/null 2>&1 &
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
log "Netz (WLAN/BT-Stack /dev/d_ugzzf):"
SOCK=/dev/d_ugzzf ifconfig -a 2>&1

# ---------- AndroidAuto ----------
if [ -f $M/ENABLE_AA ]; then
    VAR=""
    # Hoechste Nummer gewinnt: Schalter mods/AA_RCn waehlt mods/aa/AndroidAuto.RCn-*
    # (AA_RC6 = RC6-OEM-Identity). Kuenftige Varianten brauchen kein Starter-Update.
    best=0
    for sw in $M/AA_RC*; do
        [ -f "$sw" ] || continue
        n=${sw##*/AA_RC}
        case "$n" in ""|*[!0-9]*) continue ;; esac
        [ "$n" -gt "$best" ] || continue
        if [ "$n" = 6 ] && [ -f $M/aa/AndroidAuto.RC6-OEM-Identity ]; then
            best=6; VAR=RC6-OEM-Identity; continue
        fi
        for f in $M/aa/AndroidAuto.RC$n-*; do
            [ -f "$f" ] && { best=$n; VAR=${f##*/AndroidAuto.}; break; }
        done
    done
    [ -z "$VAR" ] && [ -f $M/AA_DEV_IDENTITY ] && VAR=RC6-Dev-Bench
    [ -n "$VAR" ] || VAR=RC7-Pipeline
    SRC=$M/aa/AndroidAuto.$VAR
    if [ -f /extbin/apps/bin/AndroidAuto.oem ] && [ ! -f $RUN/AndroidAuto.variant ]; then
        log "AA: Starter installiert, hat aber keine SD-Variante geladen (Karte beim AA-Start noch nicht da?). Weiter mit Link/Neustart."
    fi
    if [ -f /extbin/apps/bin/AndroidAuto.oem ] && [ -f $RUN/AndroidAuto.variant ]; then
        # Einmaliger Starter installiert: er hat AA schon beim ersten Start von der SD geladen.
        log "AA: Starter aktiv, laufende Variante: $(cat $RUN/AndroidAuto.variant)"
        for p in $(pids_of AndroidAuto); do
            log "AA: geladenes Programm: $(pidin -p $p mem 2>/dev/null | awk 'tolower($0) ~ /androidauto/ {print; exit}')"
        done
    elif [ -e /proc/boot/AndroidAuto ]; then
        log "AA: /proc/boot/AndroidAuto existiert bereits ($(ls -l /proc/boot/AndroidAuto 2>&1)), nichts geaendert"
    elif [ "$(fsize $SRC)" -lt $AA_MIN ] 2>/dev/null || [ -z "$(fsize $SRC)" ]; then
        log "AA: FEHLER $SRC fehlt oder hat falsche Groesse ($(fsize $SRC))"
        RC=1
    else
        WANT=$(fsize $SRC)
        cp "$SRC" $RUN/AndroidAuto && chmod 755 $RUN/AndroidAuto
        # RC8 liest aa.cfg beim Prozessstart; Kopie in den RAM, falls die SD spaeter fehlt
        echo "$SD" | awk '{printf "%s", $0}' > $RUN/card
        if [ -f $M/aa/aa.cfg ]; then
            awk -v sd="$SD" -f $M/starter/cfg2ram.awk $M/aa/aa.cfg > $RUN/aa.cfg || cp $M/aa/aa.cfg $RUN/aa.cfg
            log "AA: aa.cfg bereinigt nach $RUN kopiert ($(fsize $RUN/aa.cfg) Bytes), Karte $SD"
        fi
        if [ "$(fsize $RUN/AndroidAuto)" != "$WANT" ]; then
            log "AA: FEHLER beim Kopieren nach $RUN"
            RC=1
        elif LT=$RUN/AndroidAuto
             # Starter installiert: Link auf den Starter, damit procman AA ueber ihn startet
             # (er nimmt die RAM-Kopie und setzt LD_LIBRARY_PATH fuer AA_PROTO)
             [ -f /extbin/apps/bin/AndroidAuto.oem ] && grep -q "SD-Overlay Starter" /extbin/apps/bin/AndroidAuto 2>/dev/null && LT=/extbin/apps/bin/AndroidAuto
             ln -sP $LT /proc/boot/AndroidAuto; then
            log "AA: Link gesetzt, Variante $VAR"
            log "AA: $(ls -l /proc/boot/AndroidAuto 2>&1)"
            log "AA: which AndroidAuto -> $(which AndroidAuto 2>&1)"
            OLD=$(pids_of AndroidAuto)
            if [ -n "$OLD" ] && [ -f $M/AA_NO_RESTART ]; then
                log "AA: AndroidAuto laeuft schon ($OLD), AA_NO_RESTART gesetzt: Overlay greift erst beim naechsten AA-Start"
            elif [ -n "$OLD" ] && [ -f $M/INSTALL_STARTER ] && [ ! -e /extbin/apps/bin/AndroidAuto.oem ]; then
                log "AA: AndroidAuto laeuft schon ($OLD), Starter-Installation steht an: kein AA-Neustart (Radio startet danach ohnehin neu)"
            elif [ -n "$OLD" ]; then
                # procman startet AndroidAuto nach slay selbst neu (am Geraet belegt). Waehrend
                # einer laufenden AA-Sitzung hinterlaesst das aber ein schwarzes AppConnect-Bild
                # (Geraetetest 30.11.2026). Deshalb erst neu starten, wenn kein Telefon im
                # Android-Auto-Modus (USB-AOA, Vendor 0x18d1, Product 0x2d0x) haengt.
                aa_restart_safe "$OLD"
            fi
        else
            log "AA: FEHLER ln -sP fehlgeschlagen"
            RC=1
        fi
    fi
else
    log "AA: deaktiviert (mods/ENABLE_AA fehlt)"
fi

# ---------- Einmaliger Starter (Installation) ----------
# Laeuft nach dem AA-Teil, damit dieser Boot normal weiterlaeuft. Wirkt ab dem naechsten Start.
if [ -f $M/INSTALL_STARTER ]; then
    log "Starter: INSTALL_STARTER gefunden, starte Installer (Starter + iv-Filter, Modus auto)"
    ST_OLD=""; [ -f /extbin/apps/bin/AndroidAuto.oem ] && ! grep -q "STARTER_VERSION=8" /extbin/apps/bin/AndroidAuto 2>/dev/null && ST_OLD=1
    ksh $M/starter/install-starter.sh auto
    rc=$?
    if [ $rc = 0 ] && [ -n "$ST_OLD" ] && grep -q "STARTER_VERSION=8" /extbin/apps/bin/AndroidAuto 2>/dev/null; then
        # Starter-Update ohne Radio-Neustart: was der neue Starter beim AA-Start
        # vorbereitet (AA-Protokoll-Bibliothek im RAM), hier nachholen, dann AA neu
        # starten. procman startet AA ueber den neuen Starter, der LD_LIBRARY_PATH setzt.
        log "Starter: aktualisiert, wende ihn ohne Radio-Neustart an"
        if [ -f $M/AA_PROTO ] && [ ! -f $RUN/lib/libautoreceiver.so.1 ]; then
            P=""; read P < $M/AA_PROTO 2>/dev/null
            case "$P" in 62*|6.2*) P=62; PV=6.2 ;; 61*|6.1*) P=61; PV=6.1 ;; 6*) P=6; PV=1.6 ;; *) P=7; PV=1.7 ;; esac
            L=$M/aa/lib/libautoreceiver.so.1.v$P
            if [ "$(fsize $L)" = 1621327 ]; then
                mkdir -p $RUN/lib && cp $L $RUN/lib/libautoreceiver.so.1.part && mv $RUN/lib/libautoreceiver.so.1.part $RUN/lib/libautoreceiver.so.1 && echo "$PV" > $RUN/proto
                log "Starter: AA-Protokoll $PV nach $RUN/lib kopiert"
            else
                log "Starter: $L fehlt oder falsche Groesse, AA-Protokoll bleibt OEM"
            fi
        fi
        OLD=$(pids_of AndroidAuto)
        if [ -n "$OLD" ]; then
            aa_restart_safe "$OLD" update_wait update_aa
        else
            log "Starter: AndroidAuto laeuft nicht, neuer Starter greift beim naechsten AA-Start"
        fi
    fi
    case $rc in
    0)  mv -f $M/INSTALL_STARTER $M/INSTALL_STARTER.done
        log "Starter: installiert, Details oben (Schalter umbenannt in INSTALL_STARTER.done)" ;;
    2)  mv -f $M/INSTALL_STARTER $M/INSTALL_STARTER.done
        log "Starter: war schon installiert, nichts geaendert (Schalter umbenannt in INSTALL_STARTER.done)" ;;
    *)  mv -f $M/INSTALL_STARTER $M/INSTALL_STARTER.failed
        log "Starter: nicht installiert, Gruende siehe oben (Schalter umbenannt in INSTALL_STARTER.failed)"
        RC=1 ;;
    esac
    sync 2>/dev/null
fi

# ---------- Core-Dumps (optional, mods/DUMPER) ----------
# Startet das Firmware-Programm /extbin/apps/usr/bin/dumper fluechtig (kein procman-
# Eintrag, nichts auf /extbin), Dumps landen auf der Karte in mods/log/core.
if [ -f $M/DUMPER ]; then
    DP=$(pidin ar 2>/dev/null | awk 'tolower($0) ~ /dumper/ && !/awk/')
    if [ -n "$DP" ]; then
        log "DUMPER: dumper laeuft schon: $DP"
    elif [ -x /extbin/apps/usr/bin/dumper ]; then
        mkdir -p $SD/mods/log/core
        log "DUMPER: Usage (dumper -h):"; /extbin/apps/usr/bin/dumper -h 2>&1 | awk 'NR<=40'
        /extbin/apps/usr/bin/dumper -d $SD/mods/log/core -n >>$M/log/boot.log 2>&1 &
        sleep 1
        log "DUMPER: gestartet, Ziel mods/log/core: $(pidin ar 2>/dev/null | awk 'tolower($0) ~ /dumper/ && !/awk/')"
    else
        log "DUMPER: /extbin/apps/usr/bin/dumper fehlt"
    fi
fi

# ---------- HMI-Erweiterung (optional, gemeinsam fuer AA-Titel und AA-Navi) ----------
# Nur auf ausdruecklichen Wunsch: mods/INSTALL_HMI_EXT bzw. mods/UNINSTALL_HMI_EXT anlegen.
# Aendert dauerhaft zwei Nicht-AP-Dateien im VW-HMI (Sicherung in jar/oem, config/oem und
# mods/hmi-ext/backup). Wirkt erst nach einem Radio-Neustart, das sagt ein Hinweisbild.
# Liegen beide Schalter, gewinnt UNINSTALL.
hmi_switch() {   # $1 Schalter, $2 Skript, $3 Bild bei Erfolg
    log "HMI-Ext: $1 gefunden, starte $2 (Ausgabe auch in mods/log/hmi-ext.log)"
    ksh $M/hmi-ext/$2 auto > $RUN/hmi-ext.out 2>&1
    hrc=$?
    cat $RUN/hmi-ext.out; { log "$1 rc=$hrc"; cat $RUN/hmi-ext.out; } >> $M/log/hmi-ext.log
    case $hrc in
    0)  mv -f $M/$1 $M/$1.done; log "HMI-Ext: fertig, Neustart noetig (Schalter umbenannt in $1.done)"; screen $3 30 ;;
    2)  mv -f $M/$1 $M/$1.done; log "HMI-Ext: schon aktuell, nichts geaendert ($1.done)" ;;
    *)  mv -f $M/$1 $M/$1.failed; log "HMI-Ext: FEHLER rc=$hrc, Schalter umbenannt in $1.failed"; screen hmi_fail 20; RC=1 ;;
    esac
    sync 2>/dev/null
}
if [ -f $M/UNINSTALL_HMI_EXT ] && [ -f $M/hmi-ext/uninstall-hmi-ext.sh ]; then
    [ -f $M/INSTALL_HMI_EXT ] && { mv -f $M/INSTALL_HMI_EXT $M/INSTALL_HMI_EXT.skipped; log "HMI-Ext: INSTALL und UNINSTALL gleichzeitig: nur Deinstallation"; }
    hmi_switch UNINSTALL_HMI_EXT uninstall-hmi-ext.sh hmi_removed
elif [ -f $M/INSTALL_HMI_EXT ] && [ -f $M/hmi-ext/install-hmi-ext.sh ]; then
    hmi_switch INSTALL_HMI_EXT install-hmi-ext.sh hmi_installed
fi

# ---------- CarPlay (CP1, mods/cp) ----------
# Einmalig: INSTALL_CP_STARTER setzt den CarPlay-Starter an die Stelle von
# /extbin/apps/bin/CarPlay (Original als CarPlay.oem, keine AP-Datei). Der Starter laedt
# bei jedem CarPlay-Start die Dateien aus mods/cp, wenn mods/ENABLE_CP existiert.
# UNINSTALL_CP_STARTER stellt das Original wieder her.
if [ -f $M/UNINSTALL_CP_STARTER ] && [ -f $M/cp/uninstall-cp.sh ]; then
    log "CarPlay: UNINSTALL_CP_STARTER gefunden"
    ksh $M/cp/uninstall-cp.sh
    mv -f $M/UNINSTALL_CP_STARTER $M/UNINSTALL_CP_STARTER.done
    rm -f $M/INSTALL_CP_STARTER
elif [ -f $M/INSTALL_CP_STARTER ] && [ -f $M/cp/install-cp.sh ]; then
    log "CarPlay: INSTALL_CP_STARTER gefunden, starte Installer (Modus auto)"
    ksh $M/cp/install-cp.sh auto
    case $? in
    0|2) mv -f $M/INSTALL_CP_STARTER $M/INSTALL_CP_STARTER.done; log "CarPlay: Starter installiert/aktuell (INSTALL_CP_STARTER.done)" ;;
    *)   mv -f $M/INSTALL_CP_STARTER $M/INSTALL_CP_STARTER.failed; log "CarPlay: Starter nicht installiert (INSTALL_CP_STARTER.failed)" ;;
    esac
fi
if [ -f /extbin/apps/bin/CarPlay.oem ]; then
    log "CarPlay: Starter aktiv, ENABLE_CP $( [ -f $M/ENABLE_CP ] && echo an || echo aus ), geladen: $(cat $RUN/cp/variant 2>/dev/null || echo 'noch nicht gestartet/OEM')"
fi

# ---------- AA-Mods-Menue im GEM (mods/menu) ----------
# menu.sh als RAM-Kopie, GEM-Seite /ramdisk/sdmods/menu/zz_AA-Mods.esd erzeugen.
# Sichtbar im GEM erst nach einmaligem INSTALL_MENU (Link in /extbin/apps/GEM).
if [ -f $M/menu/menu.sh ]; then
    mkdir -p $RUN/menu
    [ -s $RUN/card ] || echo "$SD" | awk '{printf "%s", $0}' > $RUN/card
    if cp $M/menu/menu.sh $RUN/menu/menu.sh.part && chmod 755 $RUN/menu/menu.sh.part && mv -f $RUN/menu/menu.sh.part $RUN/menu/menu.sh; then
        # Variante im Link-Modus (ohne Starter schreibt niemand AndroidAuto.variant)
        if [ ! -f $M/ENABLE_AA ]; then echo OEM > $RUN/menu/running
        elif [ -n "$VAR" ] && [ ! -f $RUN/AndroidAuto.variant ] && [ -f $RUN/AndroidAuto ]; then echo "$VAR" > $RUN/menu/running
        fi
        ksh $RUN/menu/menu.sh gen && log "MENU: GEM-Seite erzeugt ($RUN/menu/zz_AA-Mods.esd)"
    else
        log "MENU: FEHLER menu.sh nicht nach $RUN/menu kopiert"
    fi
    if [ -f $M/UNINSTALL_MENU ]; then
        ksh $M/menu/uninstall-menu.sh
        mv -f $M/UNINSTALL_MENU $M/UNINSTALL_MENU.done; rm -f $M/INSTALL_MENU
        log "MENU: GEM-Link entfernt (UNINSTALL_MENU.done)"
    elif [ -f $M/INSTALL_MENU ]; then
        ksh $M/menu/install-menu.sh
        case $? in
        0|2) mv -f $M/INSTALL_MENU $M/INSTALL_MENU.done; log "MENU: im GEM eingerichtet (INSTALL_MENU.done)" ;;
        *)   mv -f $M/INSTALL_MENU $M/INSTALL_MENU.failed; log "MENU: Einrichtung fehlgeschlagen (INSTALL_MENU.failed)"; RC=1 ;;
        esac
    elif [ -f $M/INSTALL_MENU.done ]; then
        # schon eingerichtet: fehlende Links ergaenzen (z. B. GEM_PROD, ab 30.11.2026 18:55)
        ksh $M/menu/install-menu.sh | awk '/OK angelegt|FEHLER/'
    fi
    ls -l /extbin/apps/GEM/zz_AA-Mods.esd /extbin/apps/GEM_PROD/zz_AA-Mods.esd 2>&1 | awk '{print "MENU: " $0}'
    sync 2>/dev/null
fi

# ---------- Display-Aufloesungstest (optional, mods/RES_TEST = "<modus> [haltezeit]") ----------
if [ -f $M/RES_TEST ] && [ -f $M/restest/restest.sh ]; then
    RT=$(awk 'NR==1 {print $1, $2}' $M/RES_TEST 2>/dev/null)
    set -- $RT
    RT_MODE=${1:-1}; RT_HOLD=${2:-30}
    log "RESTEST: Modus $RT_MODE, Haltezeit ${RT_HOLD}s, Start in 90 s (Log mods/log/restest.log)"
    ( sleep 90; ksh $M/restest/restest.sh $RT_MODE $RT_HOLD ) </dev/null >/dev/null 2>&1 &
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

# Nachkontrolle nach 60 s und 180 s: laeuft AA, von wo, ist es abgestuerzt?
# head/tail gibt es auf dem Radio nicht ("cannot execute"): awk-Ersatz
first() { awk -v n="$1" 'NR<=n'; }
last()  { awk -v n="$1" '{a[NR%n]=$0} END{s=NR-n+1; if(s<1)s=1; for(i=s;i<=NR;i++) print a[i%n]}'; }
diag() {
    log "Nachkontrolle ($1): AndroidAuto=[$(pids_of AndroidAuto)] CarPlay=[$(pids_of CarPlay)] Variante=$(cat $RUN/AndroidAuto.variant 2>/dev/null || echo "$VAR (Link)")"
    pidin ar 2>/dev/null | grep -iE "androidauto|carplay|dropbear"
    log "pidin -p AndroidAuto arg:"; pidin -p AndroidAuto arg 2>&1
    log "pidin -p AndroidAuto mem:"; pidin -p AndroidAuto mem 2>&1 | first 20
    log "sloginfo (AndroidAuto/SIG*/crash, letzte 60):"
    sloginfo 2>/dev/null | grep -iE "androidauto|SIG[A-Z]+|fault|crash|core" | last 60
    log "AA-Protokoll (AA_PROTO): $(cat $RUN/proto 2>/dev/null || echo 'aus, OEM 1.3')"
    pidin -p AndroidAuto mem 2>/dev/null | grep -i autoreceiver
    # Beleg fuer den Patch: "Starting link, car major/minor" schreibt die Bibliothek
    # selbst; "Phone reported version" ist nur die Version des Telefons.
    log "sloginfo Protokoll (Starting link/reported version/unexpected message, alle):"
    sloginfo 2>/dev/null | grep -iE "Starting link|reported version|unexpected message"
    AAP=$(pidin -fa 2>/dev/null | awk 'tolower($0) ~ /sdmods\/androidauto/ {print $1; exit}')
    [ -n "$AAP" ] || AAP=$(pids_of AndroidAuto | awk '{print $1}')
    log "AA-PID $AAP, LD_LIBRARY_PATH im Prozess:"
    [ -n "$AAP" ] && pidin -p $AAP env 2>/dev/null | awk '{for(i=1;i<=NF;i++) if($i ~ /LD_LIBRARY/) print $i}'
    log "ls -l $RUN/lib:"; ls -l $RUN/lib 2>&1
    log "aa.cfg im RAM ($RUN/aa.cfg), Karte $(cat $RUN/card 2>/dev/null):"; cat $RUN/aa.cfg 2>&1
    log "Logs in mods/log (Ende):"
    [ -d $M/log/core ] && { log "Core-Dumps mods/log/core:"; ls -l $M/log/core 2>&1; }
    if [ -d $RUN/media ]; then
        log "Medien (RC20) $RUN/media:"; ls -l $RUN/media 2>&1; cat $RUN/media/now.txt 2>&1
    fi
    for f in $M/log/profile.log $M/log/nav.log $M/log/phone.log $M/log/media.log $M/log/hmi-ext.log $M/aa/*.log; do
        [ -f "$f" ] || continue
        ls -l "$f"
        last 20 < "$f"
    done
}
( sleep 60; diag "60 s"; log "Netz nach 60 s (WLAN/BT-Stack):"; SOCK=/dev/d_ugzzf ifconfig -a 2>&1
  sleep 120; diag "180 s" ) >>$M/log/boot.log 2>&1 &

log "boot.sh Ende, rc=$RC"
exit $RC
