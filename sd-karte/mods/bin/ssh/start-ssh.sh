#!/bin/sh
# Dropbear SSH fuer MIB2 Delphi (MST2_EU_VW_P0876D), WLAN und USB-Ethernet, fluechtig.
# Start aus der Telnet-Shell:  ksh /sdc1/ssh/start-ssh.sh
# Aendert nichts im Flash. Nach einem Neustart des Radios ist SSH wieder aus.
#
# Das Radio hat getrennte Netzwerk-Stacks (io-pkt-Instanzen). Ein Prozess
# lauscht immer nur auf einem davon, deshalb laeuft je Stack eine Instanz:
#   wlan  SOCK=/dev/d_ugzzf  wlan0, wlan1, pan0 (Hotspot, BT-PAN)
#   eth   Standard-Stack     USB-Ethernet
#
# Optionen (Umgebungsvariablen):
#   SSH_PORT=22          TCP-Port (beide Instanzen)
#   SSH_STACKS=wlan,eth  welche Instanzen starten (wlan, eth oder beide)
#   SSH_BIND=any         WLAN: any = Wildcard auf dem WLAN/BT-Stack (Standard),
#                              wlan0 = nur die aktuelle wlan0-Adresse
#   SSH_FW=1             1 = SSH-Port in der WLAN-Firewall (pf) im RAM oeffnen (Standard), 0 = nicht
#   SSH_ETH_BIND=auto    USB-Ethernet: auto = alle IPv4-Adressen des Standard-
#                        Stacks ausser lo0 und ppp* (Standard), any = Wildcard

case "$0" in */*) SD=${0%/*} ;; *) SD=. ;; esac
case "$SD" in /*) ;; *) SD=$(pwd)/$SD ;; esac
# /tmp ist /dev/shmem: dort lassen sich keine Ordner anlegen (am Radio geprueft).
# /ramdisk legt /etc/rc beim Boot an, gleicher Ort wie beim SD-Overlay.
RUN=${MIB2SSH_RUN:-/ramdisk/mib2ssh}
WSTACK=/dev/d_ugzzf
PORT=${SSH_PORT:-22}
STACKS=${SSH_STACKS:-wlan,eth}
BIND=${SSH_BIND:-any}
ETHBIND=${SSH_ETH_BIND:-auto}

log() { echo "[mib2ssh] $*"; }
running() { [ -f $RUN/dropbear-$1.pid ] && kill -0 $(cat $RUN/dropbear-$1.pid) 2>/dev/null; }

for f in dropbear dropbearkey scp password; do
    [ -f "$SD/$f" ] || { log "FEHLT: $SD/$f"; exit 1; }
done

[ -d ${RUN%/*} ] || { log "${RUN%/*} fehlt (RAM-Disk nicht gemountet?)"; exit 1; }

# Binaries in die RAM-Disk kopieren: SD kann danach gezogen werden, FAT-Rechte egal.
mkdir -p $RUN || exit 1
if ! running wlan && ! running eth; then
    for f in dropbear dropbearkey scp; do
        cp "$SD/$f" $RUN/$f && chmod 755 $RUN/$f || { log "Kopieren von $f fehlgeschlagen"; exit 1; }
    done
    cp "$SD/password" $RUN/password && chmod 600 $RUN/password
fi

# Host-Key: einmal erzeugen, auf der SD aufbewahren (fester Fingerprint).
if [ ! -s "$SD/hostkey_ed25519" ]; then
    log "erzeuge Host-Key (einmalig) ..."
    rm -f $RUN/hostkey_ed25519
    $RUN/dropbearkey -t ed25519 -f $RUN/hostkey_ed25519 || { log "dropbearkey fehlgeschlagen"; exit 1; }
    cp $RUN/hostkey_ed25519 "$SD/hostkey_ed25519"
fi
cp "$SD/hostkey_ed25519" $RUN/hostkey_ed25519 && chmod 600 $RUN/hostkey_ed25519
$RUN/dropbearkey -y -f $RUN/hostkey_ed25519 | grep -i fingerprint

# start_instance <name> <SOCK oder leer> <-p Argumente ...>
start_instance() {
    name=$1; sock=$2; shift 2
    if running $name; then
        log "$name laeuft bereits (PID $(cat $RUN/dropbear-$name.pid))"
        return 0
    fi
    rm -f $RUN/dropbear-$name.pid
    if [ -n "$sock" ]; then
        # Dropbear loescht SOCK nach dem Binden, Login-Shells nutzen den Standard-Stack.
        SOCK=$sock $RUN/dropbear -F -e "$@" -r $RUN/hostkey_ed25519 \
            -Y $RUN/password -P $RUN/dropbear-$name.pid -T 5 >$RUN/dropbear-$name.log 2>&1 &
    else
        ( unset SOCK; exec $RUN/dropbear -F -e "$@" -r $RUN/hostkey_ed25519 \
            -Y $RUN/password -P $RUN/dropbear-$name.pid -T 5 ) >$RUN/dropbear-$name.log 2>&1 &
    fi
    sleep 2
    if running $name; then
        log "$name: SSH laeuft ($*), PID $(cat $RUN/dropbear-$name.pid), Log $RUN/dropbear-$name.log"
        return 0
    fi
    log "$name: Start fehlgeschlagen:"
    cat $RUN/dropbear-$name.log
    return 1
}

# IPv4-Adressen aus "ifconfig -a" (BSD-Format), ohne lo* und ppp*
eth_addrs() {
    ( unset SOCK; ifconfig -a 2>/dev/null ) | awk '
        /^[^ \t]/ { ifc = $1; sub(":$", "", ifc) }
        /inet / && ifc !~ /^(lo|ppp)/ { print $2 }'
}

OK=0; TRIED=0
case ",$STACKS," in *,wlan,*)
    TRIED=$((TRIED+1))
    if [ ! -e $WSTACK ]; then
        log "wlan: Stack $WSTACK nicht vorhanden, uebersprungen"
    else
        if [ "$BIND" = "wlan0" ]; then
            IP=$(SOCK=$WSTACK ifconfig -a 2>/dev/null | awk '/^[^ \t]/{ifc=$1; sub(":$","",ifc)} /inet / && ifc=="wlan0"{print $2; exit}')
            if [ -z "$IP" ]; then
                log "wlan: wlan0 hat keine IPv4-Adresse (Hotspot aus?). SSH_BIND=any setzt die Wildcard."
            else
                start_instance wlan $WSTACK -p "$IP:$PORT" && OK=$((OK+1))
            fi
        else
            start_instance wlan $WSTACK -p "$PORT" && OK=$((OK+1))
        fi
        IPS=$(SOCK=$WSTACK ifconfig -a 2>/dev/null | awk '/inet /{printf "%s ", $2}')
        [ -n "$IPS" ] && log "wlan: Adressen auf dem WLAN/BT-Stack: $IPS"
    fi
;; esac

case ",$STACKS," in *,eth,*)
    TRIED=$((TRIED+1))
    if [ "$ETHBIND" = "any" ]; then
        start_instance eth "" -p "$PORT" && OK=$((OK+1))
    else
        ARGS=""
        for ip in $(eth_addrs); do ARGS="$ARGS -p $ip:$PORT"; done
        if [ -z "$ARGS" ]; then
            log "eth: keine IPv4-Adresse auf dem Standard-Stack (USB-Ethernet-Adapter nicht aktiv?), uebersprungen."
            log "eth: nach dem Einstecken des Adapters das Skript erneut starten."
        else
            start_instance eth "" $ARGS && OK=$((OK+1))
        fi
    fi
;; esac

# OEM-WLAN-Firewall: neue TCP-Verbindungen nur aus 192.168.1.0/24 erlaubt.
# ssh-fw.sh oeffnet den SSH-Port im RAM und haelt die Regel aktiv, falls
# PhoneServer die Regeln neu laedt (z. B. nach WLAN-Wechsel). SSH_FW=0 schaltet das ab.
case ",$STACKS," in *,wlan,*)
    if [ "${SSH_FW:-1}" != "0" ] && [ -f "$SD/ssh-fw.sh" ]; then
        MIB2SSH_RUN=$RUN SSH_PORT=$PORT ksh "$SD/ssh-fw.sh"
        MIB2SSH_RUN=$RUN SSH_PORT=$PORT ksh "$SD/ssh-fw.sh" --loop >/dev/null 2>&1 &
    fi
;; esac

# Netzwerkdaten (IP, MAC) 15 Minuten lang alle 30 s auf die Karte schreiben,
# damit man die SSH-Adresse auch ohne Telnet findet.
if [ -f "$SD/netinfo.sh" ]; then
    MIB2SSH_RUN=$RUN ksh "$SD/netinfo.sh" --loop >/dev/null 2>&1 &
    log "Netzwerkdaten: <Karte>/mods/log/net.txt (ohne mods/log: $SD/net.txt)"
fi
log "Stoppen: ksh $SD/stop-ssh.sh"
[ $OK -gt 0 ] && exit 0
exit 1
