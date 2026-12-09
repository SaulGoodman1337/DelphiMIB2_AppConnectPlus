#!/bin/sh
# WLAN-Direktverbindung fuer AppConnect+ (ab App 1.0.2): aaappd v3 auf dem
# WLAN-Stack des Radios starten, solange das Radio Client im aa-proxy-WLAN ist.
# Nur fluechtig: Programm-Kopie in /ramdisk, Firewall-Regeln nur im RAM.
# Keine AP-geschuetzte Datei wird beruehrt (/etc, /extbin, /proc/boot bleiben unveraendert).
#
#   sh <Karte>/mods/bin/wlan/wlan.sh --boot    aus boot.sh, wenn mods/config/schalter/WLAN_DIREKT
#                                               existiert: wartet auf den WLAN-Stack, startet
#                                               aaappd, prueft alle 30 s (Prozess + Firewall)
#   sh <Karte>/mods/bin/wlan/wlan.sh start|stop|status
#
# aaappd schreibt alle 5 s /ramdisk/sdmods/aaapp/wlan.txt ("ip=<adresse> rport=7315 ...").
# Die App liest die Datei durch den AA-Tunnel und verbindet sich dann direkt per TCP
# (Port 7315, gleiches Dateiprotokoll wie der Tunnel). Ohne Adresse oder bei Abbruch
# bleibt/faellt die App automatisch auf den Tunnel zurueck.
#
# Firewall: PhoneServer laedt pf mit "block in ... from ! 192.168.1.0/24". Das
# aa-proxy-WLAN ist 10.0.0.x, darum setzt das Skript vor die OEM-Regeln je eine
# Regel fuer Port 7313 (HTTP) und 7315 (Direktverbindung), pfctl -R, nur RAM.
# PhoneServer laedt pf bei jedem WLAN-Wechsel neu: Regeln alle 30 s pruefen.
# Log: <Karte>/mods/log/wlan.log
# Ab 07.12.2026 (WLAN_AUTO): die HMI-Komponente aawlan verbindet das Radio mit dem
# Local-Only-Hotspot der App (Zugangsdaten ueber den Tunnel) und legt danach
# /ramdisk/sdmods/aaapp/wlan.kick an; die Schleife prueft dann sofort statt nach 30 s.

case "$0" in */*) D=${0%/*} ;; *) D=. ;; esac
case "$D" in /*) ;; *) D=$(pwd)/$D ;; esac
SDM=${D%/bin/wlan}
LOG=$SDM/log/wlan.log
RUN=/ramdisk/sdmods/aaapp
PORT=7313
RPORT=7315
WSTACK=/dev/d_ugzzf
PFDEV=$WSTACK/dev/pf

log() { echo "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) [wlan] $*" >> $LOG; }

PFCTL=""
# wie ssh-fw.sh: zuerst PATH (Befund 03.12.: ohne "command -v" fand wlan.sh pfctl nicht,
# die Ports blieben zu und die App erreichte das Radio nicht)
for p in $(command -v pfctl 2>/dev/null) /usr/sbin/pfctl /sbin/pfctl /proc/boot/pfctl /extbin/apps/usr/sbin/pfctl /extbin/apps/bin/pfctl; do
    [ -x "$p" ] && { PFCTL=$p; break; }
done
IFC=/extbin/apps/usr/bin/ifconfig; [ -x $IFC ] || IFC=ifconfig

running() { [ -f $RUN/aaappd.pid ] && kill -0 $(cat $RUN/aaappd.pid) 2>/dev/null; }

fw_rules() { $PFCTL -p $PFDEV -sr 2>/dev/null; }
# pfctl -sr zeigt "port = 7313"
fw_has() { fw_rules | grep -q "port = $1 flags S/SA keep state"; }
FWWARN=""
fw_warn() { [ "$FWWARN" = "$1" ] || { log "$1"; FWWARN=$1; }; }
fw_on() {
    [ -n "$PFCTL" ] || { fw_warn "FEHLER: pfctl nicht gefunden, Ports $PORT/$RPORT bleiben in der WLAN-Firewall zu"; return 1; }
    [ -e $PFDEV ] || { fw_warn "$PFDEV fehlt (WLAN-Stack nicht aktiv?)"; return 1; }
    fw_has $PORT && fw_has $RPORT && return 0
    fw_rules | grep -v -e "port = $PORT flags S/SA" -e "port = $RPORT flags S/SA" > $RUN/pf.active
    [ -s $RUN/pf.active ] || return 0
    awk -v a="pass in quick proto tcp from any to any port $PORT flags S/SA keep state" \
        -v b="pass in quick proto tcp from any to any port $RPORT flags S/SA keep state" \
        '!done && $1 != "scrub" { print a; print b; done = 1 } { print } END { if (!done) { print a; print b } }' \
        < $RUN/pf.active > $RUN/pf.app
    if $PFCTL -p $PFDEV -R -f $RUN/pf.app >$RUN/pf.err 2>&1 && fw_has $PORT && fw_has $RPORT; then
        log "Ports $PORT und $RPORT in der WLAN-Firewall geoeffnet (nur RAM, pfctl $PFCTL)"
    else
        log "Firewall-Regeln nicht gesetzt (OEM-Regeln bleiben): $(cat $RUN/pf.err)"
    fi
}
fw_off() {
    [ -n "$PFCTL" ] && [ -e $PFDEV ] || return 0
    fw_has $PORT || fw_has $RPORT || return 0
    fw_rules | grep -v -e "port = $PORT flags S/SA" -e "port = $RPORT flags S/SA" > $RUN/pf.oem
    $PFCTL -p $PFDEV -R -f $RUN/pf.oem && log "Firewall-Regeln entfernt"
}

app_start() {
    mkdir -p $RUN 2>/dev/null
    if running; then fw_on; return 0; fi
    [ -e $WSTACK ] || { log "WLAN-Stack $WSTACK fehlt (WLAN aus?)"; return 1; }
    cp -f $D/aaappd $RUN/aaappd 2>/dev/null && chmod 755 $RUN/aaappd
    [ -x $RUN/aaappd ] || { log "FEHLER: $D/aaappd fehlt"; return 1; }
    SOCK=$WSTACK $RUN/aaappd -p $PORT -r $RPORT -b 7314 -d $RUN -l $SDM/log -m /ramdisk/sdmods/menu/menu.sh >>$RUN/aaappd.log 2>&1 &
    echo $! > $RUN/aaappd.pid
    sleep 1
    if running; then
        log "aaappd 3 laeuft (PID $(cat $RUN/aaappd.pid), HTTP $PORT, direkt $RPORT)"
        fw_on
    else
        log "aaappd beendet sich sofort: $(cat $RUN/aaappd.log)"
        return 1
    fi
}

app_stop() {
    if running; then kill $(cat $RUN/aaappd.pid) 2>/dev/null; log "aaappd beendet"; fi
    rm -f $RUN/aaappd.pid $RUN/wlanloop.pid $RUN/wlan.txt
    fw_off
}

case "$1" in
    start) app_start ;;
    stop) app_stop ;;
    status)
        if running; then echo "aaappd laeuft (HTTP $PORT, direkt $RPORT)"; else echo "aaappd aus"; fi
        cat $RUN/wlan.txt 2>/dev/null || echo "keine wlan.txt"
        SOCK=$WSTACK $IFC -a 2>/dev/null | awk '$1 == "inet" { print "Adresse: " $2 }'
        ;;
    --boot)
        mkdir -p $RUN 2>/dev/null
        echo $$ > $RUN/wlanloop.pid
        i=0; lastip=""
        while [ "$(cat $RUN/wlanloop.pid 2>/dev/null)" = "$$" ]; do
            if [ -e $WSTACK ]; then
                running || app_start
                fw_on
                ip=$(awk '{ print $1 }' < $RUN/wlan.txt 2>/dev/null)
                [ "$ip" = "$lastip" ] || { log "WLAN-Adressen: ${ip:-keine}"; lastip=$ip; }
            elif [ $i -eq 0 ]; then
                log "warte auf WLAN-Stack $WSTACK"
            fi
            i=$((i+1))
            # 30 s warten, aber sofort weiter, wenn die HMI-Komponente aawlan (WLAN_AUTO) gerade
            # ein Netz verbunden hat (wlan.kick): dann gleich aaappd/Firewall pruefen.
            # Nach einem Kick bis 60 s lang alle 2 s pruefen, bis die Adresse da ist: Logs 09.12. zeigten
            # Kick 08:09:21, Adresse erst im naechsten 30-s-Durchlauf 08:09:52 (App verbunden 08:10:17).
            k=0; lim=15
            case "$ip" in ""|ip=) noip=1 ;; *) noip=0 ;; esac   # wlan.txt: "ip=" ohne Adresse
            [ "${fast:-0}" -gt 0 ] && [ $noip = 1 ] && { lim=1; fast=$((fast-1)); }
            [ $noip = 0 ] && fast=0
            while [ $k -lt $lim ] && [ ! -f $RUN/wlan.kick ]; do sleep 2; k=$((k+1)); done
            [ -f $RUN/wlan.kick ] && { rm -f $RUN/wlan.kick; fast=30; log "aawlan: neues WLAN verbunden, pruefe sofort (danach alle 2 s bis zur Adresse)"; }
        done
        ;;
    *) echo "wlan.sh start|stop|status|--boot" ;;
esac
