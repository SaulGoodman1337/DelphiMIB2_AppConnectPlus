#!/bin/ksh
# ProjectionKeys 0.11 install. Touches only two files that are NOT on the SystemManager checksum list:
#   /extbin/apps/hmi/HMI/jar/TestInterface-H29.319.115.jar  and  /extbin/apps/hmi/HMI/config/bundles.properties
# Backs both up from the radio first. Call: ksh /sdc1/projectionkeys/install.sh   (then restart the radio)
case "$0" in /*/install.sh) D=${0%/*} ;; *) echo 'PK_INST_FAIL_PATH: use ksh /sdc1/projectionkeys/install.sh'; exit 2 ;; esac
H=/extbin/apps/hmi/HMI
JAR=$H/jar/TestInterface-H29.319.115.jar
BPF=$H/config/bundles.properties
size() { set -- $(ls -l "$1" 2>/dev/null); echo "$5"; }
for f in "$D/TestInterface-PK.jar" "$D/bundles.properties.pk" "$D/bundles.properties.orig" "$D/TestInterface-H29.319.115.jar.orig" "$D/uninstall.sh"; do
    [ -r "$f" ] || { echo "PK_INST_FAIL_MISSING $f"; exit 2; }
done
# Never touch the checksummed file
[ "$(size $H/runHMI.sh)" = 12222 ] || { echo 'PK_INST_FAIL runHMI.sh is not the 12222-byte original, restore it first'; exit 3; }
[ "$(size $JAR)" = "$(size $D/TestInterface-H29.319.115.jar.orig)" ] || { echo "PK_INST_FAIL unexpected $JAR size $(size $JAR)"; exit 3; }
[ "$(size $BPF)" = "$(size $D/bundles.properties.orig)" ] || { echo "PK_INST_FAIL unexpected $BPF size $(size $BPF) (already installed?)"; exit 3; }
mkdir -p "$D/backup" || exit 4
cp "$JAR" "$D/backup/TestInterface-H29.319.115.jar" && cp "$BPF" "$D/backup/bundles.properties" || { echo PK_INST_FAIL_BACKUP; exit 4; }
[ "$(size $D/backup/TestInterface-H29.319.115.jar)" = "$(size $JAR)" ] && [ "$(size $D/backup/bundles.properties)" = "$(size $BPF)" ] || { echo PK_INST_FAIL_BACKUP_SIZE; exit 4; }
echo PK_INST_BACKUP_OK
mount -uw /extbin
cp "$D/TestInterface-PK.jar" "$JAR" && cp "$D/bundles.properties.pk" "$BPF" || { echo 'PK_INST_FAIL_COPY: run uninstall.sh'; exit 5; }
sync
[ "$(size $JAR)" = "$(size $D/TestInterface-PK.jar)" ] && [ "$(size $BPF)" = "$(size $D/bundles.properties.pk)" ] || { echo 'PK_INST_FAIL_VERIFY: run uninstall.sh'; exit 5; }
ls -l "$JAR" "$BPF" "$H/runHMI.sh"
echo 'PK_INST_OK: restart the radio (hold the power knob ~10 s). Log: /sdc1/projectionkeys/pk.log'
