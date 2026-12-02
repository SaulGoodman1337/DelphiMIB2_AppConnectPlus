#!/bin/ksh
# RC4 candidate, isolated bench only. No automatic reboot.
set -e
case "${1-}" in aa) variant=RC4-Bench-Identity;; aa4) variant=RC3-4Credits;; *) echo 'Usage: install.sh aa|aa4'; exit 1;; esac
case "$0" in */*) b=${0%/*};; *) b=.;; esac
b=$(cd "$b" && pwd)
case "$b" in /sdc1/delphi60fps|/sdc2/delphi60fps) ;; *) echo 'Wrong SD folder'; exit 1;; esac
live=/extbin/apps/bin/AndroidAuto
backup=$b/AndroidAuto.backup
stage=$live.60fps-new
patch=$b/patched/AndroidAuto.$variant
[ -f "$live" ] && [ ! -L "$live" ] && [ ! -e "$stage" ] && [ ! -L "$stage" ] || { echo 'Missing live file or existing stage'; exit 1; }
[ -f "$backup" ] && [ ! -L "$backup" ] || { echo 'Existing verified OEM backup required'; exit 1; }
[ -f "$patch" ] && [ ! -L "$patch" ] || { echo 'Missing candidate'; exit 1; }
if command -v cmp >/dev/null 2>&1; then
 cmp -s "$backup" "$b/original/AndroidAuto" || { echo 'Backup mismatch'; exit 1; }
 cmp -s "$live" "$b/reference/AndroidAuto.RC3" || cmp -s "$live" "$b/patched/AndroidAuto.RC4-Bench-Identity" || cmp -s "$live" "$b/patched/AndroidAuto.RC3-4Credits" || cmp -s "$live" "$b/original/AndroidAuto" || { echo 'Unknown live version'; exit 1; }
else echo 'WARNING: no cmp; PC verification of live and backup required'; fi
cp -p "$live" "$stage"
cp "$patch" "$stage"
if command -v cmp >/dev/null 2>&1; then cmp "$stage" "$patch"; fi
mv -f "$stage" "$live"
if command -v sync >/dev/null 2>&1; then sync; fi
echo "install_PASS AndroidAuto $variant (no restart; OEM backup retained)"
