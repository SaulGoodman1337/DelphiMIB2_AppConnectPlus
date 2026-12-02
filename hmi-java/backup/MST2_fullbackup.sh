#!/bin/ksh
# Full backup: cat of every flash and eMMC partition to the SD card it runs from.
B=${0%/*}/backup_full
mkdir -p $B || exit 1
for d in /dev/fs0 /dev/fs0p* /dev/mmc0t*; do
    echo "$d"; cat $d > $B/${d#/dev/}.bin || echo "FEHLER bei $d"
done
cp -R /persistence $B/persistence_files
ls -l /dev/fs0* /dev/mmc0* > $B/sizes_dev.txt; ls -l $B > $B/sizes_backup.txt
sdtool emmc info > $B/emmc_info.txt 2>&1
sync; echo FERTIG
