#!/bin/sh
# mcp.sh: Decoder-Firmware mcpfast fluechtig laden und MCP-Logger starten (Baustein features/mcpfast).
# Aufruf aus boot.sh: ksh mods/bin/mcp/mcp.sh --boot <Kartenwurzel>
#
# MCP_FAST  mods/bin/mcp/mcp.bin (gepatchte OEM-mcp.bin, entsteht in build-sd.yml aus build-deps/oem/mcp.bin
#           per features/mcpfast/patch_mcp.py) per /extbin/apps/bin/ConnectMCP auf den IPU2 laden.
#           ConnectMCP setzt IPU2 und IVA-HD selbst in Reset, laedt, prueft die CRC (-CRC) und gibt frei.
#           Nur ohne laufende Android-Auto-Sitzung (USB-AOA), sonst wird gewartet, bis das Telefon getrennt ist.
#           Nichts im Flash: ohne Karte startet das Radio mit der OEM-Firmware.
# MCP_LOG   MCPUtility -log -get (MCP-interner Logger, eigener Kanal, NICHT -vp) -> mods/log/mcplog.log.
#           Inhalt des Schalters optional: Zeilen "set <maske> <modul>" -> vorher MCPUtility -log -set.
# Log: mods/log/mcp.log. Status fuer GEM/App: /ramdisk/sdmods/mcp.state
#
# AP-Protection: beruehrt keinen der 11 geprueften Pfade (mcp.bin/ConnectMCP/MCPUtility stehen nicht darauf,
# und auf /extbin wird nichts geschrieben).

[ "$1" = "--boot" ] || { echo "Aufruf: mcp.sh --boot <Kartenwurzel>"; exit 1; }
SD=${2%/}
M=$SD/mods; XSW=$M/config/schalter; XBIN=$M/bin
RUN=/ramdisk/sdmods
L=$M/log/mcp.log
CMCP=/extbin/apps/bin/ConnectMCP
MUTIL=/extbin/apps/bin/MCPUtility
OEMBIN=/extbin/apps/bin/mcp.bin
OEM_SIZE=1837070
# Startparameter wie der OEM-Eintrag in der STDF-IFS (0x86000000, 32 MiB, Decoder/Encoder 1024x480)
ARGS="-CRC -a 2248146944 -s 33554432 -dw 1024 -dh 480 -ew 1024 -eh 480"

mkdir -p $M/log $RUN 2>/dev/null
[ "$(ls -l $L 2>/dev/null | awk '{print $5}')" -gt 262144 ] 2>/dev/null && mv -f $L $M/log/mcp.old.log
log() { echo "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) $*" >> $L; }
state() { echo "$*" > $RUN/mcp.state 2>/dev/null; log "Status: $*"; }
fsize() { ls -lL "$1" 2>/dev/null | awk '{print $5; exit}'; }
pids_of() { pidin ar 2>/dev/null | awk -v n="$1" '{ p=$2; sub(".*/", "", p); if (p == n) printf "%s ", $1 }'; }
aoa_active() {
    lsusb 2>/dev/null | awk '$1=="Vendor"{v=tolower($3)} $1=="Product"{p=tolower($3); if (v=="0x18d1" && p ~ /^0x2d0[0-5]$/) f=1} END{exit f?0:1}'
}

start_logger() {
    [ -f $XSW/MCP_LOG ] || return 0
    [ -x $MUTIL ] || { log "MCP_LOG: $MUTIL fehlt"; return 0; }
    LG=$M/log/mcplog.log
    [ "$(fsize $LG)" -gt 1048576 ] 2>/dev/null && mv -f $LG $M/log/mcplog.old.log
    while read a b c; do
        [ "$a" = set ] || continue
        log "MCP_LOG: MCPUtility -log -set $b $c"
        $MUTIL -log -set $b $c >> $L 2>&1
    done < $XSW/MCP_LOG
    echo "===== $(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) MCPUtility -log -get (Firmware: $1) =====" >> $LG
    $MUTIL -log -get >> $LG 2>&1 &
    log "MCP_LOG: Logger gestartet (PID $!), mods/log/mcplog.log"
}

load_fast() {
    BIN=$XBIN/mcp/mcp.bin
    if [ ! -x $CMCP ]; then state "aus: $CMCP fehlt"; return 1; fi
    if [ "$(fsize $OEMBIN)" != "$OEM_SIZE" ]; then state "aus: OEM-mcp.bin hat $(fsize $OEMBIN) statt $OEM_SIZE Bytes (andere Firmware)"; return 1; fi
    if [ "$(fsize $BIN)" != "$OEM_SIZE" ]; then state "aus: $BIN fehlt oder falsche Groesse ($(fsize $BIN))"; return 1; fi
    # OEM-Lader aus procman muss fertig sein (ConnectMCP laedt einmal und beendet sich)
    n=0
    while [ -n "$(pids_of ConnectMCP)" ] && [ $n -lt 30 ]; do sleep 1; n=$((n+1)); done
    [ -n "$(pids_of ConnectMCP)" ] && { state "aus: OEM-ConnectMCP laeuft nach 30 s noch"; return 1; }
    # nie mitten in einer AA-Sitzung (Decoder offen): warten bis getrennt
    if command -v lsusb >/dev/null 2>&1; then
        if aoa_active; then
            log "AA-Sitzung aktiv (USB-AOA): mcpfast wird nach dem Trennen geladen"
            state "wartet: AA-Sitzung aktiv, laedt nach dem Trennen"
            quiet=0
            while [ $quiet -lt 2 ]; do
                sleep 3
                [ -f $XSW/MCP_FAST ] || { state "aus: Schalter waehrend des Wartens entfernt"; return 1; }
                if aoa_active; then quiet=0; else quiet=$((quiet+1)); fi
            done
            log "Telefon getrennt"
        fi
    else
        log "lsusb fehlt: Sitzung nicht erkennbar, lade trotzdem (boot.sh laeuft vor der AA-Sitzung)"
    fi
    cp -f $BIN $RUN/mcp.bin 2>/dev/null || { state "aus: Kopie nach $RUN fehlgeschlagen"; return 1; }
    log "Prozesse: AndroidAuto=[$(pids_of AndroidAuto)] CarPlay=[$(pids_of CarPlay)] MCPUtility=[$(pids_of MCPUtility)]"
    log "Lade: $CMCP -b $RUN/mcp.bin $ARGS"
    # Dauer per ksh-SECONDS: das QNX-date kennt kein +%s; "%s - %s" in $((..)) brach am 09.12. die Funktion ab,
    # bevor state() lief (kein Status in mcp.log/mcp.state, Logger-Kopf meldete Firmware OEM trotz geladenem mcpfast).
    t0=$SECONDS
    $CMCP -b $RUN/mcp.bin $ARGS > $RUN/connectmcp.out 2>&1
    rc=$?
    cat $RUN/connectmcp.out >> $L
    t1=$SECONDS
    if [ $rc = 0 ] && ! awk '/CRC FAIL|Exiting|exiting|Failed|failed/ {f=1} END {exit f?0:1}' < $RUN/connectmcp.out 2>/dev/null; then
        state "an: mcpfast geladen ($((t1 - t0)) s, rc=0)"
        return 0
    fi
    state "FEHLER: ConnectMCP rc=$rc, siehe mcp.log (AA-Video evtl. schwarz: Schalter MCP_FAST aus + Neustart)"
    return 1
}

log "===== mcp.sh --boot (MCP_FAST=$([ -f $XSW/MCP_FAST ] && echo an || echo aus), MCP_LOG=$([ -f $XSW/MCP_LOG ] && echo an || echo aus)) ====="
FW=OEM
if [ -f $XSW/MCP_FAST ]; then
    load_fast && FW=mcpfast
else
    state "aus: Schalter MCP_FAST nicht gesetzt (OEM-Decoderfirmware)"
fi
start_logger $FW
exit 0
