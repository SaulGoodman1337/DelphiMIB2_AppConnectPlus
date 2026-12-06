#!/bin/sh
# Macht install-cp.sh rueckgaengig: OEM-CarPlay zurueck an seinen Platz (wirkt ab dem naechsten CarPlay-Start).
BIN=/extbin/apps/bin
size() { ls -l "$1" 2>/dev/null | awk '{print $5; exit}'; }
if [ ! -e $BIN/CarPlay.oem ]; then echo "[cp] Starter nicht installiert"; exit 2; fi
if [ "$(size $BIN/CarPlay.oem)" = 644087 ] && mv -f $BIN/CarPlay.oem $BIN/CarPlay; then
    sync 2>/dev/null; echo "[cp] OEM-CarPlay wiederhergestellt (wirkt ab dem naechsten Radiostart)"; exit 0
fi
echo "[cp] CarPlay.oem hat nicht 644087 Bytes oder mv schlug fehl, nichts geaendert"; exit 1
