#!/bin/ksh
# vbench.sh: einmaliger Software-Decoder-Benchmark (H.264, H.265, VP9, AV1).
# Aufruf: ksh <karte>/mods/vbench/vbench.sh
# Ergebnis: <karte>/mods/log/vbench.log. Aendert nichts am Radio.
D=${0%/*}
M=${D%/*}
L=$M/log/vbench.log
B=/ramdisk/vbench
mkdir $M/log 2>/dev/null
# Schalter zuerst entfernen: laeuft nur einmal, auch wenn das Radio neu startet.
rm -f $M/RUN_VBENCH
echo "=== vbench start $(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) ===" >> $L
# FAT kennt kein Ausfuehrungsrecht: Programm in die RAM-Disk kopieren.
cp $D/vbench $B 2>> $L && chmod 755 $B 2>> $L
if [ ! -x $B ]; then
    echo "ERR vbench konnte nicht nach $B kopiert werden" >> $L
    exit 1
fi
for c in h264 h265 vp9 av1; do
    if [ -f $D/$c.mkv ]; then
        echo "--- $c ---" >> $L
        $B $L $D/$c.mkv >> $L 2>&1
        echo "exit=$? $c" >> $L
    fi
done
echo "soll: h264 chk=3df89138  hevc chk=9e99cf91  vp9 chk=a76d0434  libdav1d chk=181270ea" >> $L
echo "=== vbench ende $(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) ===" >> $L
rm -f $B
