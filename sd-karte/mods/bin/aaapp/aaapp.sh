#!/bin/sh
# AA-Fahrzeug-App, Radio-Seite: WLAN-Bruecke aaappd starten/stoppen.
# Nur fluechtig: Programm in /ramdisk, Firewall-Regel nur im RAM.
#
#   ksh <Karte>/mods/aaapp/aaapp.sh start    aaappd auf dem WLAN-Stack + Firewall-Regel
#   ksh <Karte>/mods/aaapp/aaapp.sh stop     beenden, Regel entfernen
#   ksh <Karte>/mods/aaapp/aaapp.sh status   laeuft | aus, Port, letzte Werte
#   ksh <Karte>/mods/aaapp/aaapp.sh --boot   aus boot.sh (mods/ENABLE_AAAPP): wartet auf
#                                            den WLAN-Stack, startet, prueft alle 30 s
#
# Ablauf: Die Handy-App fragt per HTTP (Port 7313) aaappd. aaappd liest/schreibt
# nur Dateien in /ramdisk/sdmods/aaapp. Die Werte und Befehle macht die
# hmi-ext-Komponente aaapp in der Java-HMI (Schalter ENABLE_AAAPP oder on=1 in
# mods/aaapp.cfg). Kein Zugriff auf /etc, /extbin oder AP-geschuetzte Dateien.
#
# Bluetooth (pan=1 in mods/aaapp.cfg): Die hmi-ext-Komponente baut eine PAN-
# Verbindung zum Bluetooth-Tethering des Handys auf (Radio = PANU, Handy = NAP).
# Die Adresse kommt dann auf pan0, ebenfalls im WLAN/BT-Stack /dev/d_ugzzf, wo
# aaappd schon lauscht. Dieses Skript holt per dhcp.client eine Adresse auf pan0
# und meldet sie der Java-Seite ueber /ramdisk/sdmods/aaapp/pan.up.
#
# PAN-Patch (pan_patch=1 in mods/aaapp.cfg, Standard aus): Das Radio-Bluetooth
# kennt ab Werk kein PAN (PhoneServer meldet nur HFP+A2DP). pspatch schreibt NUR
# in den Speicher des laufenden PhoneServer (/proc/<pid>/as) und schaltet dort
# PAN frei; keine Datei wird geaendert, nach einem Neustart ist alles original.
# Vor jedem Schreiben prueft pspatch Firmware-Signatur und Original-Bytes.
# Danach stoesst die hmi-ext-Komponente (Befehl bt_reconf) die Neukonfiguration
# der Bluetooth-Dienste an. Details: features/aa-carapp/README-DE.md.
#
# Firewall: PhoneServer laedt pf mit "block in ... from ! 192.168.1.0/24".
# Im Radio-Hotspot ist das Handy 192.168.1.x (erlaubt). Fuer Handy-Hotspot
# oder Heim-WLAN setzt dieses Skript davor genau eine Regel fuer Port 7313
# (pfctl -R, nur Filterregeln, nur RAM; wie ssh-fw.sh).

case "$0" in */*) D=${0%/*} ;; *) D=. ;; esac
case "$D" in /*) ;; *) D=$(pwd)/$D ;; esac
RUN=/ramdisk/sdmods/aaapp
PORT=7313
BEACON=7314
WSTACK=/dev/d_ugzzf
PFDEV=$WSTACK/dev/pf
PAT="pass in quick on wlan0 proto tcp from any to any port = $PORT flags S/SA keep state"
RULE="pass in quick on wlan0 proto tcp from any to any port $PORT flags S/SA keep state"

log() { echo "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) [aaapp] $*"; }

PFCTL=""
for p in /usr/sbin/pfctl /sbin/pfctl /proc/boot/pfctl /extbin/apps/usr/sbin/pfctl /extbin/apps/bin/pfctl; do
    [ -x "$p" ] && { PFCTL=$p; break; }
done

running() { [ -f $RUN/aaappd.pid ] && kill -0 $(cat $RUN/aaappd.pid) 2>/dev/null; }

DHCPC=""
for p in /extbin/apps/usr/bin/dhcp.client /usr/sbin/dhcp.client /sbin/dhcp.client; do
    [ -x "$p" ] && { DHCPC=$p; break; }
done
IFC=/extbin/apps/usr/bin/ifconfig; [ -x $IFC ] || IFC=ifconfig

pan_ip() { SOCK=$WSTACK $IFC pan0 2>/dev/null | awk '$1 == "inet" { print $2; exit }'; }
# Link = pan0 meldet RUNNING oder Java hat gerade PAN angefragt (pan.req); pan0 existiert sonst immer als 0.0.0.0
pan_link() { SOCK=$WSTACK $IFC pan0 2>/dev/null | awk '/RUNNING/ { f = 1 } END { exit !f }' || [ -f $RUN/pan.req ]; }
# pan0 beobachten: Adresse -> pan.up (fuer Java), Link ohne Adresse -> DHCP einmal je Link
pan_watch() {
    ip=$(pan_ip)
    if [ -n "$ip" ] && [ "$ip" != "0.0.0.0" ]; then
        [ "$(cat $RUN/pan.up 2>/dev/null)" = "$ip" ] || { echo $ip > $RUN/pan.up; log "Bluetooth-PAN aktiv: Radio $ip (pan0)"; }
        return 0
    fi
    [ -f $RUN/pan.up ] && { rm -f $RUN/pan.up; log "Bluetooth-PAN weg"; }
    if pan_link && [ -n "$DHCPC" ] && ! { [ -f $RUN/dhcp.pid ] && kill -0 $(cat $RUN/dhcp.pid) 2>/dev/null; }; then
        SOCK=$WSTACK $DHCPC -i pan0 >>$RUN/dhcp.log 2>&1 &
        echo $! > $RUN/dhcp.pid
        log "pan0 ohne Adresse: dhcp.client gestartet"
        rm -f $RUN/pan.req
    fi
}

fw_rules() { $PFCTL -p $PFDEV -sr 2>/dev/null; }
fw_on() {
    [ -n "$PFCTL" ] && [ -e $PFDEV ] || return 0
    fw_rules | grep -q "$PAT" && return 0
    fw_rules > $RUN/pf.active
    [ -s $RUN/pf.active ] || return 0
    awk -v r="$RULE" '!done && $1 != "scrub" { print r; done = 1 } { print } END { if (!done) print r }' \
        $RUN/pf.active > $RUN/pf.app
    if $PFCTL -p $PFDEV -R -f $RUN/pf.app >$RUN/pf.err 2>&1; then
        log "Port $PORT in der WLAN-Firewall geoeffnet (nur RAM)"
    else
        log "Firewall-Regel nicht gesetzt (OEM-Regeln bleiben):"; cat $RUN/pf.err
    fi
}
fw_off() {
    [ -n "$PFCTL" ] && [ -e $PFDEV ] || return 0
    fw_rules | grep -q "$PAT" || return 0
    fw_rules | grep -v "$PAT" > $RUN/pf.oem
    $PFCTL -p $PFDEV -R -f $RUN/pf.oem && log "Firewall-Regel entfernt"
}

patch_run() {
    mkdir -p $RUN 2>/dev/null
    cp -f $D/pspatch $RUN/pspatch 2>/dev/null && chmod 755 $RUN/pspatch
    [ -x $RUN/pspatch ] || { echo "FEHLER: $D/pspatch fehlt"; return 1; }
    $RUN/pspatch "$@"
}
# Befehl an die hmi-ext-Komponente (gleiche Datei wie aaappd, Antwort in res.txt)
java_cmd() { echo "sh$$ $1" > $RUN/cmd.tmp && mv -f $RUN/cmd.tmp $RUN/cmd.txt; }
# P2 = Debug-Breakpoint im PhoneServer (pspatch hook, laeuft im Hintergrund). Code wird
# nicht mehr geschrieben: procfs lehnt Schreiben in den Code ab ('Server fault on msg pass').
hook_running() { [ -f $RUN/hook.pid ] && kill -0 $(cat $RUN/hook.pid) 2>/dev/null; }
hook_start() {
    hook_running && return 0
    patch_run check >/dev/null || { echo "FEHLER Firmware/PhoneServer passt nicht - kein Hook"; return 1; }
    : > $RUN/hook.log
    $RUN/pspatch hook >> $RUN/hook.log 2>&1 &
    echo $! > $RUN/hook.pid
    i=0; while [ $i -lt 5 ] && ! grep -q "aktiv:" $RUN/hook.log 2>/dev/null; do sleep 1; i=$((i+1)); done
    cat $RUN/hook.log
    grep -q "aktiv:" $RUN/hook.log 2>/dev/null && hook_running
}
hook_stop() {
    hook_running || return 0
    kill $(cat $RUN/hook.pid) 2>/dev/null
    i=0; while [ $i -lt 5 ] && hook_running; do sleep 1; i=$((i+1)); done
    rm -f $RUN/hook.pid
    awk '/beendet/' < $RUN/hook.log
}
# Hook-Meldungen (Treffer) ins aaapp-Log uebernehmen
hook_sync() {
    [ -f $RUN/hook.log ] || return 0
    n=$(awk 'END { print NR }' < $RUN/hook.log); o=$(cat $RUN/hook.seen 2>/dev/null); o=${o:-0}
    [ "$n" -gt "$o" ] 2>/dev/null && { awk -v o=$o 'NR > o' < $RUN/hook.log; echo $n > $RUN/hook.seen; }
}
patch_apply() {
    if ! hook_start; then
        echo "P2-Hook nicht moeglich: PAN-Patch bis zum naechsten Start aus (nichts geaendert)"
        hook_stop
        : > $RUN/patch.gaveup
        return 1
    fi
    out=$(patch_run apply); rc=$?
    echo "$out"
    if [ $rc -eq 0 ] && ! echo "$out" | grep -q "hinweis=enabledFunctions"; then
        java_cmd bt_reconf
        echo "Bluetooth-Dienste werden neu konfiguriert (hmi-ext, Antwort in res.txt / hmi-ext.log)"
        touch $RUN/patch.done
        return 0
    fi
    hook_stop
    return 1
}
patch_undo() { hook_stop; patch_run undo; rm -f $RUN/patch.done; }

app_start() {
    mkdir -p $RUN 2>/dev/null
    if running; then fw_on; return 0; fi
    [ -e $WSTACK ] || { log "WLAN-Stack $WSTACK fehlt (WLAN aus?)"; return 1; }
    cp -f $D/aaappd $RUN/aaappd 2>/dev/null && chmod 755 $RUN/aaappd
    [ -x $RUN/aaappd ] || { log "FEHLER: $D/aaappd fehlt"; return 1; }
    # -l: Logs der Karte (mods/log) fuer die App, -m: GEM-Menue-Skript (RAM-Kopie) fuer die Seite AA-Mods
    SOCK=$WSTACK $RUN/aaappd -p $PORT -b $BEACON -d $RUN -l ${D%/*}/log -m /ramdisk/sdmods/menu/menu.sh >>$RUN/aaappd.log 2>&1 &
    echo $! > $RUN/aaappd.pid
    sleep 1
    if running; then
        log "aaappd laeuft (PID $(cat $RUN/aaappd.pid), Port $PORT, Beacon $BEACON)"
        fw_on
    else
        log "aaappd beendet sich sofort:"; cat $RUN/aaappd.log
        return 1
    fi
}

app_stop() {
    hook_stop
    if running; then kill $(cat $RUN/aaappd.pid) 2>/dev/null; log "aaappd beendet"; fi
    rm -f $RUN/aaappd.pid $RUN/loop.pid
    fw_off
}

case "$1" in
    start) app_start ;;
    stop) app_stop ;;
    status)
        if running; then echo "laeuft (Port $PORT)"; else echo "aus"; fi
        ip=$(pan_ip); echo "Bluetooth-PAN (pan0): ${ip:-keine Adresse}"
        W=$(SOCK=$WSTACK $IFC wlan0 2>/dev/null | awk '$1 == "inet" { print $2; exit }'); echo "WLAN (wlan0): ${W:-keine Adresse}"
        [ -f $RUN/values.txt ] && awk -F= '$1 == "ts" || $1 == "aacar" || $1 == "v.oil" || $1 == "bt.radio" || $1 == "bt.profiles" || $1 == "pan.last" { print } $1 == "bt.hint" { print "HINWEIS: " substr($0, 9) }' $RUN/values.txt || echo "keine Werte (hmi-ext aaapp aus oder HMI-Erweiterung nicht installiert)"
        ;;
    --boot)
        mkdir -p $RUN 2>/dev/null
        echo $$ > $RUN/loop.pid
        i=0
        while [ "$(cat $RUN/loop.pid 2>/dev/null)" = "$$" ]; do
            if [ -e $WSTACK ]; then
                running || app_start
                # PhoneServer laedt pf bei jedem WLAN-Wechsel neu: Regel alle 30 s pruefen
                fw_on
                pan_watch; hook_sync
                if [ ! -f $RUN/patch.done ] && [ ! -f $RUN/patch.gaveup ] && grep -q "^pan_patch=1" $D/../aaapp.cfg 2>/dev/null; then
                    # erst wenn Bluetooth laeuft (enabledFunctions gesetzt); hoechstens 3 Versuche,
                    # danach aufgeben (nicht dauerhaft in den BT-Server schreiben)
                    pt=$((${pt:-0}+1))
                    if [ $pt -le 3 ]; then
                        log "PAN-Patch Versuch $pt von 3:"
                        patch_apply && log "PAN-Patch angewendet"
                    fi
                    if [ $pt -eq 3 ] && [ ! -f $RUN/patch.done ]; then
                        log "PAN-Patch: 3 Fehlversuche, gebe auf bis zum naechsten Radiostart"
                        : > $RUN/patch.gaveup
                    fi
                fi
            elif [ $i -eq 0 ]; then
                log "warte auf WLAN-Stack $WSTACK"
            fi
            i=$((i+1))
            # mit pan=1 oefter schauen, damit die App nach dem Verbinden schnell Werte bekommt
            if grep -q "^pan=1" $D/../aaapp.cfg 2>/dev/null; then sleep 10; else sleep 30; fi
        done
        ;;
    pan) pan_watch; ip=$(pan_ip); echo "pan0: ${ip:-keine Adresse}" ;;
    patch_check) patch_run check ;;
    patch_probe) patch_run probe ;;
    patch_apply) patch_apply ;;
    patch_undo) patch_undo; java_cmd bt_reconf ;;
    *) echo "aaapp.sh start|stop|status|pan|patch_check|patch_probe|patch_apply|patch_undo|--boot" ;;
esac
