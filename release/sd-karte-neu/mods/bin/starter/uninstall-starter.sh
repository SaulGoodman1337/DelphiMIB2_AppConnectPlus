#!/bin/sh
# Macht install-starter.sh rueckgaengig: OEM-AndroidAuto und OEM-iv zurueck an ihren Platz.
#   ksh /sdc1/mods/bin/starter/uninstall-starter.sh
BIN=/extbin/apps/bin
size() { ls -l "$1" 2>/dev/null | awk '{print $5; exit}'; }
rc=0
if [ -e $BIN/AndroidAuto.oem ]; then
    if [ "$(size $BIN/AndroidAuto.oem)" = 482967 ] && mv -f $BIN/AndroidAuto.oem $BIN/AndroidAuto; then
        echo "[starter] AndroidAuto: OEM-Original wiederhergestellt (wirkt ab dem naechsten Radiostart)"
    else
        echo "[starter] AndroidAuto.oem hat nicht 482967 Bytes oder mv schlug fehl, nichts geaendert"; rc=1
    fi
else
    echo "[starter] AndroidAuto: Starter nicht installiert"
fi
if [ -e $BIN/oem/iv ]; then
    if [ "$(size $BIN/oem/iv)" = 45527 ] && mv -f $BIN/oem/iv $BIN/iv; then
        rmdir $BIN/oem 2>/dev/null
        echo "[starter] iv: OEM-iv wiederhergestellt"
    else
        echo "[starter] oem/iv hat nicht 45527 Bytes oder mv schlug fehl, nichts geaendert"; rc=1
    fi
else
    echo "[starter] iv: Filter nicht installiert"
fi
sync 2>/dev/null
exit $rc
