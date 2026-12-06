#!/bin/sh
# Entfernt den GEM-Link des AA-Mods-Menues (nur wenn es ein Link ist).
# Automatisch beim Radiostart, wenn die leere Datei mods/config/schalter/UNINSTALL_MENU existiert.
for GEM in /extbin/apps/GEM /extbin/apps/GEM_PROD; do
    L=$GEM/zz_AA-Mods.esd
    if [ -L $L ]; then
        rm -f $L && echo "[menu] entfernt: $L"
    elif [ -e $L ]; then
        echo "[menu] $L ist kein Link, nicht angefasst"
    fi
done
sync 2>/dev/null
exit 0
