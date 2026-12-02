# MST2_fullbackup.sh

Script ins Wurzelverzeichnis einer beschreibbaren FAT32-SD-Karte kopieren, dann über Telnet:

    ksh /sdc1/MST2_fullbackup.sh     (oder /sdc2/...)

Das Script schreibt nach `backup_full/` auf der Karte: `fs0.bin` (NOR komplett), jede `fs0pN.bin`, jede eMMC-Partition `mmc0t177.bin` … `mmc0t180.bin`, eine Dateikopie von `/persistence` sowie die Größen und `sdtool emmc info`. Wenn die Größen in `sizes_dev.txt` und `sizes_backup.txt` übereinstimmen, ist alles vollständig. FAT32 erlaubt höchstens 4 GiB pro Datei.

Das Backup ist privat und gehört nicht in GitHub.
