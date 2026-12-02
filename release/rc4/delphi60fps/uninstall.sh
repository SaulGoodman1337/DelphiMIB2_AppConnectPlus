#!/bin/ksh
# Restore OEM backup or known RC3 reference. No automatic reboot.
set -e
case "${1-}" in aa) restore=OEM;; rc3) restore=RC3;; *) echo 'Usage: uninstall.sh aa|rc3'; exit 1;; esac
case "$0" in */*) b=${0%/*};; *) b=.;; esac
b=$(cd "$b" && pwd)
case "$b" in /sdc1/delphi60fps|/sdc2/delphi60fps) ;; *) echo 'Wrong SD folder'; exit 1;; esac
live=/extbin/apps/bin/AndroidAuto
backup=$b/AndroidAuto.backup
stage=$live.60fps-new
[ -f "$live" ] && [ ! -L "$live" ] && [ ! -e "$stage" ] && [ ! -L "$stage" ] || { echo 'Missing live file or existing stage'; exit 1; }
[ -f "$backup" ] && [ ! -L "$backup" ] || { echo 'Existing verified OEM backup required'; exit 1; }
case "$restore" in OEM) src=$backup;; RC3) src=$b/reference/AndroidAuto.RC3;; esac
[ -f "$src" ] && [ ! -L "$src" ] || { echo 'Missing restore file'; exit 1; }
if command -v cmp >/dev/null 2>&1; then cmp "$backup" "$b/original/AndroidAuto"; else echo 'WARNING: no cmp; PC verification required'; fi
cp -p "$live" "$stage"
cp "$src" "$stage"
if command -v cmp >/dev/null 2>&1; then cmp "$stage" "$src"; fi
mv -f "$stage" "$live"
if command -v sync >/dev/null 2>&1; then sync; fi
echo "uninstall_PASS AndroidAuto $restore (no restart; OEM backup retained)"
