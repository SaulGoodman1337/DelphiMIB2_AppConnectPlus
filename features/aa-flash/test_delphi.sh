#!/bin/sh
# Host test for delphi.sh v2: runs it against a fake card in a temp dir.
# Paths /sdc1 and /ramdisk are rewritten, ksh -> $SHELL_UNDER_TEST, sleep 150 -> sleep 1.
set -u
here=$(cd "$(dirname "$0")" && pwd)
SH=${SHELL_UNDER_TEST:-ksh}
command -v "$SH" >/dev/null || SH=bash
T=$(mktemp -d); [ -n "${KEEP:-}" ] && echo $T || trap 'rm -rf "$T"' EXIT
n=0; fail=0
ok() { n=$((n+1)); if eval "$1"; then :; else echo "FAIL $n: $2"; fail=1; fi; }
mkcard() {
    rm -rf "$T/sdc1" "$T/ramdisk"; mkdir -p "$T/sdc1/mods/log" "$T/ramdisk" "$T/sdc1/ssh"
    sed -e "s#/sdc1#$T/sdc1#g; s#/sdc2#$T/sdc2#g; s#/ramdisk/#$T/ramdisk/#g; s#/ramdisk/\*#$T/ramdisk/*#; s#exec ksh#exec $SH#; s#^ksh #$SH #; s#sleep 150#sleep \${TS:-1}#; s#slay -f -Q iv#true#" \
        "$here/delphi.sh" > "$T/sdc1/delphi.sh"
    echo 'echo "boot $(cat $1/VERSION.txt)" >> $1/mods/log/boots' > "$T/sdc1/mods/boot.sh"
    echo v1 > "$T/sdc1/VERSION.txt"; echo old > "$T/sdc1/mods/aa.cfg"; echo keep > "$T/sdc1/ssh/x"
    echo log1 > "$T/sdc1/mods/log/aa6.log"
}
crash() { pkill -f "$T/ramdisk/delphi-run.sh" 2>/dev/null; pkill -f "sleep 30" 2>/dev/null; sleep 0.2; }  # reboot before 150 s
boot() { (cd /; TS=${TS:-1} $SH "$T/sdc1/delphi.sh" "$T/sdc1/" >/dev/null 2>&1); }
upload() {   # $1 id, $2 version, $3 with READY
    u=$T/sdc1/aaflash/up_$1; mkdir -p "$u/mods/log" "$u/mods"
    echo "$2" > "$u/VERSION.txt"; echo "new $2" > "$u/mods/aa.cfg"; cp "$T/sdc1/mods/boot.sh" "$u/mods/boot.sh"
    sed -n p "$T/sdc1/delphi.sh" > "$u/delphi.sh"
    [ "$3" = 1 ] && : > "$u/READY"
}
# 1 plain boot without aaflash
mkcard; boot
ok '[ "$(cat $T/sdc1/mods/log/boots)" = "boot v1" ]' "plain boot runs boot.sh"
ok '[ ! -d $T/sdc1/aaflash ] && [ ! -s $T/sdc1/mods/log/flash.log ]' "no flash activity without aaflash"
ok '[ -f $T/ramdisk/delphi-run.sh ]' "runs from the RAM copy"
# 2 activation
upload 1 v2 1; boot
ok '[ "$(cat $T/sdc1/VERSION.txt)" = v2 ] && [ "$(cat $T/sdc1/mods/aa.cfg)" = "new v2" ]' "package activated"
ok '[ "$(cat $T/sdc1/aaflash/old/VERSION.txt)" = v1 ] && [ "$(cat $T/sdc1/aaflash/old/mods/aa.cfg)" = old ]' "old version kept"
ok '[ "$(cat $T/sdc1/mods/log/aa6.log)" = log1 ] && [ ! -e $T/sdc1/aaflash/old/mods/log ]' "logs stay on the card"
ok '[ "$(cat $T/sdc1/ssh/x)" = keep ]' "root entries not in the package stay"
ok '[ -f $T/sdc1/aaflash/TRIAL ] && [ "$(cat $T/sdc1/aaflash/tries)" = 1 ] && [ ! -d $T/sdc1/aaflash/up_1 ]' "trial started, start 1"
ok 'grep -q "Paket up_1 wird eingespielt" $T/sdc1/mods/log/flash.log && grep -q "Probelauf Start 1 von 3" $T/sdc1/mods/log/flash.log' "flash.log"
ok '[ "$(tail -1 $T/sdc1/mods/log/boots)" = "boot v2" ]' "boot.sh of the new version ran"
sleep 2
ok '[ ! -f $T/sdc1/aaflash/TRIAL ] && grep -q "Probelauf erfolgreich" $T/sdc1/mods/log/flash.log' "good start clears the trial"
boot; sleep 2
ok '[ "$(cat $T/sdc1/VERSION.txt)" = v2 ] && [ ! -f $T/sdc1/aaflash/tries ]' "next start: no trial any more"
# 3 boot loop -> rollback on start 4
upload 2 v3 1
for i in 1 2 3; do TS=30 boot; crash; done
ok '[ "$(cat $T/sdc1/VERSION.txt)" = v3 ] && [ "$(cat $T/sdc1/aaflash/tries)" = 3 ]' "three failed starts counted"
TS=30 boot; crash
ok '[ "$(cat $T/sdc1/VERSION.txt)" = v2 ] && [ "$(cat $T/sdc1/mods/aa.cfg)" = "new v2" ]' "start 4: back to the previous version"
ok '[ "$(cat $T/sdc1/aaflash/bad/VERSION.txt)" = v3 ] && [ ! -d $T/sdc1/aaflash/old ] && [ ! -f $T/sdc1/aaflash/TRIAL ]' "bad version kept apart, trial over"
ok '[ "$(cat $T/sdc1/mods/log/aa6.log)" = log1 ]' "logs survive the rollback"
ok '[ "$(tail -1 $T/sdc1/mods/log/boots)" = "boot v2" ] && grep -q "Rueckfall auf die alte Version" $T/sdc1/mods/log/flash.log' "old boot.sh runs, logged"
# 4 rollback requested by the app
upload 3 v4 1; boot; sleep 2
: > $T/sdc1/aaflash/ROLLBACK; boot
ok '[ "$(cat $T/sdc1/VERSION.txt)" = v2 ] && grep -q "Rueckfall angefordert" $T/sdc1/mods/log/flash.log' "ROLLBACK file: back at the next start"
# 5 incomplete upload removed
upload 4 v5 0; boot
ok '[ "$(cat $T/sdc1/VERSION.txt)" = v2 ] && [ ! -d $T/sdc1/aaflash/up_4 ] && grep -q "unvollstaendiger Upload up_4" $T/sdc1/mods/log/flash.log' "incomplete upload deleted"
# 6 two uploads: the last complete one wins
upload 5 v6 1; upload 6 v7 1; boot
ok '[ "$(cat $T/sdc1/VERSION.txt)" = v7 ] && [ ! -d $T/sdc1/aaflash/up_5 ]' "newest complete upload wins"
# 7 package without mods/boot.sh: immediate rollback
upload 7 v8 0; rm "$T/sdc1/aaflash/up_7/mods/boot.sh"; : > "$T/sdc1/aaflash/up_7/READY"; boot
ok '[ "$(cat $T/sdc1/VERSION.txt)" = v7 ] && [ "$(tail -1 $T/sdc1/mods/log/boots)" = "boot v7" ] && grep -q "ohne mods/boot.sh" $T/sdc1/mods/log/flash.log' "package without boot.sh rolled back at once"
# 8 bad argument
ok '! $SH $T/sdc1/delphi.sh /foo' "unknown card slot: exit 2"
echo "test_delphi ($SH): $n checks, $([ $fail = 0 ] && echo OK || echo FAILED)"
exit $fail
