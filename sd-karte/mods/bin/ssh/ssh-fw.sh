#!/bin/sh
# Oeffnet den SSH-Port in der OEM-WLAN-Firewall (pf auf /dev/d_ugzzf), nur im RAM.
#
# Hintergrund: PhoneServer laedt /etc/pf_wlan*.conf nach /ramdisk und von dort
# per "pfctl -p /dev/d_ugzzf/dev/pf". Darin steht
#     block in quick on wlan0 proto tcp from ! 192.168.1.0/24 to any flags S/SA
# Alle neuen TCP-Verbindungen von ausserhalb 192.168.1.0/24 werden also still
# verworfen. Im Client-Modus (Radio im Heim-WLAN) betrifft das jedes Netz, das
# nicht 192.168.1.x ist.
#
# Dieses Skript liest die aktiven Filterregeln (pfctl -sr), setzt davor genau
# eine Regel
#     pass in quick on wlan0 proto tcp from any to any port <SSH_PORT> flags S/SA keep state
# und laedt nur die Filterregeln neu (pfctl -R). Keine Datei in /etc wird
# geaendert, Neustart oder ein Neuladen durch PhoneServer stellen den OEM-Zustand
# wieder her. Schlaegt das Laden fehl, bleiben die alten Regeln aktiv (pfctl laedt
# atomar).
#
#   ksh ssh-fw.sh            Regel einmal setzen (falls sie fehlt)
#   ksh ssh-fw.sh --loop     alle 30 s pruefen und bei Bedarf neu setzen
#   ksh ssh-fw.sh --remove   Regel wieder entfernen
#   ksh ssh-fw.sh --show     aktive Regeln anzeigen

RUN=${MIB2SSH_RUN:-/ramdisk/mib2ssh}
# Ohne SSH_PORT: den Port nehmen, den der letzte Aufruf gesetzt hat (fuer --remove).
PORT=${SSH_PORT:-$(cat ${MIB2SSH_RUN:-/ramdisk/mib2ssh}/ssh-fw.port 2>/dev/null)}
PORT=${PORT:-22}
PFDEV=${SSH_PFDEV:-/dev/d_ugzzf/dev/pf}
PAT="pass in quick on wlan0 proto tcp from any to any port = ($PORT|ssh) flags S/SA keep state"
RULE="pass in quick on wlan0 proto tcp from any to any port $PORT flags S/SA keep state"

log() { echo "[mib2ssh-fw] $*"; }

PFCTL=""
for p in $(command -v pfctl 2>/dev/null) /usr/sbin/pfctl /sbin/pfctl /proc/boot/pfctl /extbin/apps/usr/sbin/pfctl /extbin/apps/bin/pfctl; do
    [ -x "$p" ] && { PFCTL=$p; break; }
done

rules() { $PFCTL -p $PFDEV -sr 2>/dev/null; }
has_rule() { rules | grep -Eq "$PAT"; }

apply() {
    [ -n "$PFCTL" ] || { log "pfctl nicht gefunden"; return 1; }
    [ -e $PFDEV ] || { log "$PFDEV fehlt (WLAN-Stack nicht aktiv?)"; return 1; }
    mkdir -p $RUN 2>/dev/null
    echo $PORT > $RUN/ssh-fw.port
    has_rule && return 0
    rules > $RUN/pf.active
    if [ ! -s $RUN/pf.active ]; then
        log "keine aktiven Regeln gelesen, nichts zu tun"
        return 0
    fi
    # Normalisierungsregeln (scrub) muessen vor den Filterregeln stehen.
    awk -v r="$RULE" '!done && $1 != "scrub" { print r; done = 1 } { print } END { if (!done) print r }' \
        $RUN/pf.active > $RUN/pf.ssh
    if $PFCTL -p $PFDEV -R -f $RUN/pf.ssh >$RUN/pf.err 2>&1 && has_rule; then
        log "SSH-Port $PORT in der WLAN-Firewall geoeffnet"
        return 0
    fi
    log "Laden fehlgeschlagen, OEM-Regeln bleiben aktiv:"
    cat $RUN/pf.err
    return 1
}

remove() {
    [ -n "$PFCTL" ] || { log "pfctl nicht gefunden"; return 1; }
    has_rule || { log "Regel nicht aktiv"; return 0; }
    rules | grep -Ev "$PAT" > $RUN/pf.oem
    $PFCTL -p $PFDEV -R -f $RUN/pf.oem && log "Regel entfernt"
}

case "$1" in
    --loop)
        if [ -f $RUN/ssh-fw.pid ] && kill -0 $(cat $RUN/ssh-fw.pid) 2>/dev/null; then exit 0; fi
        mkdir -p $RUN 2>/dev/null
        echo $$ > $RUN/ssh-fw.pid
        mine() { [ "$(cat $RUN/ssh-fw.pid 2>/dev/null)" = "$$" ]; }
        i=0
        while mine; do
            [ $((i % 6)) -eq 0 ] && apply
            i=$((i+1))
            sleep 5
        done
        ;;
    --remove) remove ;;
    --show) rules ;;
    *) apply ;;
esac
