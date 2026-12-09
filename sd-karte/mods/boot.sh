#!/bin/sh
# MIB2 Delphi SD-Overlay (Testimage): RC7/RC6-AndroidAuto + Dropbear, nur fluechtig.
# Wird von ../delphi.sh beim Start aufgerufen. Manuell: ksh /sdc1/mods/boot.sh /sdc1
#
# Schalter (leere Dateien in mods/):
#   ENABLE_AA         AndroidAuto-Variante per Prefix-Link /proc/boot/AndroidAuto einblenden
#                     Standard: RC7-Pipeline (am Geraet bestaetigt 30.11.2026)
#   DUMPER            Core-Dumps abgestuerzter Programme nach mods/log (dumper aus der Firmware, nur RAM)
#   AUTO_REBOOT       nach einer HMI-Installation automatisch neu starten (mods/bin/reboot, VIPCmd, einmalig)
#   WLAN_NO_IGNITION  WLAN/BT auch ohne Zuendung (Klemme S in PhoneServer-Daten gehalten, mods/bin/wlanign/), Log mods/log/wlanign.log
#   BT_WIDEBAND       Bluetooth-Telefonie in Breitband (HFP WBS/mSBC 16 kHz, PhoneServer nur RAM/Register, mods/bin/btaudio/), Log mods/log/btaudio.log
#   DIAG              Diagnose-Logger: Start-Schnappschuss, sloginfo alle 5 s, Monitor alle 10 s, PID-Ereignisse -> mods/log/
#   WATCH             Hintergrund-Waechter: alle 30 s neue AA-Fehler/PID-Wechsel/Cores -> mods/log/watch.log
#   INSTALL_HMI_EXT   einmalig die HMI-Erweiterung (AA-Titel/-Navi im Kombi) installieren, Neustart noetig
#   UNINSTALL_HMI_EXT HMI-Erweiterung entfernen (OEM-Dateien zurueck), Neustart noetig
#   HMI_NO_AUTOUPDATE keine automatische HMI-Aktualisierung, wenn das Karten-Jar vom installierten abweicht
#   RUN_VBENCH        Software-Decoder-Benchmark H.264/H.265/VP9/AV1, einmalig 90 s nach Start (mods/vbench, ~5 min, vbench.log)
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
#   AA_RC27           Variante RC27-AFReply (RC26 + sofortige Fokus-Antwort, afocus=2)
#   AA_RC26           Variante RC26-AFocus (RC25 + Audio-Fokus, aa.cfg afocus)
#   AA_RCn            jede kuenftige Variante mods/bin/aa/AndroidAuto.RCn-* (ohne Starter-Update)
#   AA_RC10           Variante RC10-NavTrace (RC9 + Navigations-Trace, navtrace=1 in aa.cfg -> mods/log/nav.log)
#   AA_RC9            Variante RC9-Profiler (wie RC8, plus profile=1 in aa.cfg -> mods/log/profile.log)
#   AA_RC8            Variante RC8-Config (liest mods/config/aa.cfg: dpi, credits, fps, Kennung)
#   AA_RC6            Variante RC6-OEM-Identity statt RC7
#   AA_DEV_IDENTITY   Variante RC6-Dev-Bench (Google/Desktop Headunit) statt RC7
#                     (mehrere Schalter: die hoechste Nummer gewinnt; AA_DEV_IDENTITY nur ohne AA_RCn)
#   AA_NO_RESTART     laufendes AndroidAuto NICHT neu starten (Overlay erst beim naechsten AA-Start)
#   AA_FORCE_RESTART  laufendes AndroidAuto sofort neu starten, auch mit aktiver Telefonsitzung
#   INSTALL_STARTER   einmalig den Starter in /extbin installieren (prueft Voraussetzungen, siehe starter/)
#   ENABLE_CP         CarPlay mit den CP1-Dateien aus mods/bin/cp starten (Einstellungen mods/config/cp.cfg)
#   INSTALL_CP_STARTER  einmalig den CarPlay-Starter in /extbin installieren (mods/bin/cp/install-cp.sh)
#   UNINSTALL_CP_STARTER  OEM-CarPlay zurueck an seinen Platz
#   ENABLE_SSH        Dropbear starten (WLAN sofort, USB-Ethernet sobald eine Adresse da ist)
#   HMI_LAT           Touch-/HMI-Latenz messen (mods/bin/hmilat, nur lesend): Inhalt "[verzoegerung] [dauer]",
#                     Standard 45 s nach boot.sh, 90 s lang; dauer "dauer" = fortlaufend -> mods/log/hmilat.log
#   INSTALL_MENU      einmalig das AA-Mods-Menue im GEM einrichten (Link in /extbin/apps/GEM und GEM_PROD, siehe menu/)
#   UNINSTALL_MENU    diesen Link wieder entfernen
#   BT_PERSIST        Bluetooth-Kopplung/WLAN-Netze regelmaessig sichern (PersShell -f), Log mods/log/btpers.log
#   (ohne Schalter)   RC45: mods/log/logio.log Schreibzeiten der Karte (aa.cfg logbuf=1),
#                     mods/log/cpupin.log Kern-Aufteilung (aa.cfg cpu=, mods/bin/cpupin/cpupin.sh)
#   WLAN_DIREKT       WLAN-Direktverbindung zur App: aaappd v3 auf dem WLAN-Stack (mods/bin/wlan/wlan.sh --boot), Log mods/log/wlan.log
#   WLAN_AUTO         Radio verbindet sich mit dem Local-Only-Hotspot der App (Zugangsdaten ueber den Tunnel,
#                     HMI-Komponente aawlan, DSIWLAN wie das VW-WLAN-Menue), Log mods/log/wlanap.log
#   THERM_LOG         Thermik-Logger (mods/bin/therm, nur lesend): Chiptemperatur je Minute, Drossel-Ereignisse -> mods/log/therm.log
#   HKP_HILFE         mit THERM_LOG: einmal 'HKPCmd help' (Shell-Befehlsliste des HKP, nur lesend) -> mods/log/hkp.log
#   NET_TEST          Durchsatz-Messung: OEM-iperf als Server auf dem WLAN/BT-Stack, Port 5001 (mods/bin/nettest), Log mods/log/nettest.log
#   HIDE_STATUS       OEM-Statusbilder (iv) sofort schliessen, 45 s lang jede Sekunde
#   MCP_FAST          Decoder-Firmware mcpfast (EDMA-Fertigbit statt 2x Task_sleep(2), ca. -3 ms je Bild geschaetzt)
#                     fluechtig per ConnectMCP auf IPU2 laden, nur ohne AA-Sitzung (mods/bin/mcp), Log mods/log/mcp.log
#   MCP_LOG           MCP-interner Logger (MCPUtility -log -get, Decoderzeiten) -> mods/log/mcplog.log
#   GST_PROBE         GStreamer-Probe (mods/bin/gst): 240 s nach dem Start einmal gstprobe info + lat -> mods/log/gst.log
#
# Rueckbau: Karte entnehmen und Radio neu starten. Niemals rm auf /proc/boot oder /extbin.

# Kartenwurzel: Argument von delphi.sh, sonst aus dem eigenen Pfad (kein fester Slot)
case "$0" in */mods/boot.sh) SD0=${0%/mods/boot.sh} ;; *) SD0=/sdc1 ;; esac
SD=${1:-$SD0}; SD=${SD%/}
M=$SD/mods; XCFG=$M/config; XSW=$M/config/schalter; XBIN=$M/bin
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
    if [ -f $XSW/AA_FORCE_RESTART ]; then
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
    [ -f $XBIN/starter/img/$1.png ] || return 0
    if [ ! -x $RUN/sdinfo ]; then
        src=/extbin/apps/bin/oem/iv; [ -f $src ] || src=/extbin/apps/bin/iv
        [ "$(fsize $src)" = 45527 ] || return 0
        cp $src $RUN/sdinfo 2>/dev/null && chmod 755 $RUN/sdinfo 2>/dev/null || return 0
    fi
    cp $XBIN/starter/img/$1.png $RUN/sdinfo-$1.png 2>/dev/null || return 0
    slay -f -Q sdinfo >/dev/null 2>&1
    $RUN/sdinfo -bg=black -z=255 -size=-1,-1 -qat=$2 -file=$RUN/sdinfo-$1.png >/dev/null 2>&1 &
}

# Log klein halten
if [ "$(fsize $M/log/boot.log)" -gt 262144 ] 2>/dev/null; then
    mv -f $M/log/boot.log $M/log/boot.old.log
fi

# Paketstand (SD-<n>, aus VERSION.txt, von build-sd.yml geschrieben) ist etwas anderes als die
# AA-Binaervariante (RC<n>-AA..). Beides wird getrennt und beschriftet protokolliert.
PAKET=$(awk -F': *' '/^Paket:/ { print $2; exit }' < $SD/VERSION.txt 2>/dev/null)
if [ -z "$PAKET" ]; then
    # Karten vor dem Schema SD-<n>: Paketnummer aus dem alten Tag sd-...-rc<n>-<datum>
    PAKET=$(awk -F': *' '/^Release:/ { t = $2; n = ""
        if (match(t, /-rc[0-9]+-/)) n = substr(t, RSTART + 3, RLENGTH - 4)
        if (n != "") print "SD-" n " (alter Tag " t ")"; else print "Release " t; exit }' < $SD/VERSION.txt 2>/dev/null)
fi
[ -n "$PAKET" ] || PAKET="unbekannt (VERSION.txt ohne Paket-Zeile)"
log "===== boot.sh start (SD=$SD, Paketstand: $PAKET) ====="
# Schleifenschutz Auto-Neustart: kam dieser Start durch reboot.sh, in diesem Start keinen weiteren
if [ -f $M/log/reboot.pending ]; then
    NO_AUTO_REBOOT=1
    log "Neustart durch das Overlay erfolgt (Anlass: $(cat $M/log/reboot.pending 2>/dev/null)), in diesem Start kein automatischer Neustart"
    echo "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) [reboot] Neustart erfolgt" >> $M/log/reboot.log
    mv -f $M/log/reboot.pending $M/log/reboot.last 2>/dev/null
fi
log "developer=$([ -f /tmp/developer ] && echo ja || echo nein) production=$([ -f /tmp/production ] && echo ja || echo nein) runmode=${SYSTEM_RUNMODE:-normal}"

if [ "$SYSTEM_RUNMODE" = "swdl" ]; then
    log "SWDL-Modus erkannt, nichts tun"
    exit 0
fi

mkdir -p $RUN || { log "FEHLER: $RUN nicht anlegbar"; exit 1; }
echo "$PAKET" > $RUN/paket 2>/dev/null   # fuer GEM-Status (menu.sh) und App (ram/paket)

log "Prozesse vorher: AndroidAuto=[$(pids_of AndroidAuto)] AndroidAutoServices=[$(pids_of AndroidAutoServices)] CarPlay=[$(pids_of CarPlay)]"
log "/extbin/apps/bin/AndroidAuto: $(fsize /extbin/apps/bin/AndroidAuto) Bytes"
log "Netz (WLAN/BT-Stack /dev/d_ugzzf):"
SOCK=/dev/d_ugzzf ifconfig -a 2>&1

# ---------- Decoder mcpfast / MCP-Logger (mods/bin/mcp, Schalter MCP_FAST, MCP_LOG) ----------
# Frueh: mcpfast muss auf dem IPU2 liegen, bevor die erste AA-Sitzung den Decoder oeffnet.
if [ -f $XBIN/mcp/mcp.sh ] && { [ -f $XSW/MCP_FAST ] || [ -f $XSW/MCP_LOG ]; }; then
    ksh $XBIN/mcp/mcp.sh --boot $SD </dev/null >/dev/null 2>&1 &
    log "MCP: mcp.sh gestartet (MCP_FAST=$([ -f $XSW/MCP_FAST ] && echo an || echo aus), MCP_LOG=$([ -f $XSW/MCP_LOG ] && echo an || echo aus)), Log mods/log/mcp.log"
fi

# ---------- Bluetooth-Telefonie Breitband (mods/bin/btaudio, Schalter mods/config/schalter/BT_WIDEBAND) ----------
# Frueh starten: der Hook muss am PhoneServer haengen, bevor Bluetooth startet (PWR_StartBt).
# Ohne Schalter laeuft nur der Monitor (nur lesend, WBS-Status jedes Telefonats -> mods/log/btaudio.log).
if [ -f $XBIN/btaudio/btaudio.sh ]; then
    ksh $XBIN/btaudio/btaudio.sh --boot </dev/null >/dev/null 2>&1 &
    if [ -f $XSW/BT_WIDEBAND ]; then
        log "BT_WIDEBAND: Schalter wird ignoriert (btaudio v2: Breitband ab Werk, Hook entfernt), nur Monitor (mods/log/btaudio.log, mods/log/btdts)"
    else
        log "btaudio v2: SCO/WBS-Monitor nur lesend (mods/log/btaudio.log, Trace mods/log/btdts)"
    fi
fi

# RC42 link / RC41 car: Zielordner fuer aalink und aaapp (link.c legt sie zur Not selbst an)
mkdir -p $RUN/aaapp $RUN/aalink 2>/dev/null

# ---------- AndroidAuto ----------
if [ -f $XSW/ENABLE_AA ]; then
    VAR=""
    # Hoechste Nummer gewinnt: Schalter mods/config/schalter/AA_RCn waehlt mods/bin/aa/AndroidAuto.RCn-*
    # (AA_RC6 = RC6-OEM-Identity). Kuenftige Varianten brauchen kein Starter-Update.
    best=0
    for sw in $XSW/AA_RC*; do
        [ -f "$sw" ] || continue
        n=${sw##*/AA_RC}
        case "$n" in ""|*[!0-9]*) continue ;; esac
        [ "$n" -gt "$best" ] || continue
        if [ "$n" = 6 ] && [ -f $XBIN/aa/AndroidAuto.RC6-OEM-Identity ]; then
            best=6; VAR=RC6-OEM-Identity; continue
        fi
        for f in $XBIN/aa/AndroidAuto.RC$n-*; do
            [ -f "$f" ] && { best=$n; VAR=${f##*/AndroidAuto.}; break; }
        done
    done
    [ -z "$VAR" ] && [ -f $XSW/AA_DEV_IDENTITY ] && VAR=RC6-Dev-Bench
    [ -n "$VAR" ] || VAR=RC7-Pipeline
    SRC=$XBIN/aa/AndroidAuto.$VAR
    if [ -f /extbin/apps/bin/AndroidAuto.oem ] && [ ! -f $RUN/AndroidAuto.variant ]; then
        log "AA: Starter installiert, hat aber keine SD-Variante geladen (Karte beim AA-Start noch nicht da?). Weiter mit Link/Neustart."
    fi
    if [ -f /extbin/apps/bin/AndroidAuto.oem ] && [ -f $RUN/AndroidAuto.variant ]; then
        # Einmaliger Starter installiert: er hat AA schon beim ersten Start von der SD geladen.
        log "AA: Starter aktiv, laufende AA-Variante: $(cat $RUN/AndroidAuto.variant) (Paketstand: $PAKET)"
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
        if [ -f $XCFG/aa.cfg ]; then
            awk -v sd="$SD" -f $XBIN/starter/cfg2ram.awk $XCFG/aa.cfg > $RUN/aa.cfg || cp $XCFG/aa.cfg $RUN/aa.cfg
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
            log "AA: Link gesetzt, AA-Variante $VAR (Paketstand: $PAKET)"
            log "AA: $(ls -l /proc/boot/AndroidAuto 2>&1)"
            log "AA: which AndroidAuto -> $(which AndroidAuto 2>&1)"
            OLD=$(pids_of AndroidAuto)
            if [ -n "$OLD" ] && [ -f $XSW/AA_NO_RESTART ]; then
                log "AA: AndroidAuto laeuft schon ($OLD), AA_NO_RESTART gesetzt: Overlay greift erst beim naechsten AA-Start"
            elif [ -n "$OLD" ] && [ -f $XSW/INSTALL_STARTER ] && [ ! -e /extbin/apps/bin/AndroidAuto.oem ]; then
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
    log "AA: deaktiviert (mods/config/schalter/ENABLE_AA fehlt)"
fi

# ---------- Rueckfahrkamera dynamische Linien (rvcdyn Stufe 2, nativer Dienst, mods/bin/rvcdyn) ----------
# Startet nur, wenn mods/config/rvcdyn.cfg enable=1; rvcdyn.sh start kehrt sofort zurueck.
# Schreibt nur /ramdisk/rvcdyn und mods/log/rvcdyn-native.log.
[ -f $XBIN/rvcdyn/rvcdyn.sh ] && ksh $XBIN/rvcdyn/rvcdyn.sh start </dev/null >> $M/log/boot.log 2>&1

# ---------- WLAN-Direktverbindung zur App (aaappd v3, mods/bin/wlan) ----------
# Ersetzt den alten aaapp.sh/aaappd-v2-Start (der ist entfernt, sonst zwei aaappd auf Port 7313).
# wlan.sh wartet selbst auf den WLAN-Stack, Programm in /ramdisk, Firewall nur RAM.
if [ -f $XSW/WLAN_DIREKT ] && [ -f $XBIN/wlan/wlan.sh ]; then
    ksh $XBIN/wlan/wlan.sh --boot </dev/null >/dev/null 2>&1 &
    log "WLAN_DIREKT: wlan.sh --boot gestartet (aaappd 3, Ports 7313/7315, Log mods/log/wlan.log)"
fi

# ---------- Thermik-Logger (therm, nur lesend) ----------
# therm.sh wartet selbst 20 s, liest die MPU-Temperatur (Register, kein DVFS-Client) und Drossel-Ereignisse.
if [ -f $XSW/THERM_LOG ] && [ -f $XBIN/therm/therm.sh ]; then
    ksh $XBIN/therm/therm.sh --boot </dev/null >/dev/null 2>&1 &
    log "THERM_LOG: therm.sh --boot gestartet (Log mods/log/therm.log$([ -f $XSW/HKP_HILFE ] && echo ', HKP-Befehlsliste mods/log/hkp.log'))"
fi

# ---------- Durchsatz-Messung Handy <-> Radio (nettest, OEM-iperf 2, Port 5001) ----------
# nettest.sh wartet selbst auf den WLAN/BT-Stack, Firewall-Regel nur im RAM, Log mods/log/nettest.log.
if [ -f $XSW/NET_TEST ] && [ -f $XBIN/nettest/nettest.sh ]; then
    ksh $XBIN/nettest/nettest.sh --boot </dev/null >/dev/null 2>&1 &
    log "NET_TEST: nettest.sh --boot gestartet (iperf-Server Port 5001, Log mods/log/nettest.log)"
fi

# ---------- GStreamer-Probe (gstprobe, nur Messung) ----------
# gst.sh wartet selbst 240 s, misst mit nice +10 und Zeitgrenze, Log mods/log/gst.log.
if [ -f $XSW/GST_PROBE ] && [ -f $XBIN/gst/gst.sh ]; then
    ksh $XBIN/gst/gst.sh --boot </dev/null >/dev/null 2>&1 &
    log "GST_PROBE: gst.sh --boot gestartet (Messung nach 240 s, Log mods/log/gst.log)"
fi

# ---------- Kern-Aufteilung (RC45, aa.cfg cpu=, mods/bin/cpupin) ----------
# Unabhaengig davon, ob der Starter oder boot.sh AA geladen hat (vorher nur im
# boot.sh-Zweig ohne Starter, deshalb lief cpupin bei Daniel nie). Liest cpu= aus
# $RUN/aa.cfg (Starter-Kopie), sonst von der Karte. Log mods/log/cpupin.log.
if [ -f $XBIN/cpupin/cpupin.sh ] && [ -f $XBIN/cpupin/cpupin ]; then
    ksh $XBIN/cpupin/cpupin.sh $SD </dev/null >/dev/null 2>&1 &
    log "CPUPIN: gestartet (cpu=$(awk -F= '$1 == "cpu" { v = $2 } END { print v + 0 }' 2>/dev/null < $XCFG/aa.cfg), Log mods/log/cpupin.log)"
fi

# ---------- Einmaliger Starter (Installation) ----------
# Laeuft nach dem AA-Teil, damit dieser Boot normal weiterlaeuft. Wirkt ab dem naechsten Start.
if [ -f $XSW/INSTALL_STARTER ]; then
    log "Starter: INSTALL_STARTER gefunden, starte Installer (Starter + iv-Filter, Modus auto)"
    ST_OLD=""; [ -f /extbin/apps/bin/AndroidAuto.oem ] && ! grep -q "STARTER_VERSION=8" /extbin/apps/bin/AndroidAuto 2>/dev/null && ST_OLD=1
    ksh $XBIN/starter/install-starter.sh auto
    rc=$?
    if [ $rc = 0 ] && [ -n "$ST_OLD" ] && grep -q "STARTER_VERSION=8" /extbin/apps/bin/AndroidAuto 2>/dev/null; then
        # Starter-Update ohne Radio-Neustart: was der neue Starter beim AA-Start
        # vorbereitet (AA-Protokoll-Bibliothek im RAM), hier nachholen, dann AA neu
        # starten. procman startet AA ueber den neuen Starter, der LD_LIBRARY_PATH setzt.
        log "Starter: aktualisiert, wende ihn ohne Radio-Neustart an"
        if [ -f $XSW/AA_PROTO ] && [ ! -f $RUN/lib/libautoreceiver.so.1 ]; then
            P=""; read P < $XSW/AA_PROTO 2>/dev/null
            case "$P" in 62*|6.2*) P=62; PV=6.2 ;; 61*|6.1*) P=61; PV=6.1 ;; 6*) P=6; PV=1.6 ;; *) P=7; PV=1.7 ;; esac
            L=$XBIN/aa/lib/libautoreceiver.so.1.v$P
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
    0)  mv -f $XSW/INSTALL_STARTER $XSW/INSTALL_STARTER.done
        log "Starter: installiert, Details oben (Schalter umbenannt in INSTALL_STARTER.done)" ;;
    2)  mv -f $XSW/INSTALL_STARTER $XSW/INSTALL_STARTER.done
        log "Starter: war schon installiert, nichts geaendert (Schalter umbenannt in INSTALL_STARTER.done)" ;;
    *)  mv -f $XSW/INSTALL_STARTER $XSW/INSTALL_STARTER.failed
        log "Starter: nicht installiert, Gruende siehe oben (Schalter umbenannt in INSTALL_STARTER.failed)"
        RC=1 ;;
    esac
    sync 2>/dev/null
fi

# ---------- Diagnose-Logger (mods/config/schalter/DIAG, im gesamttest an) ----------
# Ausfuehrlich und sofort auf die Karte (sync): mods/log/bN-*.txt/.log und mods/log/sysinfo.log,
# N = Radiostart-Zaehler. Nur lesend. Aus: Datei mods/config/schalter/DIAG loeschen.
if [ -f $XSW/DIAG ] && [ -f $XBIN/diaglog/diag.sh ]; then
    ksh $XBIN/diaglog/diag.sh $SD </dev/null >>$M/log/diag.err 2>&1 &
    log "DIAG: Diagnose-Logger laeuft (mods/log/b<Startnummer>-*, mods/log/sysinfo.log)"
fi

# Cores aus /tmp (VW-dumper laeuft oft schon mit "-d /tmp", /tmp ist RAM und nach dem
# Ausschalten weg) auf die Karte nach mods/log holen. Nur fertige Dateien: Groesse muss
# seit dem letzten Aufruf gleich geblieben sein ($RUN/coresz). cp schreibt direkt auf die Karte
# (kein mv ueber Dateisystemgrenzen, das braeuchte /bin/cp). Nichts in /tmp wird geloescht.
core_sync() {   # $1 = Logdatei
    for c in /tmp/*.core /tmp/core*; do
        [ -f "$c" ] || continue
        b=${c##*/}; z=$(fsize "$c")
        o=$(awk -v n="$b" '$1 == n { print $2; exit }' 2>/dev/null < $RUN/coresz)
        { awk -v n="$b" '$1 != n' 2>/dev/null < $RUN/coresz; echo "$b $z"; } > $RUN/coresz.new; mv -f $RUN/coresz.new $RUN/coresz
        [ "$z" = "$o" ] || [ "$2" = now ] || continue
        [ "$(fsize $M/log/$b)" = "$z" ] && continue
        mkdir -p $M/log 2>/dev/null
        if cp "$c" $M/log/$b.part 2>/dev/null && mv -f $M/log/$b.part $M/log/$b; then
            log "CORE: $b ($z Bytes) nach mods/log kopiert" >> $1
        fi
    done
}

# ---------- Core-Dumps (optional, mods/config/schalter/DUMPER) ----------
# Startet das Firmware-Programm /extbin/apps/usr/bin/dumper fluechtig (kein procman-
# Eintrag, nichts auf /extbin), Dumps landen auf der Karte in mods/log.
if [ -f $XSW/DUMPER ]; then
    DP=$(pidin ar 2>/dev/null | awk 'tolower($0) ~ /dumper/ && !/awk/')
    if [ -n "$DP" ]; then
        log "DUMPER: dumper laeuft schon: $DP"
        core_sync $M/log/boot.log now
        # VWs dumper schreibt nach /tmp (RAM); nach einem Absturz startet das Radio neu und /tmp
        # ist leer. Deshalb nur zur Laufzeit umbiegen: VW-dumper beenden, eigenen mit gleichen
        # Optionen und Ziel <Karte>/mods/log starten. Schlaegt das fehl, VW-Aufruf wiederherstellen.
        DCMD=$(echo "$DP" | awk 'NR==1 { $1 = ""; sub(/^ +/, ""); print }')
        DBIN=${DCMD%% *}; case "$DBIN" in /*) ;; *) DBIN=$(command -v "$DBIN" 2>/dev/null) ;; esac
        [ -x "$DBIN" ] || DBIN=/extbin/apps/usr/bin/dumper
        case "$DCMD" in
        *"$SD/mods/log"*) log "DUMPER: schreibt schon direkt auf die Karte" ;;
        *)
            DOPT=$(echo "$DCMD" | awk '{ o = ""; for (i = 2; i <= NF; i++) { if ($i == "-d") { i++; continue } o = o " " $i } print o }')
            mkdir -p $M/log 2>/dev/null
            slay -f -Q dumper >/dev/null 2>&1; sleep 1
            if [ -z "$(pidin ar 2>/dev/null | awk 'tolower($0) ~ /dumper/ && !/awk/')" ]; then
                $DBIN $DOPT -d $M/log </dev/null >>$M/log/boot.log 2>&1 &
                sleep 1
                ND=$(pidin ar 2>/dev/null | awk 'tolower($0) ~ /dumper/ && !/awk/')
                case "$ND" in
                *"$M/log"*) log "DUMPER: auf die Karte umgebogen: $ND (Cores direkt in mods/log)" ;;
                *)  log "DUMPER: Umbiegen fehlgeschlagen ($ND), stelle VW-Aufruf wieder her: $DBIN $DOPT -d /tmp"
                    [ -z "$ND" ] && $DBIN $DOPT -d /tmp </dev/null >/dev/null 2>&1 & ;;
                esac
            else
                log "DUMPER: VW-dumper wurde sofort neu gestartet (procman), bleibe bei /tmp + Kopieren"
            fi ;;
        esac
        log "DUMPER: zusaetzlich werden Cores aus /tmp nach mods/log kopiert (mit WATCH alle 5 s)"
    elif [ -x /extbin/apps/usr/bin/dumper ]; then
        mkdir -p $SD/mods/log
        log "DUMPER: Usage (dumper -h):"; /extbin/apps/usr/bin/dumper -h 2>&1 | awk 'NR<=40'
        /extbin/apps/usr/bin/dumper -d $SD/mods/log -n >>$M/log/boot.log 2>&1 &
        sleep 1
        log "DUMPER: gestartet, Ziel mods/log: $(pidin ar 2>/dev/null | awk 'tolower($0) ~ /dumper/ && !/awk/')"
    else
        log "DUMPER: /extbin/apps/usr/bin/dumper fehlt"
    fi
fi

# ---------- HMI-Erweiterung (optional, gemeinsam fuer AA-Titel und AA-Navi) ----------
# Nur auf ausdruecklichen Wunsch: mods/config/schalter/INSTALL_HMI_EXT bzw. mods/config/schalter/UNINSTALL_HMI_EXT anlegen.
# Aendert dauerhaft zwei Nicht-AP-Dateien im VW-HMI (Sicherung in jar/oem, config/oem und
# mods/bin/hmi-ext/backup). Wirkt erst nach einem Radio-Neustart, das sagt ein Hinweisbild.
# Liegen beide Schalter, gewinnt UNINSTALL.
hmi_switch() {   # $1 Schalter, $2 Skript, $3 Bild bei Erfolg
    log "HMI-Ext: $1 gefunden, starte $2 (Ausgabe auch in mods/log/hmi-ext.log)"
    ksh $XBIN/hmi-ext/$2 auto > $RUN/hmi-ext.out 2>&1
    hrc=$?
    cat $RUN/hmi-ext.out; { log "$1 rc=$hrc"; cat $RUN/hmi-ext.out; } >> $M/log/hmi-ext.log
    case $hrc in
    0)  mv -f $XSW/$1 $XSW/$1.done; log "HMI-Ext: fertig, Neustart noetig (Schalter umbenannt in $1.done)"
        # AUTO_REBOOT: am Ende von boot.sh automatisch neu starten, aber nur wenn der Schalter
        # wirklich umbenannt ist (sonst wuerde nach dem Neustart wieder installiert) und dieser
        # Start nicht selbst schon ein Auto-Neustart war.
        if [ -f $XSW/AUTO_REBOOT ] && [ ! -f $XSW/$1 ] && [ -z "$NO_AUTO_REBOOT" ] && [ -f $XBIN/reboot/reboot.sh ] && [ -x /extbin/apps/bin/VIPCmd ]; then
            REBOOT_PENDING=$1; screen hmi_reboot 30
        else
            screen $3 30
        fi ;;
    2)  mv -f $XSW/$1 $XSW/$1.done; log "HMI-Ext: schon aktuell, nichts geaendert ($1.done)" ;;
    *)  mv -f $XSW/$1 $XSW/$1.failed; log "HMI-Ext: FEHLER rc=$hrc, Schalter umbenannt in $1.failed"; screen hmi_fail 20; RC=1 ;;
    esac
    sync 2>/dev/null
}
# Automatisch aktualisieren (05.12.): ist die Erweiterung schon installiert (OEM-Sicherung da) und
# hat das Jar im Radio eine andere Groesse als das Jar auf der Karte, gilt das wie INSTALL_HMI_EXT.
# Grund: nach einem Kartenwechsel blieb sonst das alte Jar aktiv, wenn nur INSTALL_HMI_EXT.done auf der Karte lag.
if [ ! -f $XSW/INSTALL_HMI_EXT ] && [ ! -f $XSW/UNINSTALL_HMI_EXT ] && [ -f $XBIN/hmi-ext/sizes.txt ] \
   && [ -f /extbin/apps/hmi/HMI/config/oem/bundles.properties ] && [ ! -f $XSW/HMI_NO_AUTOUPDATE ]; then
    HJI=$(ls -l /extbin/apps/hmi/HMI/jar/TestInterface-H29.319.115.jar 2>/dev/null | awk '{print $5; exit}')
    HJK=$(awk -F= '$1=="NEW_JAR" {print $2}' < $XBIN/hmi-ext/sizes.txt)
    if [ -n "$HJI" ] && [ -n "$HJK" ] && [ "$HJI" != "$HJK" ]; then
        log "HMI-Ext: installiertes Jar $HJI B, Karte $HJK B -> automatisch aktualisieren"
        rm -f $XSW/INSTALL_HMI_EXT.done $XSW/INSTALL_HMI_EXT.failed; : > $XSW/INSTALL_HMI_EXT
    else
        log "HMI-Ext: installiertes Jar ${HJI:-?} B, Karte ${HJK:-?} B (aktuell)"
    fi
fi
if [ -f $XSW/UNINSTALL_HMI_EXT ] && [ -f $XBIN/hmi-ext/uninstall-hmi-ext.sh ]; then
    [ -f $XSW/INSTALL_HMI_EXT ] && { mv -f $XSW/INSTALL_HMI_EXT $XSW/INSTALL_HMI_EXT.skipped; log "HMI-Ext: INSTALL und UNINSTALL gleichzeitig: nur Deinstallation"; }
    hmi_switch UNINSTALL_HMI_EXT uninstall-hmi-ext.sh hmi_removed
elif [ -f $XSW/INSTALL_HMI_EXT ] && [ -f $XBIN/hmi-ext/install-hmi-ext.sh ]; then
    hmi_switch INSTALL_HMI_EXT install-hmi-ext.sh hmi_installed
fi

# ---------- CarPlay (CP1, mods/bin/cp) ----------
# Einmalig: INSTALL_CP_STARTER setzt den CarPlay-Starter an die Stelle von
# /extbin/apps/bin/CarPlay (Original als CarPlay.oem, keine AP-Datei). Der Starter laedt
# bei jedem CarPlay-Start die Dateien aus mods/bin/cp, wenn mods/config/schalter/ENABLE_CP existiert.
# UNINSTALL_CP_STARTER stellt das Original wieder her.
if [ -f $XSW/UNINSTALL_CP_STARTER ] && [ -f $XBIN/cp/uninstall-cp.sh ]; then
    log "CarPlay: UNINSTALL_CP_STARTER gefunden"
    ksh $XBIN/cp/uninstall-cp.sh
    mv -f $XSW/UNINSTALL_CP_STARTER $XSW/UNINSTALL_CP_STARTER.done
    rm -f $XSW/INSTALL_CP_STARTER
elif [ -f $XSW/INSTALL_CP_STARTER ] && [ -f $XBIN/cp/install-cp.sh ]; then
    log "CarPlay: INSTALL_CP_STARTER gefunden, starte Installer (Modus auto)"
    ksh $XBIN/cp/install-cp.sh auto
    case $? in
    0|2) mv -f $XSW/INSTALL_CP_STARTER $XSW/INSTALL_CP_STARTER.done; log "CarPlay: Starter installiert/aktuell (INSTALL_CP_STARTER.done)" ;;
    *)   mv -f $XSW/INSTALL_CP_STARTER $XSW/INSTALL_CP_STARTER.failed; log "CarPlay: Starter nicht installiert (INSTALL_CP_STARTER.failed)" ;;
    esac
fi
if [ -f /extbin/apps/bin/CarPlay.oem ]; then
    log "CarPlay: Starter aktiv, ENABLE_CP $( [ -f $XSW/ENABLE_CP ] && echo an || echo aus ), geladen: $(cat $RUN/cp/variant 2>/dev/null || echo 'noch nicht gestartet/OEM')"
fi

# ---------- AA-Mods-Menue im GEM (mods/bin/menu) ----------
# menu.sh als RAM-Kopie, GEM-Seite /ramdisk/sdmods/menu/zz_AA-Mods.esd erzeugen.
# Sichtbar im GEM erst nach einmaligem INSTALL_MENU (Link in /extbin/apps/GEM).
if [ -f $XBIN/menu/menu.sh ]; then
    mkdir -p $RUN/menu
    [ -s $RUN/card ] || echo "$SD" | awk '{printf "%s", $0}' > $RUN/card
    if cp $XBIN/menu/menu.sh $RUN/menu/menu.sh.part && chmod 755 $RUN/menu/menu.sh.part && mv -f $RUN/menu/menu.sh.part $RUN/menu/menu.sh; then
        # Variante im Link-Modus (ohne Starter schreibt niemand AndroidAuto.variant)
        if [ ! -f $XSW/ENABLE_AA ]; then echo OEM > $RUN/menu/running
        elif [ -n "$VAR" ] && [ ! -f $RUN/AndroidAuto.variant ] && [ -f $RUN/AndroidAuto ]; then echo "$VAR" > $RUN/menu/running
        fi
        ksh $RUN/menu/menu.sh gen && log "MENU: GEM-Seite erzeugt ($RUN/menu/zz_AA-Mods.esd)"
    else
        log "MENU: FEHLER menu.sh nicht nach $RUN/menu kopiert"
    fi
    if [ -f $XSW/UNINSTALL_MENU ]; then
        ksh $XBIN/menu/uninstall-menu.sh
        mv -f $XSW/UNINSTALL_MENU $XSW/UNINSTALL_MENU.done; rm -f $XSW/INSTALL_MENU
        log "MENU: GEM-Link entfernt (UNINSTALL_MENU.done)"
    elif [ -f $XSW/INSTALL_MENU ]; then
        ksh $XBIN/menu/install-menu.sh
        case $? in
        0|2) mv -f $XSW/INSTALL_MENU $XSW/INSTALL_MENU.done; log "MENU: im GEM eingerichtet (INSTALL_MENU.done)" ;;
        *)   mv -f $XSW/INSTALL_MENU $XSW/INSTALL_MENU.failed; log "MENU: Einrichtung fehlgeschlagen (INSTALL_MENU.failed)"; RC=1 ;;
        esac
    elif [ -f $XSW/INSTALL_MENU.done ]; then
        # schon eingerichtet: fehlende Links ergaenzen (z. B. GEM_PROD, ab 30.11.2026 18:55)
        ksh $XBIN/menu/install-menu.sh | awk '/OK angelegt|FEHLER/'
    fi
    ls -l /extbin/apps/GEM/zz_AA-Mods.esd /extbin/apps/GEM_PROD/zz_AA-Mods.esd 2>&1 | awk '{print "MENU: " $0}'
    sync 2>/dev/null
fi

# ---------- Touch-/HMI-Latenz-Messung (optional, mods/config/schalter/HMI_LAT = "[verzoegerung] [dauer]") ----------
# Nur lesend: CPU-Takt/-Last/Temperatur je Sekunde, CPU-Fresser, Thread-Prioritaeten (Issue #30).
if [ -f $XSW/HMI_LAT ] && [ -f $XBIN/hmilat/hmilat.sh ]; then
    HL=$(awk 'NR==1 {print $1, $2}' 2>/dev/null < $XSW/HMI_LAT)
    set -- $HL
    HL_WAIT=${1:-45}; HL_DUR=${2:-90}
    case "$HL_WAIT" in *[!0-9]*) HL_WAIT=45 ;; esac
    case "$HL_DUR" in dauer|0)
        log "HMI_LAT: Dauermessung ab ${HL_WAIT}s in Bloecken a 60 s, solange mods/config/schalter/HMI_LAT liegt (Log mods/log/hmilat.log)"
        ( sleep $HL_WAIT; log "HMI_LAT: Dauermessung startet jetzt" >>$M/log/boot.log; ksh $XBIN/hmilat/hmilat.sh loop 60; log "HMI_LAT: hmilat.sh beendet (rc=$?)" >>$M/log/boot.log ) </dev/null >>$M/log/hmilat.err 2>&1 & ;;
    *)  case "$HL_DUR" in *[!0-9]*) HL_DUR=90 ;; esac
        log "HMI_LAT: Messung startet in ${HL_WAIT}s, Dauer ${HL_DUR}s (Log mods/log/hmilat.log)"
        ( sleep $HL_WAIT; log "HMI_LAT: Messung startet jetzt" >>$M/log/boot.log; ksh $XBIN/hmilat/hmilat.sh run $HL_DUR boot-auto; log "HMI_LAT: hmilat.sh beendet (rc=$?)" >>$M/log/boot.log ) </dev/null >>$M/log/hmilat.err 2>&1 & ;;
    esac
fi

# ---------- Display-Aufloesungstest (optional, mods/config/schalter/RES_TEST = "<modus> [haltezeit]") ----------
if [ -f $XSW/RES_TEST ] && [ -f $M/restest/restest.sh ]; then
    RT=$(awk 'NR==1 {print $1, $2}' 2>/dev/null < $XSW/RES_TEST)
    set -- $RT
    RT_MODE=${1:-1}; RT_HOLD=${2:-30}
    log "RESTEST: Modus $RT_MODE, Haltezeit ${RT_HOLD}s, Start in 90 s (Log mods/log/restest.log)"
    ( sleep 90; ksh $M/restest/restest.sh $RT_MODE $RT_HOLD ) </dev/null >/dev/null 2>&1 &
fi

# ---------- vbench: Software-Decoder-Benchmark (optional, Schalter mods/config/schalter/RUN_VBENCH) ----------
# Einmaliger Lauf 90 s nach dem Start, Log mods/log/vbench.log. Der Schalter
# wird vom Skript selbst geloescht.
if [ -f $XSW/RUN_VBENCH ] && [ -f $M/vbench/vbench.sh ]; then
    log "VBENCH: Start in 90 s (Log mods/log/vbench.log, Dauer etwa 5 Minuten)"
    ( sleep 90; ksh $M/vbench/vbench.sh ) </dev/null >/dev/null 2>&1 &
fi

# ---------- Dropbear ----------
if [ -f $XSW/ENABLE_SSH ]; then
    if [ -f $M/bin/ssh/start-ssh.sh ]; then
        (
            MIB2SSH_RUN=$SSHRUN SSH_STACKS=wlan ksh $M/bin/ssh/start-ssh.sh
            # USB-Ethernet bekommt seine Adresse erst, wenn der Adapter steckt:
            # bis zu 10 Minuten alle 20 s erneut versuchen.
            i=0
            while [ $i -lt 30 ]; do
                if [ -f $SSHRUN/dropbear-eth.pid ] && kill -0 $(cat $SSHRUN/dropbear-eth.pid) 2>/dev/null; then
                    break
                fi
                MIB2SSH_RUN=$SSHRUN SSH_STACKS=eth ksh $M/bin/ssh/start-ssh.sh >$SSHRUN.eth-last.log 2>&1 && { cat $SSHRUN.eth-last.log; log "SSH: eth gestartet"; break; }
                [ $i -eq 0 ] && cat $SSHRUN.eth-last.log
                sleep 20
                i=$((i+1))
            done
        ) >>$M/log/ssh.log 2>&1 &
        log "SSH: Start im Hintergrund, Log mods/log/ssh.log und $SSHRUN/"
    else
        log "SSH: FEHLER $M/bin/ssh/start-ssh.sh fehlt"
        RC=1
    fi
else
    log "SSH: deaktiviert (mods/config/schalter/ENABLE_SSH fehlt)"
fi

# ---------- WLAN ohne Zuendung (mods/config/schalter/WLAN_NO_IGNITION) ----------
# Haelt Klemme S in den Daten von PhoneServer auf 1 (wlanhold, mods/bin/wlanign), nur RAM.
if [ -f $XSW/WLAN_NO_IGNITION ]; then
    if [ -f $XBIN/wlanign/wlanign.sh ]; then
        ksh $XBIN/wlanign/wlanign.sh --boot </dev/null >>$M/log/wlanign.log 2>&1
        log "WLAN ohne Zuendung: wird gesetzt, sobald PhoneServer laeuft (mods/log/wlanign.log)"
    else
        log "WLAN ohne Zuendung: FEHLER $XBIN/wlanign/wlanign.sh fehlt"
        RC=1
    fi
else
    log "WLAN ohne Zuendung: aus (mods/config/schalter/WLAN_NO_IGNITION fehlt)"
fi

# ---------- Bluetooth-Kopplung sichern (mods/config/schalter/BT_PERSIST) ----------
# PhoneServer haelt Kopplungen/Link-Keys und WLAN-Netze in der AP-Persistenz, die erst beim
# ordentlichen Ausschalten auf den eMMC kommt. btpers ruft das OEM-Werkzeug PersShell -f
# 3 min nach dem Start, nach AA-/BT-Ereignissen und alle 10 min auf und protokolliert die
# Persistenz vorher/nachher (mods/log/btpers.log, mods/log/pers-boot.*).
if [ -f $XSW/BT_PERSIST ]; then
    if [ -f $XBIN/btpers/btpers.sh ]; then
        ksh $XBIN/btpers/btpers.sh --boot </dev/null >/dev/null 2>&1 &
        log "BT_PERSIST: Kopplung wird regelmaessig gesichert (mods/log/btpers.log)"
    else
        log "BT_PERSIST: FEHLER $XBIN/btpers/btpers.sh fehlt"
        RC=1
    fi
else
    log "BT_PERSIST: aus (mods/config/schalter/BT_PERSIST fehlt)"
fi

# OEM-Statusbild: wird in ../delphi.sh unterdrueckt (HIDE_STATUS).

# Nachkontrolle nach 60 s und 180 s: laeuft AA, von wo, ist es abgestuerzt?
# head/tail gibt es auf dem Radio nicht ("cannot execute"): awk-Ersatz
first() { awk -v n="$1" 'NR<=n'; }
last()  { awk -v n="$1" '{a[NR%n]=$0} END{s=NR-n+1; if(s<1)s=1; for(i=s;i<=NR;i++) print a[i%n]}'; }
diag() {
    log "Nachkontrolle ($1): Paketstand=$PAKET AA-Variante=$(cat $RUN/AndroidAuto.variant 2>/dev/null || echo "$VAR (Link)") AndroidAuto=[$(pids_of AndroidAuto)] CarPlay=[$(pids_of CarPlay)]"
    pidin ar 2>/dev/null | grep -iE "androidauto|carplay|dropbear"
    log "pidin -p AndroidAuto arg:"; pidin -p AndroidAuto arg 2>&1
    log "pidin -p AndroidAuto mem:"; pidin -p AndroidAuto mem 2>&1 | first 20
    log "sloginfo (AndroidAuto/SIG*/crash, letzte 60):"
    sloginfo 2>/dev/null | grep -iE "androidauto|SIG[A-Z]+|fault|crash|core" | last 60
    # Core-Dateien des Hersteller-dumpers (/tmp) auf die Karte sichern (nicht beenden!)
    if ls /tmp/*.core >/dev/null 2>&1; then
        mkdir -p $M/log 2>/dev/null; cp /tmp/*.core $M/log/ 2>/dev/null
        log "Core-Dateien nach mods/log kopiert:"; ls -l $M/log/*.core 2>&1
    fi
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
    ls $M/log/*.core >/dev/null 2>&1 && { log "Core-Dumps mods/log:"; ls -l $M/log/*.core 2>&1; }
    if [ -d $RUN/media ]; then
        log "Medien (RC20) $RUN/media:"; ls -l $RUN/media 2>&1; cat $RUN/media/now.txt 2>&1
    fi
    for f in $M/log/profile.log $M/log/nav.log $M/log/phone.log $M/log/media.log $M/log/hmi-ext.log $M/log/crash.log $M/log/hmilat.log $M/log/aacar.log $XBIN/aa/*.log; do
        [ -f "$f" ] || continue
        ls -l "$f"
        last 20 < "$f"
    done
}
( sleep 60; diag "60 s"; log "Netz nach 60 s (WLAN/BT-Stack):"; SOCK=/dev/d_ugzzf ifconfig -a 2>&1
  sleep 120; diag "180 s" ) >>$M/log/boot.log 2>&1 &

# ---------- Waechter (WATCH): AA-Ausfaelle ohne Radio-Neustart erfassen ----------
# Alle 30 s: neue sloginfo-Zeilen (run fault, SIG*, Starting link), AA-PID-Wechsel und neue
# /tmp/*.core; jede Minute AA-Speicher und FreeMem (nur bei Aenderung > 256 KB). Schreibt nur bei Aenderungen nach mods/log/watch.log. Aus: Datei mods/config/schalter/WATCH loeschen.
if [ -f $XSW/WATCH ]; then
    ( WD=$RUN/watch; mkdir -p $WD 2>/dev/null; : > $WD/old
      LP=$(pids_of AndroidAuto)
      MC=0; LAT=0; LFK=0
      log "WATCH: gestartet, AA-PID [$LP]" >> $M/log/watch.log
      while [ -f $XSW/WATCH ]; do
          i=0; while [ $i -lt 6 ] && [ -f $XSW/WATCH ]; do sleep 5; core_sync $M/log/watch.log; i=$((i+1)); done
          sloginfo 2>/dev/null | grep -iE "run fault|SIGSEGV|SIGILL|SIGBUS|SIGABRT|Starting link" > $WD/new
          NEU=$(awk 'NR==FNR {s[$0]=1; next} !($0 in s)' $WD/old $WD/new)
          mv -f $WD/new $WD/old
          P=$(pids_of AndroidAuto)
          if [ -n "$NEU" ] || [ "$P" != "$LP" ]; then
              { log "WATCH: AA-PID [$LP] -> [$P]"; [ -n "$NEU" ] && echo "$NEU"
                [ "$P" != "$LP" ] && pidin ar 2>/dev/null | grep -iE "androidauto|dumper"; } >> $M/log/watch.log
              LP=$P
          fi
          # jede Minute: AA-Speicher (data + Summe stack) und freier System-RAM, nur bei Aenderung > 256 KB
          MC=$((MC+1))
          if [ $((MC % 2)) = 0 ]; then
              AM=$(pidin -p AndroidAuto mem 2>/dev/null | awk '
                  function kb(x, m) { sub(/\(.*/, "", x); m = 1/1024; if (x ~ /K$/) m = 1; if (x ~ /M$/) m = 1024; gsub(/[^0-9]/, "", x); return x * m }
                  $1 ~ /^[0-9]+$/ && $2 ~ /^[0-9]+$/ { if (p == "") { p = $1; d = kb($7) } if ($1 == p) s += kb($8) }
                  END { if (p != "") printf "%d %d %d", d + s, d, s }')
              FR=$(pidin info 2>/dev/null | awk 'match($0, /FreeMem:[0-9]+[A-Za-z]*\/[0-9]+[A-Za-z]*/) {
                  t = substr($0, RSTART + 8, RLENGTH - 8); v = t; sub(/\/.*/, "", v); n = v; gsub(/[^0-9]/, "", n)
                  m = 1/1024; if (v ~ /[Kk]/) m = 1; if (v ~ /[Mm]/) m = 1024; if (v ~ /[Gg]/) m = 1048576
                  printf "%d %s", n * m, t; exit }')
              set -- $AM 0 0 0; AT=$1; AD=$2; AS=$3
              set -- $FR 0 -; FK=$1; FT=$2
              DA=$((AT - LAT)); DF=$((FK - LFK))
              if [ $MC = 2 ] || [ ${DA#-} -gt 256 ] || [ ${DF#-} -gt 256 ]; then
                  log "MEM: AA ${AT}K (data ${AD}K + stack ${AS}K, ${DA}K), FreeMem $FT (${FK}K, ${DF}K)" >> $M/log/watch.log
                  LAT=$AT; LFK=$FK
              fi
          fi
      done ) </dev/null >/dev/null 2>&1 &
    log "WATCH: Waechter im Hintergrund (alle 30 s, mods/log/watch.log)"
fi

# ---------- Automatischer Neustart (AUTO_REBOOT, nach HMI-Installation) ----------
if [ -n "$REBOOT_PENDING" ]; then
    log "AUTO_REBOOT: Neustart in 10 s nach $REBOOT_PENDING (mods/log/reboot.log)"
    ( sleep 10; ksh $XBIN/reboot/reboot.sh "$REBOOT_PENDING" || screen hmi_installed 60 ) >>$M/log/boot.log 2>&1 &
fi

log "boot.sh Ende, rc=$RC"
exit $RC
