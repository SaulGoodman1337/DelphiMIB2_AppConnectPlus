#!/bin/ksh
# ProjectionKeys 0.11 uninstall: puts the two original files back. Works without a running HMI (Telnet only).
case "$0" in /*/uninstall.sh) D=${0%/*} ;; *) echo 'PK_UNINST_FAIL_PATH: use ksh /sdc1/projectionkeys/uninstall.sh'; exit 2 ;; esac
H=/extbin/apps/hmi/HMI
size() { set -- $(ls -l "$1" 2>/dev/null); echo "$5"; }
SJ="$D/backup/TestInterface-H29.319.115.jar"; SB="$D/backup/bundles.properties"
[ -r "$SJ" ] || SJ="$D/TestInterface-H29.319.115.jar.orig"
[ -r "$SB" ] || SB="$D/bundles.properties.orig"
[ -r "$SJ" ] && [ -r "$SB" ] || { echo PK_UNINST_FAIL_NO_BACKUP; exit 2; }
mount -uw /extbin
cp "$SJ" "$H/jar/TestInterface-H29.319.115.jar" && cp "$SB" "$H/config/bundles.properties" || { echo PK_UNINST_FAIL_COPY; exit 3; }
sync
ls -l "$H/jar/TestInterface-H29.319.115.jar" "$H/config/bundles.properties"
[ "$(size $H/jar/TestInterface-H29.319.115.jar)" = "$(size $SJ)" ] && [ "$(size $H/config/bundles.properties)" = "$(size $SB)" ] && echo 'PK_UNINST_OK: restart the radio' || echo PK_UNINST_FAIL_VERIFY
