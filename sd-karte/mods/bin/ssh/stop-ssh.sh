#!/bin/sh
# Stoppt alle Dropbear-Instanzen (wlan, eth). Bestehende Sitzungen laufen als
# eigene Prozesse weiter, bis sie enden.
RUN=${MIB2SSH_RUN:-/ramdisk/mib2ssh}
found=0
for pidf in $RUN/dropbear-*.pid $RUN/dropbear.pid; do
    [ -f "$pidf" ] || continue
    found=1
    name=${pidf##*/}
    if kill $(cat "$pidf") 2>/dev/null; then
        echo "[mib2ssh] gestoppt: $name"
    else
        echo "[mib2ssh] lief nicht: $name"
    fi
    rm -f "$pidf"
done
# Firewall-Schleife beenden und SSH-Regel wieder entfernen
if [ -f $RUN/ssh-fw.pid ]; then
    kill $(cat $RUN/ssh-fw.pid) 2>/dev/null
    rm -f $RUN/ssh-fw.pid
fi
case "$0" in */*) SD=${0%/*} ;; *) SD=. ;; esac
[ -f "$SD/ssh-fw.sh" ] && MIB2SSH_RUN=$RUN ksh "$SD/ssh-fw.sh" --remove
if [ -f $RUN/netinfo.pid ]; then
    kill $(cat $RUN/netinfo.pid) 2>/dev/null
    rm -f $RUN/netinfo.pid
fi
[ $found -eq 1 ] || echo "[mib2ssh] keine PID-Datei, laeuft vermutlich nicht"
