#!/bin/sh
# Stellt die OEM-Dateien des VW-HMI wieder her (aus jar/oem und config/oem, notfalls von der Karte).
# Wirkt ab dem naechsten Radiostart.  ksh <karte>/mods/bin/hmi-ext/uninstall-hmi-ext.sh
case "$0" in */*) D=${0%/*} ;; *) D=. ;; esac
case "$D" in /*) ;; *) D=$(pwd)/$D ;; esac
HMI=${HMI_TEST_ROOT:-}/extbin/apps/hmi/HMI   # HMI_TEST_ROOT only for host tests
JAR=$HMI/jar/TestInterface-H29.319.115.jar
PROPS=$HMI/config/bundles.properties
. "$D/sizes.txt"
size() { ls -l "$1" 2>/dev/null | awk '{print $5; exit}'; }
pick() { for f in "$@"; do [ -f "$f" ] && { echo "$f"; return; }; done; }
SP=$(pick $HMI/config/oem/bundles.properties "$D/backup/bundles.properties")
SJ=$(pick $HMI/jar/oem/TestInterface-H29.319.115.jar "$D/backup/TestInterface-H29.319.115.jar")
[ -n "$SP" ] && [ "$(size $SP)" = "$OEM_PROPS" ] || { echo "[hmi-ext] keine gueltige OEM-bundles.properties gefunden"; exit 1; }
[ -n "$SJ" ] && [ "$(size $SJ)" = "$OEM_JAR" ] || { echo "[hmi-ext] kein gueltiges OEM-Jar gefunden"; exit 1; }
# zuerst bundles.properties (danach wird Bundle 77 nicht mehr geladen), dann das Jar
cp "$SP" "$PROPS.new" && [ "$(size $PROPS.new)" = "$OEM_PROPS" ] && mv -f "$PROPS.new" "$PROPS" || { echo "[hmi-ext] FEHLER bundles.properties"; exit 1; }
cp "$SJ" "$JAR.new" && [ "$(size $JAR.new)" = "$OEM_JAR" ] && mv -f "$JAR.new" "$JAR" || { echo "[hmi-ext] FEHLER Jar (bundles.properties ist schon OEM, das reicht)"; exit 1; }
sync 2>/dev/null
echo "[hmi-ext] OK: OEM-Dateien wiederhergestellt, wirkt ab dem naechsten Radiostart"
