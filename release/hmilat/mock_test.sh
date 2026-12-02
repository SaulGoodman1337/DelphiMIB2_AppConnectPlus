#!/bin/bash
# Mock-Test fuer hmilat.sh auf einem Linux-Host (bash statt ksh, QNX-Werkzeuge nachgebaut).
set -u
H=$(cd "$(dirname "$0")" && pwd)
T=$(mktemp -d)
mkdir -p $T/bin $T/ramdisk/sdmods $T/sdc1/mods/hmilat $T/dev $T/extbin/apps/usr/bin
cp $H/hmilat.sh $T/sdc1/mods/hmilat/
sed -i "s#/ramdisk#$T/ramdisk#g; s#/extbin#$T/extbin#g; s#/sdc#$T/sdc#g; s#ls /dev#ls $T/dev#g; s#DEV=/dev/#DEV=$T/dev/#" $T/sdc1/mods/hmilat/hmilat.sh
printf '%s' "$T/sdc1" > $T/ramdisk/sdmods/card
cat > $T/extbin/apps/usr/bin/dvfs_client <<S
#!/bin/bash
cat > $T/dev/dvfs_client_2 <<X
----------------------
Core Temp	= 61 
Power Level	= 0 
Frequency Level	= 1000000000 Hz
Voltage Level	= 1060000 uV
Mode		= Semi-Auto (1) 
CPU0 Load	= 23 
CPU1 Load	= 57 
X
trap 'rm -f $T/dev/dvfs_client_2; exit 0' TERM; while :; do /bin/sleep 1; done
S
cat > $T/extbin/apps/usr/bin/hogs <<'S'
#!/bin/bash
for i in $(seq 1 ${2:-3}); do
echo "PID           NAME  MSEC PIDS  SYS  MEMORY"
echo "1             idle   600  60%  60%    0k   0%"
echo "40001           j9   250  25%  25%  60M  12%"
echo "40002  AndroidAuto   100  10%  10%  20M   4%"
echo "40003  SysServices    50   5%   5%   4M   1%"
/bin/sleep 0.1
done
S
touch $T/dev/dvfs_client_1
cat > $T/bin/pidin <<'S'
#!/bin/bash
case "$1" in
ar) echo "  pid Arguments"; echo "40001 /ifs2/j9 -Xmx46m"; echo "40002 AndroidAuto -t"; echo "40003 /extbin/apps/bin/SysServices";;
-p) echo "  pid tid name prio STATE Blocked"; echo " $2 1 j9 10r RECEIVE 1"; echo " $2 7 UI-Thread 13r READY"; echo " $2 8 HSM 13r RUNNING";;
*) echo "  pid tid name prio";;
esac
S
printf '#!/bin/bash\necho "Nov 30 15:00 j9 GC heap 44M"; echo "Nov 30 15:01 SysServices Gesture-Event"; echo "other"\n' > $T/bin/sloginfo
printf '#!/bin/bash\necho "Vendor : 0x18d1"; echo "Product : 0x2d00"\n' > $T/bin/lsusb
printf '#!/bin/bash\n/bin/sleep 0.05\n' > $T/bin/sleep
chmod +x $T/bin/* $T/extbin/apps/usr/bin/*
PATH=$T/bin:$PATH bash $T/sdc1/mods/hmilat/hmilat.sh run 12 "mock" ; rc=$?
echo "rc=$rc"; echo "== Log-Anfang:"; awk 'NR<=30' $T/sdc1/mods/log/hmilat.log
PATH=$T/bin:$PATH bash $T/sdc1/mods/hmilat/hmilat.sh summary | awk 'NR<=3'
rm -rf $T
