#!/bin/ksh
# OEM conditional autorun entry: marker only, never blocks boot on a JVM.
case "$1" in /sdc1|/sdc1/) SD=/sdc1;; /sdc2|/sdc2/) SD=/sdc2;; *) exit 2;; esac
DIR=$SD/sdruntime
[ -f "$DIR/AUTORUN_TEST.txt" ] || exit 0
[ ! -e "$DIR/AUTORUN_RESULT.txt" ] || exit 0
printf 'SDRT_AUTORUN_OK\n' > "$DIR/AUTORUN_RESULT.txt" || exit 3
exit 0
