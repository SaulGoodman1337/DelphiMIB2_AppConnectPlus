#!/bin/sh
# Schreibt die Netzwerkdaten des Radios auf die SD-Karte, damit man ohne
# Telnet sieht, unter welcher IP SSH erreichbar ist (und die MAC von wlan0).
#
#   ksh <Karte>/ssh/netinfo.sh          einmal schreiben
#   ksh <Karte>/ssh/netinfo.sh --loop   alle 30 s neu schreiben, 15 Minuten lang
#
# Ziel: <Karte>/mods/log/net.txt, ohne mods/log: <Karte>/ssh/net.txt.
# Die Kartenwurzel kommt aus /ramdisk/sdmods/card (SD-Image), sonst aus dem
# Ordner dieses Skripts. Nur Lesebefehle, nichts am System wird geaendert.

case "$0" in */*) SD=${0%/*} ;; *) SD=. ;; esac
case "$SD" in /*) ;; *) SD=$(pwd)/$SD ;; esac
CARD=$(cat /ramdisk/sdmods/card 2>/dev/null)
[ -n "$CARD" ] && [ -d "$CARD" ] || CARD=${SD%/*}
if [ -d "$CARD/mods/log" ]; then OUT=$CARD/mods/log/net.txt; else OUT=$SD/net.txt; fi
RUN=${MIB2SSH_RUN:-/ramdisk/mib2ssh}
WSTACK=/dev/d_ugzzf

# IPv4 je Interface: "name ip"
addrs() {
    awk '/^[^ \t]/ { ifc = $1; sub(":$", "", ifc) }
         /inet / { print ifc, $2 }'
}

snapshot() {
    W=$(SOCK=$WSTACK ifconfig -a 2>&1)
    E=$( (unset SOCK; ifconfig -a) 2>&1)
    {
        echo "=== Netzwerk des Radios, $(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) ==="
        echo
        echo "--- Kurzfassung ---"
        WIP=$(echo "$W" | addrs | awk '$1=="wlan0"{print $2; exit}')
        WMAC=$(echo "$W" | awk '/^wlan0/{f=1} f && /address:/{print $2; exit}')
        if [ -n "$WIP" ]; then
            echo "SSH ueber WLAN:   ssh root@$WIP"
        else
            echo "wlan0 hat noch keine IPv4-Adresse (Hotspot aus oder nicht verbunden)."
        fi
        [ -n "$WMAC" ] && echo "MAC von wlan0:    $WMAC"
        echo "$W" | addrs | awk '$1!="wlan0" && $1!~/^lo/ {print "WLAN/BT-Stack:    " $1 " " $2}'
        echo "$E" | addrs | awk '$1!~/^(lo|ppp)/ {print "USB-Ethernet:     " $1 " " $2 "   ->  ssh root@" $2}'
        for n in wlan eth; do
            if [ -f $RUN/dropbear-$n.pid ] && kill -0 $(cat $RUN/dropbear-$n.pid) 2>/dev/null; then
                echo "Dropbear $n:     laeuft (PID $(cat $RUN/dropbear-$n.pid))"
            else
                echo "Dropbear $n:     laeuft nicht"
            fi
        done
        if [ -f "$SD/ssh-fw.sh" ]; then
            if ksh "$SD/ssh-fw.sh" --show 2>/dev/null | grep -Eq "pass in quick on wlan0 proto tcp .*port = [^ ]+ flags S/SA keep state"; then
                echo "WLAN-Firewall:    SSH-Port offen"
            else
                echo "WLAN-Firewall:    SSH-Port NICHT offen (nur 192.168.1.0/24 kommt durch)"
            fi
        fi
        echo
        echo "--- WLAN/BT-Stack (SOCK=$WSTACK) ifconfig -a ---"
        echo "$W"
        echo
        echo "--- Standard-Stack (USB-Ethernet) ifconfig -a ---"
        echo "$E"
        echo
        echo "--- Hotspot-Clients (dhcpd-Leases) ---"
        if [ -f /ramdisk/dhcpd.leases ]; then
            awk '/^lease /{ip=$2} /hardware ethernet/{mac=$3; sub(";","",mac)} /client-hostname/{h=$2; gsub(/[";]/,"",h)} /^}/{if(ip!="") print ip, mac, h; ip=mac=h=""}' /ramdisk/dhcpd.leases
        else
            echo "(keine /ramdisk/dhcpd.leases)"
        fi
        echo
        echo "--- WLAN-Firewall (pfctl -sr auf /dev/d_ugzzf) ---"
        # kein head auf dem Radio, daher awk
        [ -f "$SD/ssh-fw.sh" ] && ksh "$SD/ssh-fw.sh" --show 2>&1 | awk 'NR <= 60'
        if [ -s $RUN/pf.err ]; then
            echo "--- letzter pfctl-Fehler ($RUN/pf.err) ---"
            awk 'NR <= 20' $RUN/pf.err
        fi
        echo
        echo "--- Lauschende Sockets WLAN/BT-Stack ---"
        SOCK=$WSTACK netstat -an 2>&1 | grep -i listen
        echo "--- Lauschende Sockets Standard-Stack ---"
        (unset SOCK; netstat -an) 2>&1 | grep -i listen
    } > "$OUT.tmp" 2>&1
    mv -f "$OUT.tmp" "$OUT" 2>/dev/null || cp "$OUT.tmp" "$OUT"
}

if [ "$1" = "--loop" ]; then
    if [ -f $RUN/netinfo.pid ] && kill -0 $(cat $RUN/netinfo.pid) 2>/dev/null; then
        exit 0
    fi
    mkdir -p $RUN 2>/dev/null
    echo $$ > $RUN/netinfo.pid
    # stop-ssh.sh loescht die PID-Datei; die Schleife prueft das alle 5 s,
    # weil manche ksh ein SIGTERM erst nach dem laufenden sleep zustellen.
    mine() { [ "$(cat $RUN/netinfo.pid 2>/dev/null)" = "$$" ]; }
    i=0
    while [ $i -lt 180 ] && mine; do
        [ $((i % 6)) -eq 0 ] && { snapshot; sync 2>/dev/null; }
        i=$((i+1))
        sleep 5
    done
    mine && rm -f $RUN/netinfo.pid
else
    snapshot
    sync 2>/dev/null
    echo "[mib2ssh] Netzwerkdaten geschrieben: $OUT"
fi
