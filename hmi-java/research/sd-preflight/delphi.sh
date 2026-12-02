#!/bin/ksh
# Marker only. Never starts HMI, modifies flash, or runs a backup.
case "$1" in
    /sdc1|/sdc1/) SD=/sdc1 ;;
    /sdc2|/sdc2/) SD=/sdc2 ;;
    *) exit 2 ;;
esac
[ -f "$SD/PK_AUTORUN_TEST.txt" ] || exit 3
[ ! -e "$SD/PK_AUTORUN_RESULT.txt" ] || exit 0
printf 'PK_AUTORUN_OK\nslot=%s\n' "$SD" > "$SD/PK_AUTORUN_RESULT.txt" || exit 4
exit 0
