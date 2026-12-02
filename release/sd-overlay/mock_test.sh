#!/bin/bash
# Mock-Test: ein Szenario pro Aufruf. $1 = Name, $2 = AA laeuft (0/1), $3 = extra touch
set -u
T=$(mktemp -d /home/user/mockt.XXXX)
mkdir -p $T/bin $T/procboot $T/tmp $T/ramdisk $T/extbin/apps/bin $T/sdc1
cp -r ${MOCK_IMG:-/tmp/mib2-test/sd/img1}/. $T/sdc1/; rm -f $T/sdc1/mods/log/*
touch $T/tmp/developer; cp /tmp/mib2-test/ifs/ext/extbin/apps.tmp/bin/AndroidAuto $T/extbin/apps/bin/
[ -n "${3:-}" ] && touch $T/sdc1/mods/$3
for f in $T/sdc1/delphi.sh $T/sdc1/mods/boot.sh $T/sdc1/mods/starter/*.sh $T/sdc1/mods/starter/AndroidAuto.starter $T/sdc1/mods/starter/iv.filter; do sed -i "s#/proc/boot#$T/procboot#g; s#/tmp/#$T/tmp/#g; s#/extbin#$T/extbin#g; s#/sdc1#$T/sdc1#g; s#/ramdisk#$T/ramdisk#g" $f; done
# ssh: stub start script
cat > $T/sdc1/ssh/start-ssh.sh <<S
echo "start-ssh STACKS=\$SSH_STACKS"; [ "\$SSH_STACKS" = wlan ] && exit 0; exit 1
S
cat > $T/bin/pidin <<S
#!/bin/sh
if [ "\$1" = "-p" ]; then echo "  /ramdisk/sdmods/AndroidAuto  @00100000 (mock)"; exit 0; fi
echo "     pid Arguments"
echo "  12345 /extbin/apps/bin/AndroidAutoServices -t"
if [ -f $T/slayed ]; then echo "  34567 AndroidAuto -t -X15"; elif [ "$2" = 1 ]; then echo "  23456 AndroidAuto -t"; fi
exit 0
S
cat > $T/bin/ln <<'S'
#!/bin/sh
[ "$1" = -sP ] || { echo "ln stub: unerwartete Optionen $*" >&2; exit 9; }
exec /bin/ln -s "$2" "$3"
S
printf '#!/bin/sh\necho slay "$@"; [ "$1" = AndroidAuto ] && touch %s/slayed\n' "$T" > $T/bin/slay
printf '#!/bin/sh\nexec bash "$@"\n' > $T/bin/ksh
printf '#!/bin/sh\necho %s/procboot/$1\n' "$T" > $T/bin/which
printf '#!/bin/sh\nexit 0\n' > $T/bin/sleep; cp $T/bin/sleep $T/bin/waitfor
if [ "${4:-}" = phone ]; then cat > $T/bin/lsusb <<S
#!/bin/sh
n=\$(cat $T/lsusbn 2>/dev/null || echo 0); n=\$((n+1)); echo \$n > $T/lsusbn
if [ \$n -le 4 ]; then printf 'Device Address : 1\\nVendor : 0x18d1 (Google)\\nProduct : 0x2d01 (AOA)\\n'; fi
S
fi
if [ "${4:-}" = nophone ]; then printf '#!/bin/sh\necho "Vendor : 0x1234"; echo "Product : 0x0001"\n' > $T/bin/lsusb; fi
mkdir -p $T/extbin/apps/usr/bin
printf '#!/bin/sh\necho "IV $*" >> %s/iv.log\n' "$T" > $T/extbin/apps/bin/iv; python3 -c "import sys;p=sys.argv[1];d=open(p).read();open(p,\"w\").write(d+\"#\"*(45527-len(d)-1)+\"\\n\")" $T/extbin/apps/bin/iv
printf '#!/bin/sh\necho "SHUTDOWN $*" >> %s/iv.log\n' "$T" > $T/extbin/apps/usr/bin/shutdown
chmod +x $T/extbin/apps/bin/iv $T/extbin/apps/usr/bin/shutdown
[ -n "${MOCK_SIZE:-}" ] && truncate -s $MOCK_SIZE $T/extbin/apps/bin/AndroidAuto
[ -n "${MOCK_OEM:-}" ] && cp $T/extbin/apps/bin/AndroidAuto $T/extbin/apps/bin/AndroidAuto.oem
[ -n "${MOCK_OLDSTARTER:-}" ] && cp /tmp/mib2-test/sd/test/old.starter $T/extbin/apps/bin/AndroidAuto
[ -n "${MOCK_IVOEM:-}" ] && { mkdir -p $T/extbin/apps/bin/oem; cp $T/extbin/apps/bin/iv $T/extbin/apps/bin/oem/iv; }
cp /tmp/mib2-test/sd/test/sloginfo_stub $T/bin/sloginfo
chmod +x $T/bin/*
PATH=$T/bin:$PATH dash $T/sdc1/delphi.sh $T/sdc1/ ; echo "exit=$?"
wait; sleep 0.3
echo "--- $1"; cat $T/sdc1/mods/log/boot.log; cat $T/sdc1/mods/log/ssh.log 2>/dev/null; ls -l $T/procboot | sed "s#$T##g"
echo "--- iv/shutdown:"; cat $T/iv.log 2>/dev/null | sed "s#$T##g"
echo "--- extbin:"; ls -lR $T/extbin/apps/bin | sed "s#$T##g"; ls $T/sdc1/mods | grep INSTALL
